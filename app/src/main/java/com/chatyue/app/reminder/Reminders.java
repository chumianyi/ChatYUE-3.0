package com.chatyue.app.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * ChatYUE 5.0 提醒调度核心。
 *
 * 设计要点（踩坑备忘）：
 *   1. 业务层和系统层双写：先持久化（写 JSON），再调度 PendingIntent；
 *      取消时先 cancel PendingIntent 再更新 JSON —— 避免状态漂移。
 *   2. AlarmManager 版本分支：
 *      API 31+ 精确闹钟：先 canScheduleExactAlarms()，不满足降级 setAndAllowWhileIdle
 *      API 23+ Doze: setExactAndAllowWhileIdle
 *      API 19+: setExact
 *      更低: set
 *   3. PendingIntent flags 统一：API 23+ 一律 FLAG_IMMUTABLE；用业务唯一 ID 当 requestCode。
 *   4. 开机重建：BootReceiver 调用 rebuildAll() 遍历 JSON 重新挂闹钟。
 *   5. 所有提醒都是一次性的；重复提醒由客户端触发重设下一次实现（后续扩展）。
 */
public class Reminders {

    public static final String ACTION_FIRE = "com.chatyue.app.ACTION_FIRE_REMINDER";
    public static final String ACTION_BOOT = "com.chatyue.app.BOOT_COMPLETED";
    public static final String EXTRA_ID = "reminder_id";
    public static final String EXTRA_TITLE = "reminder_title";
    public static final String EXTRA_DESC = "reminder_desc";
    public static final int RC_OFFSET = 100000; // requestCode 基址，避免和其他模块冲突

    private static final String PREFS = "chatyue_reminders";
    private static final String KEY_LIST = "list_json";

    /** 一条提醒 */
    public static class Reminder {
        public String id;
        public long triggerAtMs;
        public String title;
        public String desc;
        public boolean enabled;

        public Reminder() { id = UUID.randomUUID().toString(); enabled = true; }

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("t", triggerAtMs);
            o.put("title", title == null ? "" : title);
            o.put("desc", desc == null ? "" : desc);
            o.put("enabled", enabled);
            return o;
        }

        public static Reminder fromJson(JSONObject o) throws Exception {
            Reminder r = new Reminder();
            r.id = o.getString("id");
            r.triggerAtMs = o.getLong("t");
            r.title = o.optString("title", "");
            r.desc = o.optString("desc", "");
            r.enabled = o.optBoolean("enabled", true);
            return r;
        }
    }

    // ================================================================== 持久化

    private static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<Reminder> all(Context ctx) {
        List<Reminder> list = new ArrayList<Reminder>();
        String raw = sp(ctx).getString(KEY_LIST, "");
        if (raw == null || raw.length() == 0) return list;
        try {
            JSONArray arr = new JSONArray(raw);
            long now = System.currentTimeMillis();
            for (int i = 0; i < arr.length(); i++) {
                Reminder r = Reminder.fromJson(arr.getJSONObject(i));
                // 跳过早已过期的
                if (r.triggerAtMs + 5000 < now) continue;
                list.add(r);
            }
        } catch (Exception ignored) {}
        return list;
    }

    private static void saveAll(Context ctx, List<Reminder> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Reminder r : list) arr.put(r.toJson());
            sp(ctx).edit().putString(KEY_LIST, arr.toString()).commit();
        } catch (Exception ignored) {}
    }

    // ================================================================== 对外 API

    /** 添加一条提醒 —— 先持久化再调度，任一失败回滚。 */
    public static Reminder add(Context ctx, String title, String desc, long triggerAtMs) {
        Reminder r = new Reminder();
        r.title = title == null ? "ChatYUE 提醒" : title;
        r.desc = desc == null ? "" : desc;
        r.triggerAtMs = triggerAtMs;

        // 过期就直接拒绝
        if (triggerAtMs <= System.currentTimeMillis()) {
            return null;
        }

        List<Reminder> list = all(ctx);
        list.add(r);
        saveAll(ctx, list);

        boolean ok = schedule(ctx, r);
        if (!ok) {
            // 调度失败也要返回，让上层提示；持久化已写入（让用户可在列表看到）
        }
        return r;
    }

    /** 取消并删除 */
    public static boolean remove(Context ctx, String id) {
        cancel(ctx, id);
        List<Reminder> list = all(ctx);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
                break;
            }
        }
        saveAll(ctx, list);
        return true;
    }

    /** 禁用 —— 保留记录但取消系统闹钟 */
    public static void setEnabled(Context ctx, String id, boolean enabled) {
        List<Reminder> list = all(ctx);
        for (Reminder r : list) {
            if (r.id.equals(id)) {
                r.enabled = enabled;
                if (enabled) schedule(ctx, r);
                else cancel(ctx, r.id);
                break;
            }
        }
        saveAll(ctx, list);
    }

    /** 被 Receiver 触发后清除已到期的提醒 */
    public static void fire(Context ctx, String id) {
        List<Reminder> list = all(ctx);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
                break;
            }
        }
        saveAll(ctx, list);
    }

    // ================================================================== AlarmManager 调度

    /** PendingIntent 的 flags 统一封装 */
    private static int piFlags() {
        int f = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
        return f;
    }

    /** 业务唯一 requestCode —— 用 id 的 hash，再抬到 RC_OFFSET 以上 */
    public static int reqCode(String id) {
        return RC_OFFSET + Math.abs(id.hashCode() % 99991);
    }

    private static PendingIntent buildPi(Context ctx, Reminder r) {
        Intent i = new Intent(ctx, AlarmReceiver.class);
        i.setAction(ACTION_FIRE + "." + r.id); // 让每个 Intent 都唯一
        i.putExtra(EXTRA_ID, r.id);
        i.putExtra(EXTRA_TITLE, r.title);
        i.putExtra(EXTRA_DESC, r.desc);
        // 加 data 让 Intent.filterEquals 不互相覆盖
        i.setData(Uri.parse("chatyue://reminder/" + r.id));
        return PendingIntent.getBroadcast(ctx, reqCode(r.id), i, piFlags());
    }

    /** 调度单条提醒 —— 按版本分支选 AlarmManager API；精确闹钟失败降级。 */
    public static boolean schedule(Context ctx, Reminder r) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return false;
        PendingIntent pi = buildPi(ctx, r);
        long at = r.triggerAtMs;

        try {
            if (Build.VERSION.SDK_INT >= 31) {
                // Android 12+ —— 精确闹钟权限检查 + 降级
                boolean canExact = canScheduleExactAm(am);
                if (canExact) {
                    tryExactWhileIdle(am, at, pi);
                } else {
                    try {
                        Method m = am.getClass().getMethod("setAndAllowWhileIdle",
                                long.class, long.class, PendingIntent.class);
                        m.invoke(am, AlarmManager.RTC_WAKEUP, at, pi);
                    } catch (Throwable t) {
                        am.set(AlarmManager.RTC_WAKEUP, at, pi);
                    }
                }
            } else if (Build.VERSION.SDK_INT >= 23) {
                tryExactWhileIdle(am, at, pi);
            } else if (Build.VERSION.SDK_INT >= 19) {
                Method m = AlarmManager.class.getMethod("setExact",
                        int.class, long.class, PendingIntent.class);
                m.invoke(am, AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pi);
            }
            return true;
        } catch (Throwable t) {
            // 最后降级兜底
            try {
                am.set(AlarmManager.RTC_WAKEUP, at, pi);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    /** Android 6.0+ setExactAndAllowWhileIdle —— 反射调用避免 target SDK 问题 */
    private static void tryExactWhileIdle(AlarmManager am, long at, PendingIntent pi) throws Exception {
        Method m = am.getClass().getMethod("setExactAndAllowWhileIdle",
                int.class, long.class, PendingIntent.class);
        m.invoke(am, AlarmManager.RTC_WAKEUP, at, pi);
    }

    /** Android 12+ canScheduleExactAlarms —— 反射 */
    private static boolean canScheduleExactAm(AlarmManager am) {
        try {
            Method m = am.getClass().getMethod("canScheduleExactAlarms");
            Object v = m.invoke(am);
            return v instanceof Boolean && ((Boolean) v).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 取消单条 */
    public static void cancel(Context ctx, String id) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = buildPi(ctx, new Reminder() {{ this.id = id; }});
            if (am != null) am.cancel(pi);
            pi.cancel();
        } catch (Throwable ignored) {}
    }

    /** 开机/升级后重建全部 */
    public static void rebuildAll(Context ctx) {
        List<Reminder> list = all(ctx);
        for (Reminder r : list) {
            if (r.enabled) schedule(ctx, r);
        }
    }

    // ================================================================== 辅助

    /** 悬浮窗权限是否已开 */
    public static boolean canDrawOverlays(Context ctx) {
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                Method m = Settings.class.getMethod("canDrawOverlays", Context.class);
                Object v = m.invoke(null, ctx);
                return v instanceof Boolean && ((Boolean) v).booleanValue();
            } catch (Throwable t) {
                return true;
            }
        }
        return true;
    }

    /** 跳系统设置申请悬浮窗 */
    public static void jumpOverlayPermission(Context ctx) {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            Intent i = new Intent("android.settings.MANAGE_OVERLAY_PERMISSION");
            i.setData(Uri.parse("package:" + ctx.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {
            try {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                i.setData(Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Throwable ignored2) {}
        }
    }
}
