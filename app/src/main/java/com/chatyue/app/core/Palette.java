package com.chatyue.app.core;

/**
 * 全套配色。主题切换时 {@link #apply(int)} 直接改静态字段，
 * 所有自绘控件下一次 onDraw 就会用上新颜色（字段刻意不加 final，
 * 因为 final 会在编译期被内联，改不动）。
 */
public final class Palette {

    public static int BG = 0xFFF6F3F5;
    public static int BG_DEEP = 0xFFF0ECEF;
    public static int CARD = 0xFFFFFFFF;
    public static int CARD_SOFT = 0xFFFBFAFB;

    public static int INK = 0xFF1C1B1D;
    public static int INK_2 = 0xFF6E6B72;
    public static int INK_3 = 0xFF9B979F;
    public static int INK_4 = 0xFFBFBAC2;

    public static int PINK = 0xFFEF7FA8;
    public static int PINK_DEEP = 0xFFE2658F;
    public static int PINK_SOFT = 0xFFFBE3EB;
    public static int PINK_TINT = 0xFFFDF2F6;
    public static int PINK_LINE = 0xFFF6D9E4;

    public static int USER_BUBBLE = 0xFFFBDEE8;
    public static int BOT_BUBBLE = 0xFFFFFFFF;

    public static int LINE = 0xFFEDE8EC;
    public static int LINE_2 = 0xFFF3EFF2;

    public static int DARK = 0xFF1F1E21;
    public static int CODE_BG = 0xFFF5F2F5;
    public static int CODE_HEAD = 0xFFEFEBEF;

    public static int GREEN = 0xFF38A169;
    public static int RED = 0xFFE05252;
    public static int BLUE = 0xFF4A7BD8;
    public static int AMBER = 0xFFD99B2B;

    public static int SHADOW = 0x1A2A1B22;
    public static int SCRIM = 0x660F0A0D;

    /** 自定义主题的主色；用户通过输入框覆盖后由 AppearancePage 写入。 */
    public static int CUSTOM_ACCENT = PINK;

    private Palette() {
    }

    /** 按主题索引重算派生色。 */
    public static void apply(int themeIndex) {
        if (themeIndex == Theme.CLASSIC) {
            // 经典主题是 Material 3 的粉白表面 + 红主色，派生色保持低饱和，
            // 保证旧控件（Toast、Markdown、默认页）也不会突然变成高饱和粉。
            BG = 0xFFFDF7F8;
            BG_DEEP = 0xFFF5E9EB;
            CARD = 0xFFFFFFFF;
            CARD_SOFT = 0xFFFCF4F5;
            INK = 0xFF211A1B;
            INK_2 = 0xFF5B4042;
            INK_3 = 0xFF8C7072;
            INK_4 = 0xFFBFA5A7;
            PINK = 0xFFB3261E;
            PINK_DEEP = 0xFF8C1D18;
            PINK_SOFT = 0xFFF9D8DA;
            PINK_TINT = 0xFFFDEDEE;
            PINK_LINE = 0xFFEECACD;
            USER_BUBBLE = 0xFFF9D8DA;
            BOT_BUBBLE = 0xFFFFFFFF;
            LINE = 0xFFE8D5D7;
            LINE_2 = 0xFFF1E3E5;
            DARK = 0xFF2B2223;
            CODE_BG = 0xFFF8EFF0;
            CODE_HEAD = 0xFFF2E4E6;
            SHADOW = 0x142A1B22;
            SCRIM = 0x66150D0F;
            return;
        }

        int a;
        if (themeIndex == Theme.CUSTOM) {
            a = CUSTOM_ACCENT;
        } else {
            a = Theme.accent(themeIndex);
        }
        PINK = a;
        PINK_DEEP = mix(a, 0xFF000000, 0.86f);
        PINK_SOFT = mix(a, 0xFFFFFFFF, 0.15f);
        PINK_TINT = mix(a, 0xFFFFFFFF, 0.07f);
        PINK_LINE = mix(a, 0xFFFFFFFF, 0.32f);
        USER_BUBBLE = mix(a, 0xFFFFFFFF, 0.20f);

        if (themeIndex == Theme.CUSTOM) {
            // 自定义主题用 accent 混一点白色做底色
            BG = mix(a, 0xFFFFFFFF, 0.055f);
        } else {
            BG = Theme.bg(themeIndex);
        }
        BG_DEEP = mix(BG, 0xFF000000, 0.965f);
        LINE = mix(a, 0xFFFFFFFF, 0.12f);
        LINE_2 = mix(a, 0xFFFFFFFF, 0.07f);
        CODE_BG = mix(BG, 0xFF000000, 0.975f);
        CODE_HEAD = mix(BG, 0xFF000000, 0.945f);
    }

    /**
     * 线性混合：weight 为 colorA 的占比。
     * 用整数运算算通道，避免引入 ColorUtils（support 库，禁止）。
     */
    public static int mix(int colorA, int colorB, float weight) {
        if (weight < 0f) weight = 0f;
        if (weight > 1f) weight = 1f;
        int a = (colorA >>> 24) & 0xff;
        int ar = (colorA >> 16) & 0xff;
        int ag = (colorA >> 8) & 0xff;
        int ab = colorA & 0xff;
        int br = (colorB >> 16) & 0xff;
        int bg = (colorB >> 8) & 0xff;
        int bb = colorB & 0xff;
        int r = (int) (ar * weight + br * (1f - weight) + 0.5f);
        int g = (int) (ag * weight + bg * (1f - weight) + 0.5f);
        int b = (int) (ab * weight + bb * (1f - weight) + 0.5f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    // ---------------------------------------------------------- 颜色解析

    /**
     * 把用户输入的颜色字符串解析成 AARRGGBB。支持的格式：
     *   #RRGGBB / #AARRGGBB / #RGB / #ARGB
     *   0xRRGGBB / 0xAARRGGBB
     *   rgb(r,g,b) / rgb(r g b) / rgba(r,g,b,a)
     *   hsl(h,s%,l%) / hsv(h,s%,v%)
     *   用逗号或空格分隔的三个数字（r,g,b）
     *   常见颜色名：red / blue / green / white / black / ...
     *
     * 解析失败返回 fallback。
     */
    public static int parseColor(String input, int fallback) {
        if (input == null) return fallback;
        String s = input.trim();
        if (s.length() == 0) return fallback;

        // ---- 常见颜色名 ----
        int named = namedColor(s);
        if (named != -1) return named;

        // ---- #hex ----
        if (s.startsWith("#")) {
            return parseHex(s.substring(1), fallback);
        }

        // ---- 0xhex ----
        if (s.startsWith("0x") || s.startsWith("0X")) {
            return parseHex(s.substring(2), fallback);
        }

        // ---- rgb(...) / rgba(...) ----
        String low = s.toLowerCase();
        if (low.startsWith("rgb")) {
            int p = s.indexOf('(');
            int q = s.indexOf(')');
            if (p >= 0 && q > p) {
                int[] v = splitNumbers(s.substring(p + 1, q));
                if (v.length >= 3) {
                    int r = clampByte(v[0]), g = clampByte(v[1]), b = clampByte(v[2]);
                    int a = v.length >= 4 ? clampByte((int) (v[3] * 2.55f)) : 0xFF;
                    return (a << 24) | (r << 16) | (g << 8) | b;
                }
            }
        }

        // ---- hsl(...) / hsv(...) ----
        if (low.startsWith("hsl") || low.startsWith("hsv")) {
            int p = s.indexOf('(');
            int q = s.indexOf(')');
            if (p >= 0 && q > p) {
                String body = s.substring(p + 1, q).replace("%", "").trim();
                int[] v = splitNumbers(body);
                if (v.length >= 3) {
                    float h = v[0] % 360;
                    float s2 = v[1] / 100f;
                    float lOrV = v[2] / 100f;
                    if (low.startsWith("hsl")) {
                        return Theme.hslToRgb(h, s2, lOrV);
                    } else {
                        return hsvToRgb(h, s2, lOrV);
                    }
                }
            }
        }

        // ---- 三个数字 r,g,b ----
        if (s.indexOf(',') >= 0 || (s.indexOf(' ') >= 0 && countSpaces(s) == 2)) {
            int[] v = splitNumbers(s);
            if (v.length >= 3) {
                int r = clampByte(v[0]), g = clampByte(v[1]), b = clampByte(v[2]);
                return 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }

        // ---- 尝试纯 hex 字符串 ----
        if (s.matches("[0-9a-fA-F]+")) {
            return parseHex(s, fallback);
        }

        return fallback;
    }

    private static int parseHex(String hex, int fallback) {
        if (hex == null) return fallback;
        hex = hex.trim();
        int len = hex.length();
        try {
            if (len == 3) {
                int r = Integer.parseInt(hex.charAt(0) + "" + hex.charAt(0), 16);
                int g = Integer.parseInt(hex.charAt(1) + "" + hex.charAt(1), 16);
                int b = Integer.parseInt(hex.charAt(2) + "" + hex.charAt(2), 16);
                return 0xFF000000 | (r << 16) | (g << 8) | b;
            }
            if (len == 4) {
                int a = Integer.parseInt(hex.charAt(0) + "" + hex.charAt(0), 16);
                int r = Integer.parseInt(hex.charAt(1) + "" + hex.charAt(1), 16);
                int g = Integer.parseInt(hex.charAt(2) + "" + hex.charAt(2), 16);
                int b = Integer.parseInt(hex.charAt(3) + "" + hex.charAt(3), 16);
                return (a << 24) | (r << 16) | (g << 8) | b;
            }
            if (len == 6) {
                return 0xFF000000 | Integer.parseInt(hex, 16);
            }
            if (len == 8) {
                long v = Long.parseLong(hex, 16);
                return (int) (v & 0xFFFFFFFFL);
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private static int[] splitNumbers(String s) {
        java.util.ArrayList<Integer> out = new java.util.ArrayList<Integer>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isDigit(c) || c == '.') {
                cur.append(c);
            } else {
                if (cur.length() > 0) {
                    try { out.add((int) (Float.parseFloat(cur.toString()) + 0.5f)); } catch (Exception ignored) {}
                    cur.setLength(0);
                }
            }
        }
        if (cur.length() > 0) {
            try { out.add((int) (Float.parseFloat(cur.toString()) + 0.5f)); } catch (Exception ignored) {}
        }
        int[] arr = new int[out.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
        return arr;
    }

    private static int countSpaces(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == ' ') n++;
        return n;
    }

    private static int clampByte(int v) {
        if (v < 0) return 0;
        if (v > 255) return 255;
        return v;
    }

    private static int namedColor(String s) {
        if (s.equalsIgnoreCase("red"))     return 0xFFFF0000;
        if (s.equalsIgnoreCase("green"))   return 0xFF00FF00;
        if (s.equalsIgnoreCase("blue"))    return 0xFF0000FF;
        if (s.equalsIgnoreCase("white"))   return 0xFFFFFFFF;
        if (s.equalsIgnoreCase("black"))   return 0xFF000000;
        if (s.equalsIgnoreCase("yellow"))  return 0xFFFFFF00;
        if (s.equalsIgnoreCase("cyan"))    return 0xFF00FFFF;
        if (s.equalsIgnoreCase("magenta")) return 0xFFFF00FF;
        if (s.equalsIgnoreCase("gray") || s.equalsIgnoreCase("grey")) return 0xFF808080;
        if (s.equalsIgnoreCase("orange"))  return 0xFFFFA500;
        if (s.equalsIgnoreCase("pink"))    return 0xFFFFC0CB;
        if (s.equalsIgnoreCase("purple"))  return 0xFF800080;
        if (s.equalsIgnoreCase("brown"))   return 0xFFA52A2A;
        if (s.equalsIgnoreCase("lime"))    return 0xFF00FF00;
        if (s.equalsIgnoreCase("navy"))   return 0xFF000080;
        if (s.equalsIgnoreCase("teal"))    return 0xFF008080;
        return -1;
    }

    /** HSV → AARRGGBB（HSV 的实现：HSL 已在 Theme 里提供）。 */
    private static int hsvToRgb(float h, float s, float v) {
        float c = v * s;
        float hh = (h % 360f) / 60f;
        float x = c * (1f - Math.abs(hh % 2f - 1f));
        float r1 = 0f, g1 = 0f, b1 = 0f;
        if (hh >= 0f && hh < 1f)      { r1 = c; g1 = x; }
        else if (hh < 2f)            { r1 = x; g1 = c; }
        else if (hh < 3f)            { g1 = c; b1 = x; }
        else if (hh < 4f)            { g1 = x; b1 = c; }
        else if (hh < 5f)            { r1 = x; b1 = c; }
        else                          { r1 = c; b1 = x; }
        float m = v - c;
        int r = (int) ((r1 + m) * 255f + 0.5f);
        int g = (int) ((g1 + m) * 255f + 0.5f);
        int b = (int) ((b1 + m) * 255f + 0.5f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
