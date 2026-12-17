package com.chatyue.app.data;

import android.content.Context;
import android.net.Uri;

import com.chatyue.app.net.HttpTransport;
import com.chatyue.app.net.RequestQueue;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 5.1 登录账号：ChatYUE 开放平台标准授权流程。
 *
 * 1. WebView 打开 {@link #WEB_BASE} 的 /auth 授权页；
 * 2. 用户确认后服务端回调自定义 scheme：chatyue://oauth?success=1&key=...&user=...；
 * 3. 客户端拦截回调，保存 API Key 与用户 JSON；
 * 4. 之后 /v1/userinfo、/v1/checkin 等接口全部走 24512 端口、Bearer 鉴权。
 */
public final class Account {

    /** Web 服务：控制台 / 授权页 / 技能商店。 */
    public static final String WEB_BASE = "http://137.175.107.153:24513";
    /** API 服务：OpenAI 兼容接口 / 用户信息 / 签到。 */
    public static final String API_BASE = "http://137.175.107.153:24512";
    /** 授权完成后的回调 scheme，由 WebView 拦截。 */
    public static final String CALLBACK_SCHEME = "chatyue://oauth";

    private static final String CLIENT_NAME = "ChatYUE安卓版";
    private static final String UA = "ChatYUE/5.1";

    private Account() {
    }

    // ------------------------------------------------- 授权流程

    /** 拼授权地址。state 由页面生成，回调时原样校验防 CSRF。 */
    public static String authUrl(String state) {
        return WEB_BASE + "/auth?redirect_uri=" + Uri.encode(CALLBACK_SCHEME)
                + "&state=" + Uri.encode(state == null ? "" : state)
                + "&client=" + Uri.encode(CLIENT_NAME);
    }

    /**
     * 解析授权回调。
     * 成功：保存 key 与用户 JSON，返回 null；失败：返回错误文案。
     */
    public static String handleCallback(Context c, Uri uri) {
        if (uri == null) return "授权回调地址无效";
        String success = uri.getQueryParameter("success");
        if (!"1".equals(success)) return "授权未完成或已被取消";
        String key = uri.getQueryParameter("key");
        if (key == null || key.trim().length() == 0) return "回调缺少 API Key";
        key = key.trim();

        String user = uri.getQueryParameter("user");
        if (user != null && user.trim().length() > 0) {
            try {
                JSONObject o = new JSONObject(user);
                // 回调里的 user JSON 本身带 key，缺了就补上，保证本地资料完整
                if (!o.has("key")) o.put("key", key);
                setInfo(c, o.toString());
            } catch (Exception e) {
                setInfo(c, user);
            }
        }
        setSk(c, key);
        // 清掉 5.0 旧版 cookie 登录的残留
        Prefs.setString(c, Prefs.KEY_ACCOUNT_COOKIE, "");
        return null;
    }

    // ------------------------------------------------- 本地状态

    /** 5.1 起登录态以 API Key 为准。 */
    public static boolean loggedIn(Context c) {
        return sk(c) != null;
    }

    /** 登录后服务端返回的账户 JSON（username / quota / total_used / role 等）。 */
    public static String info(Context c) {
        return Prefs.getString(c, Prefs.KEY_ACCOUNT_INFO, "");
    }

    public static void setInfo(Context c, String infoJson) {
        Prefs.setString(c, Prefs.KEY_ACCOUNT_INFO, infoJson == null ? "" : infoJson);
    }

    /** 授权下发的 sk；ChatClient 优先使用，为空时回退到 Providers.BUILTIN_KEY。 */
    public static String sk(Context c) {
        String s = Prefs.getString(c, Prefs.KEY_ACCOUNT_SK, "");
        return s == null || s.length() == 0 ? null : s;
    }

    public static void setSk(Context c, String sk) {
        Prefs.setString(c, Prefs.KEY_ACCOUNT_SK, sk == null ? "" : sk);
    }

    public static void logout(Context c) {
        Prefs.setString(c, Prefs.KEY_ACCOUNT_COOKIE, "");
        Prefs.setString(c, Prefs.KEY_ACCOUNT_INFO, "");
        Prefs.setString(c, Prefs.KEY_ACCOUNT_SK, "");
    }

    public static String nickname(Context c) {
        try {
            String raw = info(c);
            if (raw.length() == 0) return "";
            JSONObject o = new JSONObject(raw);
            return o.optString("username", o.optString("nickname", ""));
        } catch (Exception e) {
            return "";
        }
    }

    public static String quota(Context c) {
        try {
            String raw = info(c);
            if (raw.length() == 0) return "";
            JSONObject o = new JSONObject(raw);
            String[] keys = {"quota", "balance", "credits", "points", "credit", "tokens"};
            for (int i = 0; i < keys.length; i++) {
                String v = o.optString(keys[i], "");
                if (v != null && v.length() > 0 && !"null".equals(v)) return v;
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------- 远程拉取账户 / 签到

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    /** GET /v1/userinfo（Bearer），结果写回本地账户 JSON。 */
    public static void refreshInfo(final Context c, final Callback cb) {
        RequestQueue.get().submit(new Runnable() {
            public void run() {
                final String key = sk(c);
                if (key == null) {
                    postResult(cb, false, "尚未登录，请先授权");
                    return;
                }
                try {
                    String body = HttpTransport.get(API_BASE + "/v1/userinfo", key);
                    JSONObject o = new JSONObject(body);
                    setInfo(c, o.toString());
                    postResult(cb, true, "已同步账户信息");
                } catch (Exception e) {
                    String msg = e.getMessage() == null ? "拉取账户信息失败" : e.getMessage();
                    if (msg != null && msg.contains("401")) msg = "登录已失效，请重新授权";
                    postResult(cb, false, msg);
                }
            }
        });
    }

    /** POST /v1/checkin（Bearer）。成功返回 added/quota；当天已签服务端返回 400。 */
    public static void checkin(final Context c, final Callback cb) {
        RequestQueue.get().submit(new Runnable() {
            public void run() {
                final String key = sk(c);
                if (key == null) {
                    postResult(cb, false, "尚未登录，请先授权");
                    return;
                }
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(API_BASE + "/v1/checkin").openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(15000);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Authorization", "Bearer " + key);
                    conn.setRequestProperty("User-Agent", UA);
                    conn.setRequestProperty("Content-Type", "application/json");
                    conn.setRequestProperty("Accept", "application/json");
                    conn.getOutputStream().write("{}".getBytes("UTF-8"));
                    conn.getOutputStream().flush();

                    int code = conn.getResponseCode();
                    String body = readAll(conn);
                    if (code < 400) {
                        String msg = "签到成功";
                        try {
                            JSONObject o = new JSONObject(body);
                            int added = o.optInt("added", 0);
                            if (added > 0) msg = "签到成功，新增 " + added + " 额度";
                            if (o.has("quota")) {
                                // 顺手把最新额度合并进本地账户资料
                                try {
                                    JSONObject info = new JSONObject(info(c));
                                    info.put("quota", o.opt("quota"));
                                    setInfo(c, info.toString());
                                } catch (Exception ignored) {
                                }
                            }
                        } catch (Exception ignored) {
                        }
                        postResult(cb, true, msg);
                        refreshInfo(c, null);
                    } else if (code == 400) {
                        postResult(cb, false, "今天已经签到过了，明天再来");
                    } else if (code == 401) {
                        postResult(cb, false, "登录已失效，请重新授权");
                    } else {
                        postResult(cb, false, "签到失败（HTTP " + code + "）");
                    }
                } catch (final Throwable t) {
                    postResult(cb, false, t.getMessage() == null ? "签到失败" : t.getMessage());
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    private static void postResult(final Callback cb, final boolean ok, final String message) {
        if (cb == null) return;
        RequestQueue.get().postMain(new Runnable() {
            public void run() {
                cb.onResult(ok, message);
            }
        });
    }

    private static String readAll(HttpURLConnection conn) throws Exception {
        java.io.InputStream in = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (in == null) return "";
        java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"), 4096);
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[4096];
        int n;
        while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        try { r.close(); } catch (Exception ignored) {}
        return sb.toString();
    }
}
