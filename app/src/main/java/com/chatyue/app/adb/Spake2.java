package com.chatyue.app.adb;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * SPAKE2（P-256）客户端侧实现，用于 Android 11+ 无线调试配对。
 *
 * 常量与流程对齐 AOSP system/core/adb/pairing_auth/spake2.cc：
 *   - 口令标量 w = SHA-512(配对码) mod n
 *   - 客户端 P = x·G + w·M；服务端 Q = y·G + w·N
 *   - 共享点 K = x·(Q − w·N)
 *   - 确认 HMAC：HMAC-SHA256(key = SHA256(K 的 65 字节未压缩编码),
 *                            transcript = nonce 与身份点按"本方在前"拼接)
 *
 * 点运算全部手工实现（仿射坐标 + BigInteger），不依赖任何外部库。
 */
public class Spake2 {

    // ---- NIST P-256 ----
    private static final BigInteger P = new BigInteger(
            "FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF", 16);
    private static final BigInteger A = P.subtract(new BigInteger("3"));
    private static final BigInteger B = new BigInteger(
            "5AC635D8AA3A93E7B3EBBD55769886BC651D06B0CC53B0F63BCE3C3E27D2604B", 16);
    private static final BigInteger N = new BigInteger(
            "FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16);
    private static final BigInteger GX = new BigInteger(
            "6B17D1F2E12C4247F8BCE6E563A440F277037D812DEB33A0F4A13945D898C296", 16);
    private static final BigInteger GY = new BigInteger(
            "4FE342E2EFE1A7F9B8EE7EB4A7C0F9E162BCE33576B315ECECBB6406837BF51F5", 16);

    // ---- AOSP spake2.cc 内置 M / N（未压缩点，去掉首字节 04）----
    private static final BigInteger MX = new BigInteger(
            "886E2F3ACA2394E44E81097B7E2B887E9A969B8B444396628198F6F3CB6ECD01", 16);
    private static final BigInteger MY = new BigInteger(
            "643EAA8E76E7E4B751B26F4DB6F00156C20A9BF2A2AFDFAFBF05B653475C3D04", 16);
    private static final BigInteger NX = new BigInteger(
            "D8BBD6C639C62937B04D997F38C3770719C629D7014D49A24B4F98BAA1292B49", 16);
    private static final BigInteger NY = new BigInteger(
            "CEEC1FAB1882D7D118F9455E0D7A28DF3DCAB734D4DE9B508FFE1E3D5AC94599", 16);

    private final SecureRandom rng = new SecureRandom();

    private BigInteger x;
    private BigInteger w;
    private ECPoint pointP;
    private byte[] clientNonce;

    /** 初始化：生成随机数 x、nonce，计算 P = xG + wM。 */
    public byte[] init(String pairingCode) throws Exception {
        // w = SHA-512(code) mod n
        MessageDigest sha512 = MessageDigest.getInstance("SHA-512");
        byte[] hash = sha512.digest(pairingCode.getBytes("UTF-8"));
        w = new BigInteger(1, hash).mod(N);

        // x ∈ [1, n-1]
        do {
            x = new BigInteger(256, rng);
        } while (x.signum() == 0 || x.compareTo(N) >= 0);

        ECPoint g = new ECPoint(GX, GY);
        ECPoint m = new ECPoint(MX, MY);
        // P = x·G + w·M
        pointP = ECPoint.add(ECPoint.mult(g, x), ECPoint.mult(m, w));

        clientNonce = new byte[16];
        rng.nextBytes(clientNonce);
        return pointP.encode();
    }

    public byte[] nonce() {
        return clientNonce;
    }

    /**
     * 收到服务端 Q 点与 nonce 后，计算共享密钥并生成我方确认码。
     * 返回 32 字节 HMAC；同时内部保存期望的对端确认码供 verifyPeer 使用。
     */
    public byte[] handleResponse(byte[] serverNonce, byte[] qBytes) throws Exception {
        ECPoint q = ECPoint.decode(qBytes);
        ECPoint nPoint = new ECPoint(NX, NY);
        // K = x·(Q − w·N)
        ECPoint k = ECPoint.mult(ECPoint.sub(q, ECPoint.mult(nPoint, w)), x);
        byte[] k65 = k.encode();

        byte[] p65 = pointP.encode();

        // 我方确认：cNonce || sNonce || P || Q
        byte[] myTranscript = concat(clientNonce, serverNonce, p65, qBytes);
        byte[] hmacKey = MessageDigest.getInstance("SHA-256").digest(k65);
        byte[] myConfirm = hmacSha256(hmacKey, myTranscript);

        // 对端确认（服务端视角）：sNonce || cNonce || Q || P
        byte[] peerTranscript = concat(serverNonce, clientNonce, qBytes, p65);
        expectedPeer = hmacSha256(hmacKey, peerTranscript);
        return myConfirm;
    }

    private byte[] expectedPeer;

    public boolean verifyPeer(byte[] peerConfirm) {
        return constantTimeEquals(expectedPeer, peerConfirm);
    }

    private static byte[] hmacSha256(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] concat(byte[]... arrs) {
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

    private static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        int diff = 0;
        for (int i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
        return diff == 0;
    }

    // ------------------------------------------------------------ P-256 点运算

    static class ECPoint {
        static final ECPoint INFINITY = new ECPoint(null, null);
        final BigInteger x;
        final BigInteger y;

        ECPoint(BigInteger x, BigInteger y) {
            this.x = x;
            this.y = y;
        }

        boolean isInfinity() {
            return x == null;
        }

        byte[] encode() {
            byte[] xb = fixed32(x);
            byte[] yb = fixed32(y);
            byte[] out = new byte[65];
            out[0] = 0x04;
            System.arraycopy(xb, 0, out, 1, 32);
            System.arraycopy(yb, 0, out, 33, 32);
            return out;
        }

        static ECPoint decode(byte[] b) throws Exception {
            if (b == null || b.length != 65 || b[0] != 0x04) {
                throw new IllegalArgumentException("EC 点编码必须是 65 字节未压缩格式");
            }
            BigInteger x = new BigInteger(1, slice(b, 1, 32));
            BigInteger y = new BigInteger(1, slice(b, 33, 32));
            ECPoint p = new ECPoint(x, y);
            if (!p.onCurve()) throw new IllegalArgumentException("EC 点不在 P-256 曲线上");
            return p;
        }

        boolean onCurve() {
            if (isInfinity()) return true;
            BigInteger lhs = y.modPow(BigInteger.valueOf(2), P);
            BigInteger rhs = x.modPow(BigInteger.valueOf(3), P)
                    .add(A.multiply(x)).add(B).mod(P);
            return lhs.equals(rhs);
        }

        static ECPoint add(ECPoint p1, ECPoint p2) {
            if (p1.isInfinity()) return p2;
            if (p2.isInfinity()) return p1;
            if (p1.x.equals(p2.x)) {
                if (p1.y.equals(p2.y)) return dbl(p1);
                return INFINITY;
            }
            BigInteger dy = p2.y.subtract(p1.y).mod(P);
            BigInteger dx = p2.x.subtract(p1.x).mod(P);
            BigInteger s = dy.multiply(dx.modInverse(P)).mod(P);
            BigInteger x3 = s.multiply(s).subtract(p1.x).subtract(p2.x).mod(P);
            BigInteger y3 = s.multiply(p1.x.subtract(x3)).subtract(p1.y).mod(P);
            return new ECPoint(x3, y3);
        }

        static ECPoint sub(ECPoint p1, ECPoint p2) {
            if (p2.isInfinity()) return p1;
            ECPoint neg = new ECPoint(p2.x, p2.y.negate().mod(P));
            return add(p1, neg);
        }

        static ECPoint dbl(ECPoint p) {
            if (p.isInfinity()) return p;
            // s = (3x² + a) / (2y)
            BigInteger num = p.x.multiply(p.x).multiply(BigInteger.valueOf(3)).add(A).mod(P);
            BigInteger den = p.y.multiply(BigInteger.valueOf(2)).mod(P);
            BigInteger s = num.multiply(den.modInverse(P)).mod(P);
            BigInteger x3 = s.multiply(s).subtract(p.x.shiftLeft(1)).mod(P);
            BigInteger y3 = s.multiply(p.x.subtract(x3)).subtract(p.y).mod(P);
            return new ECPoint(x3, y3);
        }

        static ECPoint mult(ECPoint p, BigInteger k) {
            ECPoint result = INFINITY;
            ECPoint base = p;
            while (k.signum() > 0) {
                if (k.testBit(0)) result = add(result, base);
                base = dbl(base);
                k = k.shiftRight(1);
            }
            return result;
        }

        private static byte[] fixed32(BigInteger v) {
            byte[] raw = v.toByteArray();
            byte[] out = new byte[32];
            if (raw.length == 32) return raw;
            if (raw.length < 32) {
                System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
                return out;
            }
            // 带前导零的情况
            System.arraycopy(raw, raw.length - 32, out, 0, 32);
            return out;
        }

        private static byte[] slice(byte[] b, int off, int len) {
            byte[] out = new byte[len];
            System.arraycopy(b, off, out, 0, len);
            return out;
        }
    }
}
