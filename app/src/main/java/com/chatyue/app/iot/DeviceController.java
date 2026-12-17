package com.chatyue.app.iot;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 设备控制引擎 —— 所有调用都是阻塞的（调用方需在后台线程）。
 *
 * 动作名兼容 AI 常输出的别名：
 *   开 / on / 1 / true  → 名字里带"开"的动作（如 打开 / 开始煮饭）
 *   关 / off / 0 / false → 名字里带"关"或"停"的动作
 * 找不到别名再按精确动作名匹配。
 */
public class DeviceController {

    public static class ExecResult {
        public final boolean ok;
        public final String message;
        public final String response;

        ExecResult(boolean ok, String message, String response) {
            this.ok = ok;
            this.message = message;
            this.response = response;
        }
    }

    /** 执行动作；actionName 可以是别名或精确动作名；value 可空。 */
    public static ExecResult invoke(SmartDevice d, String actionName, String value) {
        if (d == null || d.host == null || d.host.length() == 0) {
            return new ExecResult(false, "设备地址为空", "");
        }
        SmartDevice.Action action = resolve(d, actionName);
        if (action == null) {
            return new ExecResult(false, "设备「" + d.name + "」没有动作：" + actionName
                    + "（可用：" + actionNames(d) + "）", "");
        }

        String path = action.path == null ? "/" : action.path;
        String body = action.body == null ? "" : action.body;
        if (value != null && value.length() > 0) {
            path = path.replace("{value}", encode(value));
            body = body.replace("{value}", encode(value));
        }
        if (path.startsWith("http://") || path.startsWith("https://")) {
            // 允许写绝对地址
        } else {
            if (!path.startsWith("/")) path = "/" + path;
            path = d.baseUrl() + path;
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(path).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(5000);
            conn.setUseCaches(false);
            conn.setRequestMethod("POST".equalsIgnoreCase(action.method) ? "POST" : "GET");
            conn.setRequestProperty("User-Agent", "ChatYUE/5.1 IoT");
            if ("POST".equalsIgnoreCase(action.method) && body != null && body.length() > 0) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                OutputStream os = conn.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.flush();
                os.close();
            }
            int code = conn.getResponseCode();
            String resp = readBody(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            if (code >= 200 && code < 400) {
                return new ExecResult(true,
                        "已向「" + d.name + "」发送 " + action.name + "（HTTP " + code + "）",
                        resp);
            }
            return new ExecResult(false,
                    "设备返回 HTTP " + code + "：" + clip(resp, 120), resp);
        } catch (Throwable t) {
            return new ExecResult(false,
                    "无法连接「" + d.name + "」（" + d.host + "）：" + t.getMessage()
                            + "。请确认手机和设备在同一 WiFi。", "");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 查询设备状态（找名为"状态"的动作）。 */
    public static ExecResult status(SmartDevice d) {
        return invoke(d, "状态", null);
    }

    /** 别名 → 具体动作解析。 */
    private static SmartDevice.Action resolve(SmartDevice d, String name) {
        if (name == null) return null;
        String n = name.trim();
        // 精确名
        SmartDevice.Action exact = d.findAction(n);
        if (exact != null) return exact;

        boolean wantOn = n.equalsIgnoreCase("on") || n.equals("1")
                || n.equals("true") || n.equals("开") || n.equals("打开")
                || n.equals("开启") || n.equals("开灯") || n.equals("开插座");
        boolean wantOff = n.equalsIgnoreCase("off") || n.equals("0")
                || n.equals("false") || n.equals("关") || n.equals("关闭")
                || n.equals("关掉") || n.equals("关灯");

        for (SmartDevice.Action a : d.actions) {
            if (wantOn && (a.name.contains("开") || a.name.toLowerCase().contains("on"))
                    && !a.name.equals("状态")) {
                return a;
            }
        }
        for (SmartDevice.Action a : d.actions) {
            if (wantOff && (a.name.contains("关") || a.name.contains("停")
                    || a.name.toLowerCase().contains("off"))) {
                return a;
            }
        }
        return null;
    }

    public static String actionNames(SmartDevice d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.actions.size(); i++) {
            if (i > 0) sb.append(" / ");
            sb.append(d.actions.get(i).name);
        }
        return sb.toString();
    }

    private static String encode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String readBody(InputStream in) {
        if (in == null) return "";
        try {
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"), 2048);
            char[] buf = new char[2048];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
            r.close();
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        s = s.replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
