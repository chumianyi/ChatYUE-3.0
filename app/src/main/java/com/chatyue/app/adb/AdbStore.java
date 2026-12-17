package com.chatyue.app.adb;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * ADB 设备列表 + 密钥材料持久化。
 *
 * 存三类东西：
 *   1. 设备列表 JSON
 *   2. 标准 ADB 连接用的 RSA 2048 密钥对（PKCS#8 / X.509 Base64）
 *   3. Android 11+ 配对成功后拿到的 EC 身份（自签证书 DER + PKCS#8 私钥 DER），
 *      后续 TLS 连接用它做客户端证书。
 */
public class AdbStore {

    private static final String PREFS = "chatyue_adb";
    private static final String KEY_DEVICES = "devices_json";
    private static final String KEY_RSA_PRIV = "rsa_priv";
    private static final String KEY_RSA_PUB = "rsa_pub";
    private static final String KEY_EC_CERT = "ec_cert_der";
    private static final String KEY_EC_PRIV = "ec_priv_der";

    private static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------ 设备列表

    public static List<AdbDevice> all(Context ctx) {
        List<AdbDevice> list = new ArrayList<AdbDevice>();
        String raw = sp(ctx).getString(KEY_DEVICES, "");
        if (raw == null || raw.length() == 0) return list;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                list.add(AdbDevice.fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {}
        return list;
    }

    public static void saveAll(Context ctx, List<AdbDevice> list) {
        try {
            JSONArray arr = new JSONArray();
            for (AdbDevice d : list) arr.put(d.toJson());
            sp(ctx).edit().putString(KEY_DEVICES, arr.toString()).commit();
        } catch (Exception ignored) {}
    }

    public static void add(Context ctx, AdbDevice d) {
        List<AdbDevice> list = all(ctx);
        list.add(d);
        saveAll(ctx, list);
    }

    public static void update(Context ctx, AdbDevice updated) {
        List<AdbDevice> list = all(ctx);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(updated.id)) {
                list.set(i, updated);
                break;
            }
        }
        saveAll(ctx, list);
    }

    public static void remove(Context ctx, String id) {
        List<AdbDevice> list = all(ctx);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
                break;
            }
        }
        saveAll(ctx, list);
    }

    public static AdbDevice findByAlias(Context ctx, String alias) {
        if (alias == null) return null;
        String a = alias.trim();
        List<AdbDevice> list = all(ctx);
        for (AdbDevice d : list) {
            if (d.alias.equals(a)) return d;
        }
        for (AdbDevice d : list) {
            if (d.alias.contains(a) || a.contains(d.alias)) return d;
        }
        return null;
    }

    // ------------------------------------------------------------ RSA 密钥

    public static String getRsaPrivate(Context ctx) {
        return sp(ctx).getString(KEY_RSA_PRIV, "");
    }

    public static String getRsaPublic(Context ctx) {
        return sp(ctx).getString(KEY_RSA_PUB, "");
    }

    public static void saveRsaKey(Context ctx, byte[] pkcs8Priv, byte[] x509Pub) {
        sp(ctx).edit()
                .putString(KEY_RSA_PRIV, Base64.encodeToString(pkcs8Priv, Base64.NO_WRAP))
                .putString(KEY_RSA_PUB, Base64.encodeToString(x509Pub, Base64.NO_WRAP))
                .commit();
    }

    // ------------------------------------------------------------ EC 配对身份

    public static byte[] getEcCert(Context ctx) {
        String s = sp(ctx).getString(KEY_EC_CERT, "");
        return s.length() == 0 ? null : Base64.decode(s, Base64.NO_WRAP);
    }

    public static byte[] getEcPrivate(Context ctx) {
        String s = sp(ctx).getString(KEY_EC_PRIV, "");
        return s.length() == 0 ? null : Base64.decode(s, Base64.NO_WRAP);
    }

    public static void saveEcIdentity(Context ctx, byte[] certDer, byte[] pkcs8Priv) {
        sp(ctx).edit()
                .putString(KEY_EC_CERT, Base64.encodeToString(certDer, Base64.NO_WRAP))
                .putString(KEY_EC_PRIV, Base64.encodeToString(pkcs8Priv, Base64.NO_WRAP))
                .commit();
    }

    public static boolean hasPairedIdentity(Context ctx) {
        return getEcCert(ctx) != null && getEcPrivate(ctx) != null;
    }
}
