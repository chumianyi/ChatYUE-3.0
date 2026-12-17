package com.chatyue.app.tool;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.lang.reflect.Method;

/**
 * ChatYUE 5.0 手机权限管理
 * 提供:
 *   - 运行时权限 request/check
 *   - 精确闹钟（Android 12+，用反射调用 API 31 方法）
 *   - 自启动权限（小米/华为/OPPO/VIVO/三星）厂商跳转
 *   - 通知权限（Android 13+，用字符串常量）
 *
 * 注：target SDK 30 < 31/33，因此所有新 API 都用字符串常量 + 反射调用。
 */
public class Permissions {

    /** POST_NOTIFICATIONS —— API 33 才有，直接用字符串常量避免编译找不到符号 */
    public static final String POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

    /** ACTION_REQUEST_SCHEDULE_EXACT_ALARM —— API 31，字符串常量 */
    public static final String ACTION_REQUEST_SCHEDULE_EXACT_ALARM =
            "android.settings.REQUEST_SCHEDULE_EXACT_ALARM";

    /** 运行时权限组 —— 需要 requestPermissions() */
    public static final String[] RUNTIME = new String[]{
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
            Manifest.permission.CAMERA,
            POST_NOTIFICATIONS,     // Android 13+，无权限时 requestPermissions 会静默跳过
    };

    /** 权限名 → 中文描述 */
    public static String label(String perm) {
        if (perm == null) return "";
        switch (perm) {
            case Manifest.permission.CALL_PHONE:     return "拨打电话";
            case Manifest.permission.READ_CALENDAR:   return "读取日历";
            case Manifest.permission.WRITE_CALENDAR:  return "写入日历";
            case Manifest.permission.CAMERA:          return "相机";
            case POST_NOTIFICATIONS:                  return "通知";
            default: return perm;
        }
    }

    /** 危险权限是否需要 runtime request */
    public static boolean needsRuntime() {
        return Build.VERSION.SDK_INT >= 23;
    }

    public static boolean granted(Context ctx, String perm) {
        if (Build.VERSION.SDK_INT < 23) return true;
        if (perm == null) return true;
        // Android 13 以下 POST_NOTIFICATIONS 不存在，算 OK
        if (POST_NOTIFICATIONS.equals(perm)
                && Build.VERSION.SDK_INT < 33) return true;
        return ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    /** 同时请求所有运行时权限 */
    public static void requestAll(Activity act, int requestCode) {
        if (Build.VERSION.SDK_INT < 23) return;
        act.requestPermissions(RUNTIME, requestCode);
    }

    /** 请求单个运行时权限 */
    public static void request(Activity act, String perm, int requestCode) {
        if (Build.VERSION.SDK_INT < 23) return;
        if (granted(act, perm)) return;
        act.requestPermissions(new String[]{perm}, requestCode);
    }

    /** 已授予多少项 / 总项数 —— 用于设置页副标题 */
    public static int[] summary(Context ctx) {
        int total = 0, ok = 0;
        for (String p : RUNTIME) {
            if (POST_NOTIFICATIONS.equals(p) && Build.VERSION.SDK_INT < 33) continue;
            total++;
            if (granted(ctx, p)) ok++;
        }
        // 精确闹钟也算一项（Android 12+）
        if (Build.VERSION.SDK_INT >= 31) {
            total++;
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null && canScheduleExactAm(am)) ok++;
        }
        return new int[]{ok, total};
    }

    // --------------------- 特殊权限检查 ---------------------

    /** 精确闹钟（Android 12+）—— 用反射调 API 31 的 canScheduleExactAlarms() */
    public static boolean canScheduleExact(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        return am != null && canScheduleExactAm(am);
    }

    /** 反射调 AlarmManager.canScheduleExactAlarms() */
    private static boolean canScheduleExactAm(AlarmManager am) {
        try {
            Method m = am.getClass().getMethod("canScheduleExactAlarms");
            Object v = m.invoke(am);
            return v instanceof Boolean && ((Boolean) v).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    public static void jumpExactAlarm(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            Intent i = new Intent(ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
            i.setData(Uri.parse("package:" + ctx.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            jumpAppSettings(ctx);
        }
    }

    /** 应用详情设置页 */
    public static void jumpAppSettings(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + ctx.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) {}
    }

    /** 通知设置页 */
    public static void jumpNotificationSettings(Context ctx) {
        try {
            Intent i = new Intent();
            if (Build.VERSION.SDK_INT >= 26) {
                i.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName());
            } else {
                i.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                i.setData(Uri.parse("package:" + ctx.getPackageName()));
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) {}
    }

    /** 自启动 —— 根据厂商跳不同页面，找不到就跳应用详情 */
    public static void jumpAutoStart(Context ctx) {
        String pkg = ctx.getPackageName();
        String[] manufacturer = {Build.MANUFACTURER, Build.BRAND};
        Intent i = null;
        for (String m : manufacturer) {
            if (m == null) continue;
            String mm = m.toLowerCase();
            try {
                if (mm.contains("xiaomi") || mm.contains("redmi") || mm.contains("poco")) {
                    i = new Intent("miui.intent.action.APP_PERM_EDITOR");
                    i.setClassName("com.miui.securitycenter",
                            "com.miui.permcenter.permissions.PermissionsEditorActivity");
                    i.putExtra("extra_pkgname", pkg);
                } else if (mm.contains("huawei") || mm.contains("honor")) {
                    i = new Intent();
                    i.setClassName("com.huawei.systemmanager",
                            "com.huawei.systemmanager.optimize.process.ProtectActivity");
                } else if (mm.contains("oppo") || mm.contains("oneplus") || mm.contains("realme")) {
                    i = new Intent();
                    i.setClassName("com.coloros.safecenter",
                            "com.coloros.safecenter.permission.startup.StartupAppListActivity");
                } else if (mm.contains("vivo") || mm.contains("iqoo")) {
                    i = new Intent();
                    i.setClassName("com.vivo.permissionmanager",
                            "com.vivo.permissionmanager.activity.BgStartUpManagerActivity");
                } else if (mm.contains("samsung")) {
                    i = new Intent();
                    i.setClassName("com.samsung.android.sm",
                            "com.samsung.android.sm.app.dashboard.SmartManagerDashBoardActivity");
                }
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    return;
                }
            } catch (Exception ignored) { i = null; }
        }
        jumpAppSettings(ctx);
    }

    // --------------------- Tools 前置检查 ---------------------

    /** Tools.run() 前检查；返回 null 表示 OK，否则返回中文错误提示 */
    public static String checkFor(String toolName, Context ctx) {
        switch (toolName) {
            case "call":
                if (!granted(ctx, Manifest.permission.CALL_PHONE))
                    return "未授予拨打电话权限，请先在 设置→手机权限 中授权";
                break;
            case "calendar":
                if (!granted(ctx, Manifest.permission.WRITE_CALENDAR))
                    return "未授予日历写入权限，请先在 设置→手机权限 中授权";
                break;
            case "alarm":
                if (Build.VERSION.SDK_INT >= 31 && !canScheduleExact(ctx))
                    return "未授予精确闹钟权限，请先在 设置→手机权限 中授权";
                break;
            case "app":
                // 打开任意 App 不需要权限
                break;
        }
        return null;
    }
}
