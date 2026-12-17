package com.chatyue.app.core;

/**
 * 128 套主题（含经典 Material 3）。
 *
 * 前 13 套保持 3.0 时代的硬编码配色不变；后 115 套用 HSL 色相均匀分布在 0°-360° 自动生成，
 * 保证同一主题下 accent / bg / 派生色（PINK_SOFT / 气泡 / 描边等）仍然协调。
 * 5.1 起后 115 套全部使用按色相环排序的正式色彩名（见 {@link #EXTRA_NAMES}），不再用占位名。
 *
 * 另外 Theme.CUSTOM 代表用户手动输入的自定义 accent 颜色，由 {@link Palette#apply(int)} 读取
 * {@link com.chatyue.app.data.Prefs#KEY_THEME_CUSTOM_ACCENT} 后继续走同样的派生逻辑。
 */
public final class Theme {

    /** 3.0 时代原始的 13 套主题名 —— 前 13 套保留原样。 */
    private static final String[] INITIAL_NAMES = {
            "樱花", "黑白", "暖纸", "海洋", "春", "秋",
            "墨", "和纸", "蓝染", "暮紫韵", "琥珀金", "暮玫瑰", "经典"
    };

    /**
     * 后 115 套主题的正式名字，按色相环 0°→360° 顺序排列（红 → 橙 → 黄 → 绿 → 青 →
     * 蓝 → 紫 → 品红 → 玫红），与 static 块里 HSL 生成顺序一一对应，共 115 个、无重名。
     */
    private static final String[] EXTRA_NAMES = {
            // 红（h 0°-15°，5 个）
            "绯红", "朱砂", "胭脂", "大红", "猩红",
            // 橙（15°-40°，8 个）
            "榴红", "橘红", "朱橙", "蜜橙", "柿橙", "杏橙", "落日", "橙霞",
            // 黄（40°-70°，10 个）
            "鹅黄", "缃黄", "明黄", "杏黄", "姜黄", "栀黄", "麦黄", "藤黄", "秋香", "金樱",
            // 黄绿（70°-95°，8 个）
            "嫩绿", "柳芽", "草绿", "黄绿", "青柠", "豆绿", "秋葵", "麦苗",
            // 绿（95°-160°，21 个）
            "竹青", "松绿", "青翠", "翡翠", "苔绿", "柏绿", "碧绿", "葱绿", "青绿", "莲绿",
            "荷绿", "薄荷", "抹茶", "苔原", "翠羽", "松荫", "碧潭", "青嶂", "绿萝", "绿荫",
            "翠涛",
            // 青（160°-195°，11 个）
            "湖青", "天青", "粉青", "龙泉", "影青", "豆青", "青瓷", "碧青", "沧青", "翠青",
            "青碧",
            // 蓝（195°-250°，18 个）
            "湖蓝", "天蓝", "霁蓝", "靛蓝", "宝蓝", "黛蓝", "碧蓝", "海蓝", "星蓝", "穹蓝",
            "青花", "蓝翡", "晴蓝", "深空", "蓝珀", "幽蓝", "寒蓝", "暮蓝",
            // 紫（250°-285°，11 个）
            "堇紫", "紫藤", "青莲", "雪青", "黛紫", "紫菀", "紫檀", "紫霜", "绀紫", "紫晶",
            "暮紫",
            // 品红 / 紫红（285°-330°，14 个）
            "品红", "洋红", "紫红", "绛紫", "绯紫", "丁香", "藕荷", "槿紫", "胭紫", "木槿",
            "紫薇", "紫霞", "绯樱", "鸢紫",
            // 玫红 / 茜色（330°-360°，9 个）
            "玫红", "桃红", "海棠", "蔷薇", "绯桃", "榴花", "酡红", "檀唇", "茜红"
    };

    /** 前 13 套原始 accent。 */
    private static final int[] INITIAL_ACCENT = {
            0xFFEF7FA8, // 樱花
            0xFF2B2A2D, // 黑白
            0xFF6E8B74, // 暖纸
            0xFF3E7BD6, // 海洋
            0xFF56AE62, // 春
            0xFFE1834A, // 秋
            0xFF4A4A4E, // 墨
            0xFFA98A5B, // 和纸
            0xFF33557F, // 蓝染
            0xFF7B6BC4, // 暮紫韵
            0xFFC79A2E, // 琥珀金
            0xFFC4707F, // 暮玫瑰
            0xFFB3261E  // 经典（Material 3 红）
    };

    /** 前 13 套原始底色。 */
    private static final int[] INITIAL_BG = {
            0xFFF6F3F5,
            0xFFF4F4F5,
            0xFFF7F3EA,
            0xFFF3F6FB,
            0xFFF3F8F3,
            0xFFFAF4EF,
            0xFFF4F3F5,
            0xFFF8F4EC,
            0xFFF2F5F9,
            0xFFF5F3FA,
            0xFFFAF6EA,
            0xFFF9F2F3,
            0xFFFDF7F8  // 经典（M3 粉白表面）
    };

    /** 经典主题在全量数组里的下标（前 13 套中最后一套，保持不变）。 */
    public static final int CLASSIC = 12;

    /** 预设主题总数（不含自定义）。 */
    public static final int COUNT = 128;

    /** 自定义主题的 index：Prefs.KEY_THEME 取此值时 Palette.apply 读 Prefs.KEY_THEME_CUSTOM_ACCENT。 */
    public static final int CUSTOM = 128;

    /** 主题名数组（运行时生成）。 */
    private static final String[] NAMES = new String[COUNT];
    /** 主题主色数组（运行时生成）。 */
    private static final int[] ACCENT = new int[COUNT];
    /** 主题底色数组（运行时生成）。 */
    private static final int[] BG = new int[COUNT];

    static {
        // 拷贝前 13 套原始值
        for (int i = 0; i < 13; i++) {
            NAMES[i] = INITIAL_NAMES[i];
            ACCENT[i] = INITIAL_ACCENT[i];
            BG[i] = INITIAL_BG[i];
        }
        // 后 115 套用 HSL 色相均匀分布生成
        for (int i = 13; i < COUNT; i++) {
            float h = (i - 13) * 360f / (COUNT - 13);
            float s = 0.62f; // 中等偏高饱和
            float l = 0.52f; // 中等亮度，太暗的色在浅底色上会糊
            int accent = hslToRgb(h, s, l);
            int bg = mixWhite(accent, 0.055f);
            ACCENT[i] = accent;
            BG[i] = bg;
            NAMES[i] = EXTRA_NAMES[i - 13];
        }
    }

    private Theme() {
    }

    /** 把 index 约束在 [0, COUNT)。传入 CUSTOM 时由 Palette.apply 另行处理。 */
    public static int clamp(int index) {
        if (index < 0) return 0;
        if (index >= COUNT) return 0;
        return index;
    }

    public static String name(int index) {
        if (index == CUSTOM) return "自定义";
        return NAMES[clamp(index)];
    }

    public static int accent(int index) {
        return ACCENT[clamp(index)];
    }

    public static int bg(int index) {
        return BG[clamp(index)];
    }

    /** 主题色块预览用：与白色混合 78%，得到浅一档的展示色。 */
    public static int preview(int index) {
        return Palette.mix(ACCENT[clamp(index)], 0xFFFFFFFF, 0.78f);
    }

    // -------------------------------------------------------------- HSL 工具

    /** HSL(0-360, 0-1, 0-1) → AARRGGBB。 */
    public static int hslToRgb(float h, float s, float l) {
        if (h < 0f) h += 360f;
        h = ((h % 360f) + 360f) % 360f;
        if (s < 0f) s = 0f;
        if (s > 1f) s = 1f;
        if (l < 0f) l = 0f;
        if (l > 1f) l = 1f;
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float hh = h / 60f;
        float x = c * (1f - Math.abs(hh % 2f - 1f));
        float r1 = 0f, g1 = 0f, b1 = 0f;
        if (hh >= 0f && hh < 1f)      { r1 = c; g1 = x; b1 = 0f; }
        else if (hh < 2f)            { r1 = x; g1 = c; b1 = 0f; }
        else if (hh < 3f)            { r1 = 0f; g1 = c; b1 = x; }
        else if (hh < 4f)            { r1 = 0f; g1 = x; b1 = c; }
        else if (hh < 5f)            { r1 = x; g1 = 0f; b1 = c; }
        else                          { r1 = c; g1 = 0f; b1 = x; }
        float m = l - c / 2f;
        int r = (int) ((r1 + m) * 255f + 0.5f);
        int g = (int) ((g1 + m) * 255f + 0.5f);
        int b = (int) ((b1 + m) * 255f + 0.5f);
        if (r < 0) r = 0; if (r > 255) r = 255;
        if (g < 0) g = 0; if (g > 255) g = 255;
        if (b < 0) b = 0; if (b > 255) b = 255;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** 与白色按 weight 混合。 */
    private static int mixWhite(int color, float weight) {
        return Palette.mix(color, 0xFFFFFFFF, weight);
    }
}
