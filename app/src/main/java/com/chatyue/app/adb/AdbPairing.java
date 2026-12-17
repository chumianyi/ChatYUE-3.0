package com.chatyue.app.adb;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.security.KeyPair;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Android 11+ 无线调试配对客户端。
 *
 * 流程（对齐 AOSP system/core/adb/pairing_connection）：
 *   1. TLS 连接配对端口（ECDHE-ECDSA-AES128-GCM 套件，双方自签证书，信任全部）
 *   2. 6 字节帧头 + protobuf 载荷，交换 SPAKE2 握手 nonce
 *   3. SPAKE2 身份点 P/Q 交换 + 双方 HMAC 确认
 *   4. 服务端下发 ServerCertificate，客户端上交 ClientCertificate
 *      （自签 EC 证书 + PKCS#8 私钥，算法 ECDSA-P256）
 *   5. 持久化 EC 身份，后续 AdbClient 走 TLS 连接
 *
 * 重要：配对端口和连接端口不同，本类只负责配对，连接由 AdbClient 完成。
 */
public class AdbPairing {

    // PacketType（pairing_connection.h）
    private static final int T_SPAKE2_HANDSHAKE = 0;
    private static final int T_SPAKE2_MESSAGE = 1;
    private static final int T_CLIENT_HEADER = 2;
    private static final int T_SERVER_HEADER = 3;
    private static final int T_ALERT = 4;

    // Algorithm（pairing_auth.proto）
    private static final int ALG_ECDSA_P256 = 2;

    /** 执行配对；成功返回 null，失败返回中文错误信息。 */
    public static String pair(Context ctx, String host, int port, String pairingCode) {
        SSLSocket ssl = null;
        try {
            // 1. 本次配对的 EC 身份
            KeyPair ecKp = AdbCrypto.generateEcKey();
            byte[] certDer = AdbCrypto.selfSignedEcCert(ecKp);

            Socket raw = new Socket(host, port);
            raw.setTcpNoDelay(true);
            raw.setSoTimeout(10000);

            SSLSocketFactory factory = AdbCrypto.pairingTlsFactory(ecKp, certDer);
            ssl = (SSLSocket) factory.createSocket(raw, host, port, true);
            ssl.setUseClientMode(true);
            try {
                ssl.setEnabledCipherSuites(new String[]{
                        "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256"});
            } catch (Throwable t) {
                return "本机 TLS 不支持无线调试所需密码套件：" + t.getMessage();
            }
            ssl.startHandshake();

            InputStream in = ssl.getInputStream();
            OutputStream out = ssl.getOutputStream();

            // 2. SPAKE2 初始化
            Spake2 spake = new Spake2();
            byte[] pointP = spake.init(pairingCode == null ? "" : pairingCode.trim());
            byte[] cNonce = spake.nonce();

            // 3. 握手帧：Spake2Handshake{ role=1(CLIENT), nonce }
            byte[] hsPayload = Proto.sequence(
                    Proto.varintField(1, 1),
                    Proto.bytesField(2, cNonce));
            writeFrame(out, T_SPAKE2_HANDSHAKE, hsPayload);

            Frame srvHs = readFrame(in);
            if (srvHs.type != T_SPAKE2_HANDSHAKE) {
                return "配对握手被拒绝（帧类型 " + srvHs.type + "），请确认配对码界面仍有效";
            }
            byte[] sNonce = Proto.firstBytes(srvHs.data, 2);
            if (sNonce == null || sNonce.length != 16) {
                return "服务端握手 nonce 异常";
            }

            // 4. Spake2Init → Spake2Response
            writeFrame(out, T_SPAKE2_MESSAGE,
                    Proto.sequence(Proto.bytesField(1, pointP)));
            Frame resp = readFrame(in);
            if (resp.type == T_ALERT) return "设备返回配对告警（配对码可能已过期）";
            if (resp.type != T_SPAKE2_MESSAGE) return "SPAKE2 响应帧异常：" + resp.type;
            byte[] pointQ = Proto.firstBytes(resp.data, 1);
            if (pointQ == null || pointQ.length != 65) {
                return "SPAKE2 响应点格式异常";
            }

            // 5. 确认码交换
            byte[] myConfirm = spake.handleResponse(sNonce, pointQ);
            writeFrame(out, T_SPAKE2_MESSAGE,
                    Proto.sequence(Proto.bytesField(1, myConfirm)));
            Frame conf = readFrame(in);
            if (conf.type == T_ALERT) return "设备拒绝了配对确认（配对码错误？）";
            if (conf.type != T_SPAKE2_MESSAGE) return "确认帧异常：" + conf.type;
            byte[] peerConfirm = Proto.firstBytes(conf.data, 1);
            if (!spake.verifyPeer(peerConfirm)) {
                return "SPAKE2 确认码校验失败，配对码不正确";
            }

            // 6. 服务端证书头（内容不强制校验，TLS 层已做通道保护）
            Frame serverHeader = readFrame(in);
            if (serverHeader.type == T_ALERT) {
                return "设备在证书阶段返回告警";
            }

            // 7. 上交客户端证书身份
            byte[] clientCert = Proto.sequence(
                    Proto.bytesField(1, certDer),
                    Proto.bytesField(2, ecKp.getPrivate().getEncoded()),
                    Proto.varintField(3, ALG_ECDSA_P256));
            writeFrame(out, T_CLIENT_HEADER, clientCert);

            // 8. 持久化 —— 之后 TLS 连接就用这套身份
            AdbStore.saveEcIdentity(ctx, certDer, ecKp.getPrivate().getEncoded());
            return null;
        } catch (Throwable t) {
            String msg = t.getMessage();
            if (msg == null) msg = t.getClass().getSimpleName();
            return "配对失败：" + msg;
        } finally {
            if (ssl != null) try {
                ssl.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------ 帧封装

    private static class Frame {
        int type;
        byte[] data;
    }

    /**
     * 帧头（AOSP PacketHeader，大端）：
     *   type(1) reserved(1) headerSize(2)=8 dataSize(4)
     */
    private static void writeFrame(OutputStream out, int type, byte[] data) throws Exception {
        int len = data == null ? 0 : data.length;
        byte[] head = new byte[8];
        head[0] = (byte) type;
        head[1] = 0;
        head[2] = 0;
        head[3] = 8;
        head[4] = (byte) ((len >> 24) & 0xff);
        head[5] = (byte) ((len >> 16) & 0xff);
        head[6] = (byte) ((len >> 8) & 0xff);
        head[7] = (byte) (len & 0xff);
        synchronized (out) {
            out.write(head);
            if (len > 0) out.write(data);
            out.flush();
        }
    }

    private static Frame readFrame(InputStream in) throws Exception {
        byte[] head = new byte[8];
        readFully(in, head, 8);
        Frame f = new Frame();
        f.type = head[0] & 0xff;
        int len = ((head[4] & 0xff) << 24) | ((head[5] & 0xff) << 16)
                | ((head[6] & 0xff) << 8) | (head[7] & 0xff);
        if (len < 0 || len > 64 * 1024) {
            throw new IllegalStateException("配对帧长度异常：" + len);
        }
        f.data = new byte[len];
        readFully(in, f.data, len);
        return f;
    }

    private static void readFully(InputStream in, byte[] buf, int len) throws Exception {
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) throw new IllegalStateException("配对连接已断开");
            off += n;
        }
    }

    // ------------------------------------------------------------ 最小 protobuf

    static class Proto {
        static byte[] sequence(byte[]... parts) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            for (byte[] p : parts) {
                try {
                    bos.write(p);
                } catch (Exception ignored) {
                }
            }
            return bos.toByteArray();
        }

        static byte[] varintField(int field, long value) {
            int tag = (field << 3) | 0;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bos.write(tag);
            while (value > 0x7f) {
                bos.write((int) ((value & 0x7f) | 0x80));
                value >>= 7;
            }
            bos.write((int) value);
            return bos.toByteArray();
        }

        static byte[] bytesField(int field, byte[] data) {
            int tag = (field << 3) | 2;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bos.write(tag);
            writeVarint(bos, data.length);
            try {
                bos.write(data);
            } catch (Exception ignored) {
            }
            return bos.toByteArray();
        }

        private static void writeVarint(ByteArrayOutputStream bos, int value) {
            while (value > 0x7f) {
                bos.write((value & 0x7f) | 0x80);
                value >>= 7;
            }
            bos.write(value);
        }

        /** 遍历 protobuf 字段，取第一个指定 field 编号的 length-delimited 字节串。 */
        static byte[] firstBytes(byte[] data, int wantedField) {
            try {
                int p = 0;
                while (p < data.length) {
                    int tag = data[p++] & 0xff;
                    int field = tag >> 3;
                    int wire = tag & 7;
                    if (wire == 0) {
                        while (p < data.length && (data[p] & 0x80) != 0) p++;
                        p++;
                    } else if (wire == 2) {
                        int len = 0;
                        int shift = 0;
                        byte b;
                        do {
                            b = data[p++];
                            len |= (b & 0x7f) << shift;
                            shift += 7;
                        } while ((b & 0x80) != 0);
                        byte[] val = new byte[len];
                        System.arraycopy(data, p, val, 0, len);
                        p += len;
                        if (field == wantedField) return val;
                    } else {
                        return null;
                    }
                }
            } catch (Throwable ignored) {
            }
            return null;
        }
    }
}
