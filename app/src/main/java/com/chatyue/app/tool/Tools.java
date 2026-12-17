package com.chatyue.app.tool;

import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.widget.Toast;

import com.chatyue.app.reminder.Reminders;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ChatYUE Agent 工具调度器。
 *
 * 协议（写进 system prompt 让模型遵守）：
 *   当你需要调用工具时，在回复里写一行：
 *     <tool name="call">手机号</tool>
 *     <tool name="calendar">标题|YYYY-MM-DD HH:mm|描述(可选)</tool>
 *     <tool name="alarm">HH:mm|标签(可选)</tool>
 *     <tool name="app">包名 或 app 名</tool>
 *   客户端会暂停流式、执行工具、把结果以"工具结果：..."的形式追加下一轮 user 消息。
 */
public final class Tools {

    public static final String PROTOCOL =
            "\n\n==== ChatYUE 手机能力工具协议 ====\n" +
            "当你需要让用户的手机帮你做事时，请在回复里输出 XML 标签，客户端会自动执行。\n" +
            "标签必须独占一行，且一个 tool 标签只调用一个能力。\n\n" +
            "可用工具：\n" +
            "  <tool name=\"call\">手机号</tool>\n" +
            "    例：<tool name=\"call\">13800138000</tool>\n" +
            "    效果：打开手机拨号界面并预填号码，由用户确认拨打。\n\n" +
            "  <tool name=\"calendar\">标题|YYYY-MM-DD HH:mm[|描述]</tool>\n" +
            "    例：<tool name=\"calendar\">产品评审|2026-12-08 14:30|和客户过 v1 范围</tool>\n" +
            "    效果：打开系统日历的新建事件界面并预填时间。\n\n" +
            "  <tool name=\"alarm\">HH:mm[|标签]</tool>\n" +
            "    例：<tool name=\"alarm\">08:00|起床准备</tool>\n" +
            "    效果：打开系统闹钟的新建闹钟界面并预填时间（用户手动保存后生效）。\n\n" +
            "  <tool name=\"remind\">时间|标题[|描述]</tool>\n" +
            "    时间可以是：YYYY-MM-DD HH:mm、HH:mm、30分钟后、2小时后、1天以后。\n" +
            "    例：<tool name=\"remind\">2026-12-08 09:30|记得开会|带上电脑和资料</tool>\n" +
            "    例：<tool name=\"remind\">30分钟后|帮我关灯</tool>\n" +
            "    例：<tool name=\"remind\">08:00|起床准备</tool>\n" +
            "    效果：ChatYUE 自己设的定时提醒 —— 到点会弹全屏闹钟（大声响 + 结束按钮）+ 发通知。\n\n" +
            "  <tool name=\"app\">包名 或 应用名</tool>\n" +
            "    例：<tool name=\"app\">com.tencent.mm</tool>  或  <tool name=\"app\">微信</tool>\n" +
            "    效果：直接打开目标 App；找不到就弹应用选择器。\n\n" +
            "  <tool name=\"device\">设备名|动作[|参数]</tool>\n" +
            "    控制用户在「智能设备」页添加的局域网设备（插座、灯、电饭煲、风扇、空调等）。\n" +
            "    动作：on/off（或 开/关）、状态，以及设备自带的命名动作（如 开始煮饭、保温、亮度）。\n" +
            "    例：<tool name=\"device\">客厅插座|off</tool>\n" +
            "    例：<tool name=\"device\">卧室灯|亮度|80</tool>\n" +
            "    例：<tool name=\"device\">厨房电饭煲|开始煮饭</tool>\n" +
            "    效果：向设备发 HTTP 指令，成功/失败都会把结果回传给你。\n\n" +
            "  <tool name=\"phone\">设备别名|动作|参数…</tool>\n" +
            "    控制用户在「无线调试」页配对连接的另一台安卓 11+ 设备（通过 ADB shell）。\n" +
            "    动作：tap(x|y)、swipe(x1|y1|x2|y2|时长)、text(文字)、key(home/back/recents/power/volume_up/volume_down/enter)、launch(包名)、shell(原始命令)。\n" +
            "    例：<tool name=\"phone\">卧室手机|key|home</tool>\n" +
            "    例：<tool name=\"phone\">卧室手机|launch|com.tencent.mm</tool>\n" +
            "    例：<tool name=\"phone\">测试机|tap|540|960</tool>\n" +
            "    效果：在远程设备上执行对应 ADB 指令，回传执行结果。\n\n" +
            "注意：\n" +
            "1. tool 标签请放在你认为合适的位置，通常在回复末尾或紧接要调用的意图之后。\n" +
            "2. 同一回复里可以有多个 tool 标签，客户端会按顺序全部执行。\n" +
            "3. 工具执行完后，客户端会把结果（成功 / 失败 / 权限请求）再发回给你，" +
            "你据此决定下一步怎么回应用户。\n" +
            "4. alarm 和 remind 区别：alarm 打开系统闹钟界面让用户确认保存；remind 直接设置、" +
            "到点 ChatYUE 自己响全屏闹钟 + 通知（需要通知和自启动权限）。\n";

    public static final Pattern TOOL_PATTERN = Pattern.compile(
            "<tool\\s+name=\"([^\"]+)\">([^<]*)</tool>", Pattern.CASE_INSENSITIVE);

    public static class Result {
        public final String toolName;
        public final String arg;
        public final boolean ok;
        public final String message;

        public Result(String name, String arg, boolean ok, String message) {
            this.toolName = name;
            this.arg = arg;
            this.ok = ok;
            this.message = message;
        }

        public String asUserMessage() {
            return (ok ? "[工具成功] " : "[工具失败] ") + toolName + "(" + arg + ") → " + message;
        }
    }

    private Tools() {
    }

    /** 返回回复里出现的所有 tool 调用。 */
    public static java.util.List<Monomatch> extract(String text) {
        java.util.ArrayList<Monomatch> out = new java.util.ArrayList<Monomatch>();
        if (text == null) return out;
        Matcher m = TOOL_PATTERN.matcher(text);
        while (m.find()) {
            out.add(new Monomatch(m.group(1).trim().toLowerCase(), m.group(2) == null ? "" : m.group(2).trim(),
                    m.start(), m.end()));
        }
        return out;
    }

    /** 移除回复里的 tool 标签，让用户界面只看自然语言部分。 */
    public static String strip(String text) {
        if (text == null) return "";
        return TOOL_PATTERN.matcher(text).replaceAll("").trim();
    }

    public static class Monomatch {
        public final String name;
        public final String arg;
        public final int start;
        public final int end;

        public Monomatch(String name, String arg, int s, int e) {
            this.name = name;
            this.arg = arg;
            this.start = s;
            this.end = e;
        }
    }

    public static Result run(Context ctx, Monomatch m) {
        if ("call".equals(m.name)) {
            String err = Permissions.checkFor("call", ctx);
            if (err != null) return new Result(m.name, m.arg, false, err);
            return call(ctx, m.arg);
        }
        if ("calendar".equals(m.name)) {
            String err = Permissions.checkFor("calendar", ctx);
            if (err != null) return new Result(m.name, m.arg, false, err);
            return calendar(ctx, m.arg);
        }
        if ("alarm".equals(m.name)) {
            String err = Permissions.checkFor("alarm", ctx);
            if (err != null) return new Result(m.name, m.arg, false, err);
            return alarm(ctx, m.arg);
        }
        if ("remind".equals(m.name)) {
            return remind(ctx, m.arg);
        }
        if ("app".equals(m.name)) return openApp(ctx, m.arg);
        if ("device".equals(m.name)) return iotDevice(ctx, m.arg);
        if ("phone".equals(m.name)) return adbPhone(ctx, m.arg);
        return new Result(m.name, m.arg, false, "未知工具：" + m.name);
    }

    // ---- 智能设备 / 远程手机 -------------------------------------------

    public static Result iotDevice(Context ctx, String arg) {
        if (Build.VERSION.SDK_INT < 21) {
            return new Result("device", arg, false,
                    "智能设备功能需要 Android 5.0 以上系统");
        }
        if (arg == null || arg.length() == 0) {
            return new Result("device", "", false, "参数为空：需要 设备名|动作[|参数]");
        }
        String[] parts = arg.split("\\|");
        if (parts.length < 2) {
            return new Result("device", arg, false,
                    "参数不完整，格式：设备名|动作[|参数]，例如 客厅插座|off");
        }
        String name = parts[0].trim();
        String action = parts[1].trim();
        String value = parts.length >= 3 ? parts[2].trim() : null;

        com.chatyue.app.iot.SmartDevice d =
                com.chatyue.app.iot.DeviceStore.findByName(ctx, name);
        if (d == null) {
            List<com.chatyue.app.iot.SmartDevice> all =
                    com.chatyue.app.iot.DeviceStore.all(ctx);
            StringBuilder names = new StringBuilder();
            for (com.chatyue.app.iot.SmartDevice x : all) {
                if (names.length() > 0) names.append("、");
                names.append(x.name);
            }
            return new Result("device", arg, false,
                    "找不到设备「" + name + "」。" +
                            (all.isEmpty() ? "用户还没添加任何智能设备，请引导到 设置→智能设备 添加。"
                                    : "现有设备：" + names));
        }
        com.chatyue.app.iot.DeviceController.ExecResult r =
                com.chatyue.app.iot.DeviceController.invoke(d, action,
                        (value == null || value.length() == 0) ? null : value);
        return new Result("device", arg, r.ok, r.message);
    }

    public static Result adbPhone(Context ctx, String arg) {
        if (Build.VERSION.SDK_INT < 21) {
            return new Result("phone", arg, false,
                    "无线调试功能需要 Android 5.0 以上系统");
        }
        if (arg == null || arg.length() == 0) {
            return new Result("phone", "", false, "参数为空：需要 设备别名|动作|参数…");
        }
        String[] parts = arg.split("\\|");
        if (parts.length < 2) {
            return new Result("phone", arg, false,
                    "参数不完整，格式：设备别名|动作|参数…，例如 卧室手机|key|home");
        }
        String alias = parts[0].trim();
        String action = parts[1].trim();
        // 剩余片段重新拼回，保留 shell 命令里可能出现的 | 字符
        StringBuilder args = new StringBuilder();
        for (int i = 2; i < parts.length; i++) {
            if (i > 2) args.append("|");
            args.append(parts[i]);
        }

        com.chatyue.app.adb.AdbDevice d =
                com.chatyue.app.adb.AdbStore.findByAlias(ctx, alias);
        if (d == null) {
            List<com.chatyue.app.adb.AdbDevice> all =
                    com.chatyue.app.adb.AdbStore.all(ctx);
            StringBuilder names = new StringBuilder();
            for (com.chatyue.app.adb.AdbDevice x : all) {
                if (names.length() > 0) names.append("、");
                names.append(x.alias);
            }
            return new Result("phone", arg, false,
                    "找不到远程设备「" + alias + "」。" +
                            (all.isEmpty()
                                    ? "用户还没配对设备，请引导到 设置→无线调试 完成 Android 11+ 配对。"
                                    : "已保存设备：" + names));
        }
        com.chatyue.app.adb.AdbActions.Outcome o =
                com.chatyue.app.adb.AdbActions.dispatch(ctx, d, action, args.toString());
        return new Result("phone", arg, o.ok, o.message);
    }

    // ---- 4 个工具实现 -------------------------------------------------

    public static Result call(Context ctx, String phone) {
        if (phone == null || phone.length() == 0) return new Result("call", "", false, "号码为空");
        // 去掉非数字字符（保留 + 开头）
        String clean = phone.replaceAll("[^0-9+]", "");
        try {
            Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + clean));
            dial.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(dial);
            toast(ctx, "已打开拨号：" + clean);
            return new Result("call", clean, true, "已打开系统拨号界面，号码 " + clean);
        } catch (Exception e) {
            return new Result("call", clean, false, "无法打开拨号：" + e.getMessage());
        }
    }

    public static Result calendar(Context ctx, String arg) {
        if (arg == null || arg.length() == 0) return new Result("calendar", "", false, "参数为空");
        String[] parts = arg.split("\\|");
        String title = parts[0].trim();
        String time = parts.length > 1 ? parts[1].trim() : "";
        String desc = parts.length > 2 ? parts[2].trim() : "";
        long epoch;
        if (time.length() > 0) {
            epoch = parseDateTime(time);
        } else {
            epoch = System.currentTimeMillis();
        }
        try {
            Intent intent = new Intent(Intent.ACTION_INSERT);
            intent.setType("vnd.android.cursor.item/event");
            intent.putExtra(CalendarContract.Events.TITLE, title);
            intent.putExtra(CalendarContract.Events.DESCRIPTION, desc);
            intent.putExtra(CalendarContract.Events.EVENT_LOCATION, "");
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(epoch);
            intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, epoch);
            intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, epoch + 60 * 60 * 1000);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            ctx.startActivity(intent);
            toast(ctx, "已打开日历：" + title);
            return new Result("calendar", title + " @ " + time, true, "已预填事件 " + title);
        } catch (Exception e) {
            return new Result("calendar", title, false, "无法打开日历：" + e.getMessage());
        }
    }

    public static Result alarm(Context ctx, String arg) {
        if (arg == null || arg.length() == 0) return new Result("alarm", "", false, "参数为空");
        String[] parts = arg.split("\\|");
        String hm = parts[0].trim();
        String label = parts.length > 1 ? parts[1].trim() : "";
        try {
            Intent intent;
            // ACTION_SET_ALARM API 9+，ACTION_EDIT_ALARM API 23+ 更友好
            if (Build.VERSION.SDK_INT >= 23) {
                intent = new Intent(AlarmClock.ACTION_SET_ALARM);
                intent.putExtra(AlarmClock.EXTRA_HOUR, parseHour(hm));
                intent.putExtra(AlarmClock.EXTRA_MINUTES, parseMinute(hm));
                intent.putExtra(AlarmClock.EXTRA_MESSAGE, label);
                intent.putExtra(AlarmClock.EXTRA_VIBRATE, true);
                intent.putExtra(AlarmClock.EXTRA_SKIP_UI, false); // 让用户看一下再保存
            } else {
                intent = new Intent(AlarmClock.ACTION_SET_ALARM);
                intent.putExtra("android.intent.extra.alarm.HOUR", parseHour(hm));
                intent.putExtra("android.intent.extra.alarm.MINUTES", parseMinute(hm));
                if (label.length() > 0) intent.putExtra("android.intent.extra.alarm.MESSAGE", label);
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            toast(ctx, "已打开闹钟：" + hm + (label.length() > 0 ? " " + label : ""));
            return new Result("alarm", hm + " " + label, true, "已预填闹钟 " + hm);
        } catch (Exception e) {
            return new Result("alarm", hm, false, "无法打开闹钟：" + e.getMessage());
        }
    }

    public static Result remind(Context ctx, String arg) {
        if (arg == null || arg.length() == 0) return new Result("remind", "", false, "参数为空");
        String[] parts = arg.split("\\|");
        String timeStr = parts[0].trim();
        String title = parts.length > 1 ? parts[1].trim() : "ChatYUE 提醒";
        String desc = parts.length > 2 ? parts[2].trim() : "";

        long atMs = parseRemindTime(timeStr);
        if (atMs <= 0) return new Result("remind", timeStr, false,
                "无法解析时间，请用 'YYYY-MM-DD HH:mm'、'HH:mm'、'30分钟后' 等格式");
        if (atMs <= System.currentTimeMillis()) {
            // 太小，当作今天/明天
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(atMs);
            if (c.getTimeInMillis() < System.currentTimeMillis()) {
                c.add(Calendar.DAY_OF_YEAR, 1);
                atMs = c.getTimeInMillis();
            }
        }

        com.chatyue.app.reminder.Reminders.Reminder r =
                com.chatyue.app.reminder.Reminders.add(ctx, title, desc, atMs);
        if (r == null) {
            return new Result("remind", timeStr + " " + title, false, "提醒时间已过，请设置未来时间");
        }
        String atText = formatAtTime(atMs);
        toast(ctx, "已设置提醒：" + title + " @ " + atText);
        return new Result("remind", title + " @ " + atText, true,
                "已设置提醒 " + title + "，到点 ChatYUE 会响全屏闹钟 + 发通知（需要通知/自启动权限）");
    }

    /** 解析提醒时间 —— 支持绝对和相对格式 */
    private static long parseRemindTime(String s) {
        if (s == null) return 0;
        s = s.trim();

        // 1) 相对时间：数字 + 单位（中文或英文）
        Pattern rel = Pattern.compile("^\\s*(\\d+)\\s*(分钟|小时|天|分钟后|小时后|天后|分|时|min|minute|minutes|h|hour|hours|d|day|days)\\s*以后?\\s*$",
                Pattern.CASE_INSENSITIVE);
        Matcher rm = rel.matcher(s);
        if (rm.matches()) {
            try {
                int n = Integer.parseInt(rm.group(1));
                String unit = rm.group(2).toLowerCase();
                long now = System.currentTimeMillis();
                if (unit.contains("分") || unit.equals("min") || unit.equals("minute") || unit.equals("minutes")) {
                    return now + n * 60_000L;
                } else if (unit.contains("时") || unit.equals("h") || unit.equals("hour") || unit.equals("hours")) {
                    return now + n * 3_600_000L;
                } else if (unit.contains("天") || unit.equals("d") || unit.equals("day") || unit.equals("days")) {
                    return now + n * 86_400_000L;
                }
            } catch (Exception ignored) {}
        }

        // 2) 绝对时间：复用已有的 parseDateTime
        return parseDateTime(s);
    }

    private static String formatAtTime(long ms) {
        try {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(ms);
            long now = System.currentTimeMillis();
            long diff = ms - now;
            if (diff > 0 && diff < 86_400_000L) {
                return String.format("%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
            }
            SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm");
            return f.format(new Date(ms));
        } catch (Exception e) {
            return "@";
        }
    }

    public static Result openApp(Context ctx, String arg) {
        if (arg == null || arg.length() == 0) return new Result("app", "", false, "参数为空");
        String target = arg.trim();
        // 先当作包名试
        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(target);
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(launch);
            toast(ctx, "已打开 " + target);
            return new Result("app", target, true, "已打开 " + target);
        }
        // 当作应用名搜
        String pkg = findPackageByName(ctx, target);
        if (pkg != null) {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                toast(ctx, "已打开 " + pkg);
                return new Result("app", target + " → " + pkg, true, "已打开 " + pkg);
            }
        }
        // 最后 fallback：弹应用选择器
        try {
            Intent pick = new Intent(Intent.ACTION_MAIN, null);
            pick.addCategory(Intent.CATEGORY_LAUNCHER);
            pick.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(Intent.createChooser(pick, "选择要打开的应用"));
            return new Result("app", target, false, "没找到，已弹应用选择器");
        } catch (Exception e) {
            return new Result("app", target, false, "打不开：" + e.getMessage());
        }
    }

    // ---- 工具函数 ----------------------------------------------------

    private static String findPackageByName(Context ctx, String name) {
        PackageManager pm = ctx.getPackageManager();
        java.util.List<android.content.pm.ApplicationInfo> apps = pm.getInstalledApplications(0);
        for (android.content.pm.ApplicationInfo ai : apps) {
            try {
                CharSequence label = pm.getApplicationLabel(ai);
                if (label != null && label.toString().contains(name)) return ai.packageName;
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static long parseDateTime(String s) {
        SimpleDateFormat[] fmts = new SimpleDateFormat[]{
                new SimpleDateFormat("yyyy-MM-dd HH:mm"),
                new SimpleDateFormat("yyyy-MM-dd HH:mm:ss"),
                new SimpleDateFormat("yyyy/MM/dd HH:mm"),
        };
        for (SimpleDateFormat f : fmts) {
            try {
                Date d = f.parse(s);
                return d.getTime();
            } catch (ParseException ignored) {
            }
        }
        // 兜底：HH:mm → 今天/明天
        try {
            String[] hm = s.split(":");
            int h = Integer.parseInt(hm[0].trim());
            int m = Integer.parseInt(hm[1].trim());
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, h);
            c.set(Calendar.MINUTE, m);
            c.set(Calendar.SECOND, 0);
            if (c.getTimeInMillis() < System.currentTimeMillis())
                c.add(Calendar.DAY_OF_YEAR, 1);
            return c.getTimeInMillis();
        } catch (Exception ignored) {
        }
        return System.currentTimeMillis();
    }

    private static int parseHour(String hm) {
        try {
            return Integer.parseInt(hm.split(":")[0].trim());
        } catch (Exception e) {
            return 8;
        }
    }

    private static int parseMinute(String hm) {
        try {
            String[] p = hm.split(":");
            return p.length > 1 ? Integer.parseInt(p[1].trim()) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static void toast(Context ctx, String msg) {
        try {
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}
