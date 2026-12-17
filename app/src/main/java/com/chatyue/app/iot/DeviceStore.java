package com.chatyue.app.iot;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 智能设备持久化 —— 独立 prefs 文件，JSON 数组。 */
public class DeviceStore {

    private static final String PREFS = "chatyue_iot_devices";
    private static final String KEY_LIST = "list_json";

    private static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<SmartDevice> all(Context ctx) {
        List<SmartDevice> list = new ArrayList<SmartDevice>();
        String raw = sp(ctx).getString(KEY_LIST, "");
        if (raw == null || raw.length() == 0) return list;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                list.add(SmartDevice.fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {}
        return list;
    }

    public static void saveAll(Context ctx, List<SmartDevice> list) {
        try {
            JSONArray arr = new JSONArray();
            for (SmartDevice d : list) arr.put(d.toJson());
            sp(ctx).edit().putString(KEY_LIST, arr.toString()).commit();
        } catch (Exception ignored) {}
    }

    public static void add(Context ctx, SmartDevice d) {
        List<SmartDevice> list = all(ctx);
        list.add(d);
        saveAll(ctx, list);
    }

    public static void update(Context ctx, SmartDevice updated) {
        List<SmartDevice> list = all(ctx);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(updated.id)) {
                list.set(i, updated);
                break;
            }
        }
        saveAll(ctx, list);
    }

    public static void remove(Context ctx, String id) {
        List<SmartDevice> list = all(ctx);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
                break;
            }
        }
        saveAll(ctx, list);
    }

    /** 按名称或别名模糊查找设备（AI 工具调用用）。 */
    public static SmartDevice findByName(Context ctx, String name) {
        if (name == null) return null;
        String n = name.trim();
        List<SmartDevice> list = all(ctx);
        // 精确优先
        for (SmartDevice d : list) {
            if (d.name.equals(n)) return d;
        }
        // 包含匹配
        for (SmartDevice d : list) {
            if (d.name.contains(n) || n.contains(d.name)) return d;
        }
        return null;
    }
}
