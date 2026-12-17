package com.chatyue.app.adb;

import org.json.JSONObject;

import java.util.UUID;

/**
 * 一台通过无线调试连接的安卓设备。
 *
 * 注意（经验对齐）：配对端口和连接端口是两个不同的端口，
 * 配对只在首次建立信任时使用，之后连接只需要 host + connectPort。
 */
public class AdbDevice {

    public String id;
    public String alias;       // 用户起的名字，AI 用它指定设备
    public String host;        // 192.168.x.x
    public int connectPort;    // 无线调试主界面显示的"IP 地址和端口"
    public boolean useTls;     // Android 11+ 配对后走 TLS；老设备走明文 TCP
    public String lastStatus;  // 最近一次连接结果

    public AdbDevice() {
        id = UUID.randomUUID().toString();
        connectPort = 5555;
        useTls = true;
    }

    public String display() {
        return alias + "（" + host + ":" + connectPort + "）";
    }

    public JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("alias", alias);
        o.put("host", host);
        o.put("port", connectPort);
        o.put("tls", useTls);
        o.put("status", lastStatus == null ? "" : lastStatus);
        return o;
    }

    public static AdbDevice fromJson(JSONObject o) {
        AdbDevice d = new AdbDevice();
        d.id = o.optString("id", UUID.randomUUID().toString());
        d.alias = o.optString("alias", "安卓设备");
        d.host = o.optString("host", "");
        d.connectPort = o.optInt("port", 5555);
        d.useTls = o.optBoolean("tls", true);
        d.lastStatus = o.optString("status", "");
        return d;
    }
}
