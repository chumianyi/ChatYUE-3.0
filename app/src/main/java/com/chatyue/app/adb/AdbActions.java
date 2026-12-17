package com.chatyue.app.adb;

import android.content.Context;

/**
 * AI 高层控制动作 → ADB shell 命令映射。
 *
 * 覆盖日常遥控所需：点击、滑动、输入、按键、启动应用、原始 shell。
 * 所有命令以 shell(uid=2000) 身份执行，和电脑端 adb shell 等价。
 */
public class AdbActions {

    public static class Outcome {
        public final boolean ok;
        public final String message;

        Outcome(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    /**
     * 分发一个动作。
     * action 例如：tap / swipe / text / key / launch / shell
     * args 为动作参数，多个用 | 分隔。
     */
    public static Outcome dispatch(Context ctx, AdbDevice d, String action, String args) {
        if (d == null) return new Outcome(false, "设备不存在，请先在「无线调试」里添加");
        String cmd;
        try {
            cmd = buildCommand(action, args);
        } catch (IllegalArgumentException e) {
            return new Outcome(false, e.getMessage());
        }
        try {
            String raw = AdbClient.exec(ctx, d, cmd);
            String trimmed = raw == null ? "" : raw.trim();
            return new Outcome(true,
                    "已在「" + d.alias + "」执行 " + action + "（" + cmd + "）"
                            + (trimmed.length() > 0 ? "，回显：" + clip(trimmed, 100) : ""));
        } catch (Throwable t) {
            return new Outcome(false,
                    "控制「" + d.alias + "」失败：" + t.getMessage()
                            + "。请确认设备与本机同 WiFi、无线调试已开启且已配对。");
        }
    }

    public static String buildCommand(String action, String args) {
        if (action == null) throw new IllegalArgumentException("动作为空");
        String a = action.trim().toLowerCase();
        String[] p = args == null ? new String[0] : args.split("\\|");

        if (a.equals("tap") || a.equals("点击") || a.equals("点按")) {
            if (p.length < 2) throw new IllegalArgumentException("tap 需要 x|y 两个参数");
            return "input tap " + num(p[0]) + " " + num(p[1]);
        }
        if (a.equals("swipe") || a.equals("滑动")) {
            if (p.length < 4)
                throw new IllegalArgumentException("swipe 需要 x1|y1|x2|y2[|时长ms]");
            String dur = p.length >= 5 && p[4].trim().length() > 0 ? num(p[4]) : "300";
            return "input swipe " + num(p[0]) + " " + num(p[1]) + " "
                    + num(p[2]) + " " + num(p[3]) + " " + dur;
        }
        if (a.equals("text") || a.equals("输入")) {
            if (p.length < 1 || p[0].trim().length() == 0)
                throw new IllegalArgumentException("text 需要待输入文字");
            return "input text " + encodeText(p[0].trim());
        }
        if (a.equals("key") || a.equals("按键")) {
            if (p.length < 1) throw new IllegalArgumentException("key 需要按键名");
            return "input keyevent " + keyEvent(p[0].trim());
        }
        if (a.equals("launch") || a.equals("启动")) {
            if (p.length < 1) throw new IllegalArgumentException("launch 需要包名");
            return "monkey -p " + p[0].trim() + " -c android.intent.category.LAUNCHER 1";
        }
        if (a.equals("shell") || a.equals("命令")) {
            if (p.length < 1 || p[0].trim().length() == 0)
                throw new IllegalArgumentException("shell 需要原始命令");
            return args.trim();
        }
        if (a.equals("screenshot") || a.equals("截图")) {
            return "screencap -p /sdcard/chatyue_shot.png";
        }
        throw new IllegalArgumentException("不支持的动作：" + action
                + "（可用 tap/swipe/text/key/launch/shell）");
    }

    private static String keyEvent(String name) {
        String n = name.toLowerCase();
        if (n.equals("home") || n.equals("主页") || n.equals("桌面")) return "KEYCODE_HOME";
        if (n.equals("back") || n.equals("返回")) return "KEYCODE_BACK";
        if (n.equals("recents") || n.equals("最近任务") || n.equals("多任务"))
            return "KEYCODE_APP_SWITCH";
        if (n.equals("power") || n.equals("电源")) return "KEYCODE_POWER";
        if (n.equals("volume_up") || n.equals("音量加") || n.equals("音量+"))
            return "KEYCODE_VOLUME_UP";
        if (n.equals("volume_down") || n.equals("音量减") || n.equals("音量-"))
            return "KEYCODE_VOLUME_DOWN";
        if (n.equals("enter") || n.equals("回车") || n.equals("确定")) return "KEYCODE_ENTER";
        if (n.equals("menu") || n.equals("菜单")) return "KEYCODE_MENU";
        if (n.equals("delete") || n.equals("删除") || n.equals("退格")) return "KEYCODE_DEL";
        // 允许直接传 KEYCODE_XXX
        if (n.startsWith("keycode_")) return n.toUpperCase();
        throw new IllegalArgumentException("未知按键：" + name);
    }

    /** input text 编码：空格→%s，去掉 shell 危险字符。 */
    private static String encodeText(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ') sb.append("%s");
            else if (c == '"' || c == '\'' || c == ';' || c == '&' || c == '|' || c == '<'
                    || c == '>' || c == '`' || c == '$' || c == '\\') {
                // 跳过危险字符，避免破坏 shell 行
                continue;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String num(String s) {
        s = s.trim();
        if (!s.matches("-?\\d+")) throw new IllegalArgumentException("参数应为整数：" + s);
        return s;
    }

    private static String clip(String s, int max) {
        s = s.replace('\n', ' ').replace('\r', ' ');
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
