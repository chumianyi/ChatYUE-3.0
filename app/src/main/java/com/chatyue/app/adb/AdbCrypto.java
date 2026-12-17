package com.chatyue.app.adb;

import android.content.Context;
import android.util.Base64;

import java.math.BigInteger;
import java.nio.charset.Charset;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import javax.security.auth.x500.X500Principal;

/**
 * ADB 加密材料层。全程只用 android.jar 自带 JCE，不依赖 BouncyCastle 类
 * （BC 类不在公开 SDK stub 里，编译期不可见）。
 *
 * 包含：
 *   - RSA 2048 密钥对生成 / 持久化 / 读取
 *   - ADB 专用公钥 blob（minisig 格式 524 字节）+ Base64 输出
 *   - AUTH TOKEN 的 SHA1withRSA 签名
 *   - EC P-256 密钥对 + 手工 DER 自签 X.509 证书（配对 TLS 用）
 *   - 信任全部证书的 SSLContext / 内存 KeyStore 工厂
 */
public class AdbCrypto {

    private static final int RSA_BITS = 2048;
    private static final int WORD_BITS = 32;
    private static final int MOD_WORDS = RSA_BITS / WORD_BITS; // 64
    private static final BigInteger R = BigInteger.ONE.shiftLeft(RSA_BITS); // 2^2048
    private static final BigInteger WORD_MASK = BigInteger.valueOf(0xffffffffL);

    // ------------------------------------------------------------ RSA

    public static synchronized KeyPair ensureRsaKey(Context ctx) throws Exception {
        String privB64 = AdbStore.getRsaPrivate(ctx);
        String pubB64 = AdbStore.getRsaPublic(ctx);
        if (privB64.length() > 0 && pubB64.length() > 0) {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            PrivateKey priv = kf.generatePrivate(
                    new PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.NO_WRAP)));
            PublicKey pub = kf.generatePublic(
                    new X509EncodedKeySpec(Base64.decode(pubB64, Base64.NO_WRAP)));
            return new KeyPair(pub, priv);
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(RSA_BITS);
        KeyPair kp = kpg.generateKeyPair();
        AdbStore.saveRsaKey(ctx,
                kp.getPrivate().getEncoded(), kp.getPublic().getEncoded());
        return kp;
    }

    /** 对 AUTH TOKEN 做 SHA1withRSA 签名（ADB AUTH type=2）。 */
    public static byte[] signToken(KeyPair kp, byte[] token) throws Exception {
        Signature s = Signature.getInstance("SHA1withRSA");
        s.initSign(kp.getPrivate());
        s.update(token);
        return s.sign();
    }

    /**
     * 生成 adb 期望的 ~/.android/adbkey.pub 文本：
     * Base64(524 字节 minisig blob) + " " + 主机标识。
     */
    public static String adbPublicKeyText(KeyPair kp) throws Exception {
        byte[] blob = adbPubKeyBlob(kp);
        return Base64.encodeToString(blob, Base64.NO_WRAP) + " chatyue@android";
    }

    /**
     * minisig RSA 公钥内存布局（小端 uint32 数组）：
     * [modulus_size_words=64][n0inv][modulus×64][rr×64][exponent=65537]
     */
    private static byte[] adbPubKeyBlob(KeyPair kp) throws Exception {
        KeyFactory kf = KeyFactory.getInstance("RSA");
        java.security.spec.RSAPublicKeySpec spec = kf.getKeySpec(
                kp.getPublic(), java.security.spec.RSAPublicKeySpec.class);
        BigInteger n = spec.getModulus();
        BigInteger e = spec.getPublicExponent();

        BigInteger two32 = BigInteger.ONE.shiftLeft(32);
        // n0inv = - (n mod 2^32)^-1 mod 2^32
        BigInteger n0inv = n.mod(two32).modInverse(two32).negate().mod(two32);
        // rr = R^2 mod n，R = 2^2048
        BigInteger rr = R.multiply(R).mod(n);

        byte[] out = new byte[4 + 4 + MOD_WORDS * 4 + MOD_WORDS * 4 + 4];
        int p = 0;
        p = writeLe32(out, p, MOD_WORDS);
        p = writeLe32(out, p, n0inv.longValue());
        for (int i = 0; i < MOD_WORDS; i++) {
            BigInteger word = n.shiftRight(i * 32).and(WORD_MASK);
            p = writeLe32(out, p, word.longValue());
        }
        for (int i = 0; i < MOD_WORDS; i++) {
            BigInteger word = rr.shiftRight(i * 32).and(WORD_MASK);
            p = writeLe32(out, p, word.longValue());
        }
        writeLe32(out, p, e.longValue());
        return out;
    }

    private static int writeLe32(byte[] buf, int off, long v) {
        buf[off] = (byte) (v & 0xff);
        buf[off + 1] = (byte) ((v >> 8) & 0xff);
        buf[off + 2] = (byte) ((v >> 16) & 0xff);
        buf[off + 3] = (byte) ((v >> 24) & 0xff);
        return off + 4;
    }

    // ------------------------------------------------------------ EC + 自签证书

    public static KeyPair generateEcKey() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(256);
        return kpg.generateKeyPair();
    }

    /**
     * 手工构造一张最小 X.509 v1 自签证书（ECDSA-P256 + SHA256）。
     * 不引入 BC，全部走 DER TLV。
     */
    public static byte[] selfSignedEcCert(KeyPair ecKp) throws Exception {
        // ECDSA-SHA256: 1.2.840.10045.4.3.2
        byte[] sigAlg = Der.seq(Der.oid("1.2.840.10045.4.3.2"));
        byte[] emptyName = Der.seq(new byte[0]);
        SimpleDateFormat fmt = new SimpleDateFormat("yyMMddHHmmss'Z'");
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        byte[] notBefore = Der.utcTime(fmt.format(new Date(System.currentTimeMillis() - 86400_000L)));
        byte[] notAfter = Der.utcTime(fmt.format(new Date(System.currentTimeMillis() + 3650L * 86400_000L)));
        byte[] validity = Der.seq(Der.concat(notBefore, notAfter));
        byte[] serial = Der.integer(BigInteger.valueOf(System.currentTimeMillis()));
        // SPKI 直接取 JCE 输出的标准 X.509 SubjectPublicKeyInfo
        byte[] spki = ecKp.getPublic().getEncoded();

        byte[] tbs = Der.seq(Der.concat(
                serial,
                sigAlg,
                emptyName,
                validity,
                emptyName,
                spki));

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(ecKp.getPrivate());
        signer.update(tbs);
        byte[] sig = signer.sign(); // 已经是 DER ECDSA-Sig-Value
        byte[] sigBitString = Der.bitString(sig);

        return Der.seq(Der.concat(tbs, sigAlg, sigBitString));
    }

    // ------------------------------------------------------------ TLS 工厂

    public static TrustManager[] trustAllManagers() {
        return new TrustManager[]{
                new X509TrustManager() {
                    public void checkClientTrusted(X509Certificate[] chain, String authType) {
                    }

                    public void checkServerTrusted(X509Certificate[] chain, String authType) {
                    }

                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }
        };
    }

    /** 用配对得到的 EC 私钥 + 自签证书构造客户端 TLS 工厂。 */
    public static SSLSocketFactory pairedTlsFactory(Context ctx) throws Exception {
        byte[] certDer = AdbStore.getEcCert(ctx);
        byte[] keyDer = AdbStore.getEcPrivate(ctx);
        if (certDer == null || keyDer == null) {
            throw new IllegalStateException("还没有配对身份，请先完成 Android 11 无线配对");
        }
        KeyFactory kf = KeyFactory.getInstance("EC");
        PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(keyDer));
        X509Certificate cert = new MinimalX509(certDer);

        java.security.KeyStore ks = java.security.KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("chatyue-adb", priv, new char[0], new X509Certificate[]{cert});

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, new char[0]);

        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), trustAllManagers(), null);
        return ssl.getSocketFactory();
    }

    /** 配对阶段用的临时 EC 身份（每次配对新生成一张）。 */
    public static SSLSocketFactory pairingTlsFactory(KeyPair ecKp, byte[] certDer) throws Exception {
        X509Certificate cert = new MinimalX509(certDer);
        java.security.KeyStore ks = java.security.KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("chatyue-pair", ecKp.getPrivate(), new char[0],
                new X509Certificate[]{cert});

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, new char[0]);

        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), trustAllManagers(), null);
        return ssl.getSocketFactory();
    }

    /** 只做 DER 解析的最小 X509 外壳，供 KeyStore 接收。 */
    private static class MinimalX509 extends X509Certificate {
        private final byte[] der;

        MinimalX509(byte[] der) {
            this.der = der;
        }

        public byte[] getEncoded() {
            return der;
        }

        public void checkValidity() {
        }

        public void checkValidity(Date date) {
        }

        public int getVersion() {
            return 1;
        }

        public BigInteger getSerialNumber() {
            return BigInteger.ZERO;
        }

        public java.security.Principal getIssuerDN() {
            return new X500Principal("CN=ChatYUE");
        }

        public java.security.Principal getSubjectDN() {
            return new X500Principal("CN=ChatYUE");
        }

        public Date getNotBefore() {
            return new Date(0L);
        }

        public Date getNotAfter() {
            return new Date(Long.MAX_VALUE);
        }

        public byte[] getTBSCertificate() {
            return der;
        }

        public byte[] getSignature() {
            return new byte[0];
        }

        public String getSigAlgName() {
            return "SHA256withECDSA";
        }

        public String getSigAlgOID() {
            return "1.2.840.10045.4.3.2";
        }

        public byte[] getSigAlgParams() {
            return null;
        }

        public boolean[] getIssuerUniqueID() {
            return null;
        }

        public boolean[] getSubjectUniqueID() {
            return null;
        }

        public boolean[] getKeyUsage() {
            return null;
        }

        public int getBasicConstraints() {
            return -1;
        }

        public void verify(PublicKey key) {
        }

        public void verify(PublicKey key, String sigProvider) {
        }

        public String toString() {
            return "MinimalX509";
        }

        public PublicKey getPublicKey() {
            return null;
        }

        public boolean hasUnsupportedCriticalExtension() {
            return false;
        }

        public java.util.Set<String> getCriticalExtensionOIDs() {
            return null;
        }

        public java.util.Set<String> getNonCriticalExtensionOIDs() {
            return null;
        }

        public byte[] getExtensionValue(String oid) {
            return null;
        }
    }

    /** 极简 DER TLV 构造器。 */
    public static class Der {
        static final byte INTEGER = 0x02;
        static final byte BIT_STRING = 0x03;
        static final byte OCTET_STRING = 0x04;
        static final byte NULL = 0x05;
        static final byte OID = 0x06;
        static final byte UTCTIME = 0x17;
        static final byte SEQ = 0x30;

        static byte[] tlv(byte tag, byte[] content) {
            byte[] len = lenBytes(content.length);
            byte[] out = new byte[1 + len.length + content.length];
            out[0] = tag;
            System.arraycopy(len, 0, out, 1, len.length);
            System.arraycopy(content, 0, out, 1 + len.length, content.length);
            return out;
        }

        static byte[] lenBytes(int len) {
            if (len < 0x80) return new byte[]{(byte) len};
            if (len < 0x100) return new byte[]{(byte) 0x81, (byte) len};
            return new byte[]{(byte) 0x82, (byte) (len >> 8), (byte) len};
        }

        static byte[] seq(byte[] content) {
            return tlv(SEQ, content);
        }

        static byte[] integer(BigInteger v) {
            return tlv(INTEGER, v.toByteArray());
        }

        static byte[] bitString(byte[] content) {
            // 前置一个 0x00 表示未使用位数
            byte[] c = new byte[content.length + 1];
            System.arraycopy(content, 0, c, 1, content.length);
            return tlv(BIT_STRING, c);
        }

        static byte[] utcTime(String text) {
            return tlv(UTCTIME, text.getBytes(Charset.forName("ASCII")));
        }

        static byte[] oid(String oid) {
            String[] parts = oid.split("\\.");
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            bos.write(Integer.parseInt(parts[0]) * 40 + Integer.parseInt(parts[1]));
            for (int i = 2; i < parts.length; i++) {
                long v = Long.parseLong(parts[i]);
                if (v < 0x80) {
                    bos.write((int) v);
                } else {
                    byte[] tmp = new byte[10];
                    int n = 0;
                    tmp[n++] = (byte) (v & 0x7f);
                    v >>= 7;
                    while (v > 0) {
                        tmp[n++] = (byte) ((v & 0x7f) | 0x80);
                        v >>= 7;
                    }
                    for (int j = n - 1; j >= 0; j--) bos.write(tmp[j]);
                }
            }
            return tlv(OID, bos.toByteArray());
        }

        static byte[] concat(byte[]... arrs) {
            int total = 0;
            for (byte[] a : arrs) total += a.length;
            byte[] out = new byte[total];
            int p = 0;
            for (byte[] a : arrs) {
                System.arraycopy(a, 0, out, p, a.length);
                p += a.length;
            }
            return out;
        }
    }
}
