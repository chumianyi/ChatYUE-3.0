package com.chatyue.app.adb;

import android.content.Context;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.security.KeyPair;
import java.util.Arrays;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * ADB 无线连接客户端（一次连接执行一条 shell 命令后关闭）。
 *
 * 两种传输：
 *   - 明文 TCP：老设备 / 已通过其他方式授权的设备（adb connect ip:port）
 *   - TLS：Android 11+ 配对成功后，用本地 EC 身份做双向证书校验
 *
 * 标准握手：CNXN → （AUTH TOKEN → SIGNATURE / RSAPUBLICKEY）→ CNXN
 * shell：OPEN → OKAY → WRTE/OKAY 循环 → CLSE
 */
public class AdbClient {

    private final Context ctx;
    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private boolean tls;

    public AdbClient(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    /** 建立连接并完成 CNXN/AUTH 握手。 */
    public void connect(String host, int port, boolean useTls) throws Exception {
        this.tls = useTls;
        Socket raw = new Socket(host, port);
        raw.setTcpNoDelay(true);
        raw.setSoTimeout(12000);

        if (useTls) {
            SSLSocketFactory f = AdbCrypto.pairedTlsFactory(ctx);
            SSLSocket ssl = (SSLSocket) f.createSocket(raw, host, port, true);
            ssl.setUseClientMode(true);
            // ADB 配对/连接要求的 ECDHE-ECDSA-AES128-GCM 套件，设备支持时优先
            try {
                ssl.setEnabledCipherSuites(new String[]{
                        "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256"});
            } catch (Throwable ignored) {
            }
            ssl.startHandshake();
            socket = ssl;
        } else {
            socket = raw;
        }
        in = socket.getInputStream();
        out = socket.getOutputStream();
        handshake();
    }

    private void handshake() throws Exception {
        byte[] banner = "host::\0".getBytes("UTF-8");
        AdbProtocol.write(out, AdbProtocol.A_CNXN, AdbProtocol.A_VERSION,
                AdbProtocol.MAX_PAYLOAD, banner);

        KeyPair rsa = AdbCrypto.ensureRsaKey(ctx);
        boolean signatureTried = false;
        boolean pubkeySent = false;

        for (int guard = 0; guard < 6; guard++) {
            AdbProtocol.Message m = AdbProtocol.read(in);
            if (m.command == AdbProtocol.A_CNXN) {
                return; // 握手成功
            }
            if (m.command == AdbProtocol.A_AUTH && m.arg0 == AdbProtocol.AUTH_TOKEN
                    && m.data != null) {
                if (!signatureTried) {
                    // 第一个 TOKEN：尝试用本地私钥签名
                    signatureTried = true;
                    byte[] sig = AdbCrypto.signToken(rsa, m.data);
                    AdbProtocol.write(out, AdbProtocol.A_AUTH,
                            AdbProtocol.AUTH_SIGNATURE, 0, sig);
                } else if (!pubkeySent) {
                    // 服务端不认签名（第二个 TOKEN）：上交公钥等授权
                    pubkeySent = true;
                    String text = AdbCrypto.adbPublicKeyText(rsa);
                    byte[] payload = (text + "\0").getBytes("UTF-8");
                    AdbProtocol.write(out, AdbProtocol.A_AUTH,
                            AdbProtocol.AUTH_RSAPUBLICKEY, 0, payload);
                } else {
                    throw new Exception("设备拒绝了本端 ADB 公钥（未授权）。"
                            + "Android 11+ 请先用配对码完成配对。");
                }
            } else {
                throw new Exception("握手阶段收到意外消息：" + m.commandName());
            }
        }
        throw new Exception("ADB 握手超时");
    }

    /** 执行 shell 命令并收集全部输出。 */
    public String shell(String command) throws Exception {
        if (socket == null || socket.isClosed()) {
            throw new IllegalStateException("连接未建立");
        }
        int localId = 0x4000 + (int) (System.currentTimeMillis() % 0x8fff);
        byte[] open = ("shell:" + command + "\0").getBytes("UTF-8");
        AdbProtocol.write(out, AdbProtocol.A_OPEN, localId, 0, open);

        StringBuilder sb = new StringBuilder();
        int remoteId = 0;
        long deadline = System.currentTimeMillis() + 20000;

        while (System.currentTimeMillis() < deadline) {
            AdbProtocol.Message m = AdbProtocol.read(in);
            if (m.command == AdbProtocol.A_OKAY) {
                // arg0=对端看到的 localId，arg1=对端的 remoteId
                remoteId = m.arg1;
                continue;
            }
            if (m.command == AdbProtocol.A_WRTE) {
                if (m.data != null && m.data.length > 0) {
                    sb.append(new String(m.data, "UTF-8"));
                }
                // 收到数据必须回 OKAY 告知窗口可用
                AdbProtocol.write(out, AdbProtocol.A_OKAY, m.arg1, m.arg0, new byte[0]);
                continue;
            }
            if (m.command == AdbProtocol.A_CLSE) {
                // 礼貌回一个 CLSE
                try {
                    AdbProtocol.write(out, AdbProtocol.A_CLSE,
                            remoteId == 0 ? m.arg1 : localId,
                            remoteId == 0 ? m.arg0 : remoteId, new byte[0]);
                } catch (Throwable ignored) {
                }
                break;
            }
        }
        return sb.toString();
    }

    public void close() {
        try {
            if (socket != null) socket.close();
        } catch (Throwable ignored) {
        }
        socket = null;
    }

    // ------------------------------------------------------------ 便捷方法

    /** 一次性连接 + 执行 + 关闭。 */
    public static String exec(Context ctx, AdbDevice d, String command) throws Exception {
        AdbClient c = new AdbClient(ctx);
        try {
            c.connect(d.host, d.connectPort, d.useTls);
            return c.shell(command);
        } finally {
            c.close();
        }
    }

    /** 连通性测试。 */
    public static String test(Context ctx, AdbDevice d) {
        AdbClient c = new AdbClient(ctx);
        try {
            c.connect(d.host, d.connectPort, d.useTls);
            String out = c.shell("getprop ro.build.version.release");
            String model = c.shell("getprop ro.product.model");
            return "连接成功 · Android " + out.trim() + " · " + model.trim();
        } catch (Throwable t) {
            return "连接失败：" + t.getMessage();
        } finally {
            c.close();
        }
    }

    /** 仅供调试：字节数组预览。 */
    static String preview(byte[] b) {
        return Arrays.toString(b);
    }
}
