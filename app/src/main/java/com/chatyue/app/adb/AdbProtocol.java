package com.chatyue.app.adb;

import java.io.DataInput;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.CRC32;

/**
 * ADB 线协议常量与消息帧读写。
 *
 * 帧头 24 字节，全部小端：
 *   command(4) arg0(4) arg1(4) dataLength(4) dataCrc32(4) magic(4=cmd^0xffffffff)
 */
public class AdbProtocol {

    public static final int A_VERSION = 0x01000000;
    public static final int MAX_PAYLOAD = 256 * 1024;

    public static final int A_CNXN = 0x4e584e43;
    public static final int A_AUTH = 0x48545541;
    public static final int A_OPEN = 0x4e45504f;
    public static final int A_WRTE = 0x45545257;
    public static final int A_CLSE = 0x45534c43;
    public static final int A_OKAY = 0x59414b4f;
    public static final int A_SYNC = 0x434e5953;
    public static final int A_STLS = 0x534c5453;

    public static final int AUTH_TOKEN = 1;
    public static final int AUTH_SIGNATURE = 2;
    public static final int AUTH_RSAPUBLICKEY = 3;

    public static class Message {
        public int command;
        public int arg0;
        public int arg1;
        public byte[] data;

        public String commandName() {
            return new String(new byte[]{
                    (byte) (command & 0xff),
                    (byte) ((command >> 8) & 0xff),
                    (byte) ((command >> 16) & 0xff),
                    (byte) ((command >> 24) & 0xff)});
        }
    }

    public static void write(OutputStream out, int command, int arg0, int arg1, byte[] data)
            throws IOException {
        if (data == null) data = new byte[0];
        CRC32 crc = new CRC32();
        crc.update(data);
        byte[] head = new byte[24];
        putLe32(head, 0, command);
        putLe32(head, 4, arg0);
        putLe32(head, 8, arg1);
        putLe32(head, 12, data.length);
        putLe32(head, 16, (int) crc.getValue());
        putLe32(head, 20, command ^ 0xffffffff);
        synchronized (out) {
            out.write(head);
            if (data.length > 0) out.write(data);
            out.flush();
        }
    }

    public static Message read(InputStream in) throws IOException {
        byte[] head = new byte[24];
        readFully(in, head, 24);
        Message m = new Message();
        m.command = getLe32(head, 0);
        m.arg0 = getLe32(head, 4);
        m.arg1 = getLe32(head, 8);
        int len = getLe32(head, 12);
        int crc = getLe32(head, 16);
        int magic = getLe32(head, 20);
        if (magic != (m.command ^ 0xffffffff)) {
            throw new IOException("ADB 帧 magic 校验失败：" + m.commandName());
        }
        if (len < 0 || len > MAX_PAYLOAD + 4096) {
            throw new IOException("ADB 帧长度异常：" + len);
        }
        m.data = new byte[len];
        readFully(in, m.data, len);
        CRC32 calc = new CRC32();
        calc.update(m.data);
        if (((int) calc.getValue()) != crc) {
            throw new IOException("ADB 帧 CRC32 校验失败");
        }
        return m;
    }

    private static void readFully(InputStream in, byte[] buf, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) throw new IOException("ADB 连接已断开");
            off += n;
        }
    }

    static void putLe32(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
        b[off + 2] = (byte) ((v >> 16) & 0xff);
        b[off + 3] = (byte) ((v >> 24) & 0xff);
    }

    static int getLe32(byte[] b, int off) {
        return (b[off] & 0xff)
                | ((b[off + 1] & 0xff) << 8)
                | ((b[off + 2] & 0xff) << 16)
                | ((b[off + 3] & 0xff) << 24);
    }

    /** 读消息时带超时保护：调用方先 setSoTimeout。 */
    public static Message readWith(DataInputStream in) throws IOException {
        return read(in);
    }

    /** DataInput 占位引用，避免未使用告警（部分 ROM 上需要显式类型）。 */
    static Class<?> dataInputRef() {
        return DataInput.class;
    }
}
