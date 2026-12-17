package com.chatyue.app.iot;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 一台智能设备的模型。
 *
 * 设计上不绑定任何厂商 SDK —— 设备能力被抽象成一组 HTTP 动作（Action），
 * 兼容 Shelly 智能插座、ESPHome / ESP8266 自制固件、HomeAssistant REST、
 * 涂鸦本地接口等一切能通过局域网 HTTP 控制的设备。
 *
 * 动作在添加设备时从 DeviceTypes 模板拷贝一份，之后用户可自由修改，
 * 模板升级不会覆盖用户自定义。
 */
public class SmartDevice {

    public String id;
    public String name;
    public String type;       // plug / light / rice_cooker / fan / ac / tv / curtain / generic
    public String host;       // 192.168.1.20（不带 http://）
    public int port;          // 80 / 8080 ...
    public boolean https;
    public List<Action> actions = new ArrayList<Action>();

    public static class Action {
        public String name;     // 打开 / 关闭 / 煮饭 ...
        public String method;   // GET / POST
        public String path;     // /relay/0?turn=on ，可用 {value} 占位
        public String body;     // POST body，可空，可用 {value} 占位

        public Action() {}

        public Action(String name, String method, String path) {
            this(name, method, path, "");
        }

        public Action(String name, String method, String path, String body) {
            this.name = name;
            this.method = method;
            this.path = path;
            this.body = body == null ? "" : body;
        }

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("method", method);
            o.put("path", path);
            o.put("body", body);
            return o;
        }

        public static Action fromJson(JSONObject o) {
            Action a = new Action();
            a.name = o.optString("name", "动作");
            a.method = o.optString("method", "GET");
            a.path = o.optString("path", "/");
            a.body = o.optString("body", "");
            return a;
        }
    }

    public SmartDevice() {
        id = UUID.randomUUID().toString();
        port = 80;
        type = "generic";
    }

    public String baseUrl() {
        StringBuilder sb = new StringBuilder();
        sb.append(https ? "https://" : "http://").append(host);
        if (!(port == 80 && !https) && !(port == 443 && https)) {
            sb.append(':').append(port);
        }
        return sb.toString();
    }

    public Action findAction(String name) {
        if (name == null) return null;
        for (Action a : actions) {
            if (a.name.equals(name)) return a;
        }
        return null;
    }

    public JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("type", type);
        o.put("host", host);
        o.put("port", port);
        o.put("https", https);
        JSONArray arr = new JSONArray();
        for (Action a : actions) arr.put(a.toJson());
        o.put("actions", arr);
        return o;
    }

    public static SmartDevice fromJson(JSONObject o) {
        SmartDevice d = new SmartDevice();
        d.id = o.optString("id", UUID.randomUUID().toString());
        d.name = o.optString("name", "未命名设备");
        d.type = o.optString("type", "generic");
        d.host = o.optString("host", "");
        d.port = o.optInt("port", 80);
        d.https = o.optBoolean("https", false);
        d.actions = new ArrayList<Action>();
        JSONArray arr = o.optJSONArray("actions");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                try {
                    d.actions.add(Action.fromJson(arr.getJSONObject(i)));
                } catch (Exception ignored) {
                }
            }
        }
        return d;
    }
}
