package com.chatyue.app.iot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 设备类型模板库。
 *
 * 每种类型带一套默认 HTTP 动作（拷贝给新设备，之后可改）：
 *   - plug_shelly：Shelly 智能插座原生接口（最常见的刷机/市售插座协议）
 *   - 其他类型：通用 REST 约定（/on /off /xxx?param=value），
 *     ESPHome / HomeAssistant webhook / 自制 ESP8266 固件都能轻松对齐。
 *
 * 动作路径支持 {value} 占位符，执行时替换成 AI 给的参数。
 */
public class DeviceTypes {

    public static class Type {
        public final String key;
        public final String label;
        public final String emoji;
        public final List<SmartDevice.Action> actions = new ArrayList<SmartDevice.Action>();

        Type(String key, String label, String emoji) {
            this.key = key;
            this.label = label;
            this.emoji = emoji;
        }

        Type a(String name, String method, String path) {
            actions.add(new SmartDevice.Action(name, method, path));
            return this;
        }

        Type a(String name, String method, String path, String body) {
            actions.add(new SmartDevice.Action(name, method, path, body));
            return this;
        }
    }

    private static final Map<String, Type> TYPES = new LinkedHashMap<String, Type>();

    static {
        Type t;

        t = new Type("plug_shelly", "Shelly 智能插座", "");
        t.a("打开", "GET", "/relay/0?turn=on");
        t.a("关闭", "GET", "/relay/0?turn=off");
        t.a("状态", "GET", "/status");
        TYPES.put(t.key, t);

        t = new Type("plug", "通用智能插座", "");
        t.a("打开", "GET", "/on");
        t.a("关闭", "GET", "/off");
        t.a("状态", "GET", "/status");
        TYPES.put(t.key, t);

        t = new Type("light", "智能灯", "");
        t.a("打开", "GET", "/light/on");
        t.a("关闭", "GET", "/light/off");
        t.a("亮度", "GET", "/light/brightness?value={value}");
        t.a("色温", "GET", "/light/color?value={value}");
        t.a("状态", "GET", "/status");
        TYPES.put(t.key, t);

        t = new Type("rice_cooker", "智能电饭煲", "");
        t.a("开始煮饭", "GET", "/cook/start");
        t.a("停止", "GET", "/cook/stop");
        t.a("保温", "GET", "/cook/keepwarm");
        t.a("模式", "GET", "/cook/mode?value={value}");
        t.a("预约", "GET", "/cook/timer?value={value}");
        t.a("状态", "GET", "/status");
        TYPES.put(t.key, t);

        t = new Type("fan", "智能风扇", "");
        t.a("打开", "GET", "/fan/on");
        t.a("关闭", "GET", "/fan/off");
        t.a("风速", "GET", "/fan/speed?value={value}");
        t.a("摇头", "GET", "/fan/swing?value={value}");
        t.a("状态", "GET", "/status");
        TYPES.put(t.key, t);

        t = new Type("ac", "智能空调", "");
        t.a("打开", "GET", "/ac/on");
        t.a("关闭", "GET", "/ac/off");
        t.a("温度", "GET", "/ac/temp?value={value}");
        t.a("模式", "GET", "/ac/mode?value={value}");
        t.a("状态", "GET", "/status");
        TYPES.put(t.key, t);

        t = new Type("tv", "智能电视", "");
        t.a("打开", "GET", "/tv/on");
        t.a("关闭", "GET", "/tv/off");
        t.a("频道", "GET", "/tv/channel?value={value}");
        t.a("音量", "GET", "/tv/volume?value={value}");
        t.a("状态", "GET", "/status");
        TYPES.put(t.key, t);

        t = new Type("curtain", "智能窗帘", "");
        t.a("打开", "GET", "/curtain/open");
        t.a("关闭", "GET", "/curtain/close");
        t.a("停止", "GET", "/curtain/stop");
        t.a("位置", "GET", "/curtain/pos?value={value}");
        TYPES.put(t.key, t);

        t = new Type("generic", "自定义设备", "");
        t.a("打开", "GET", "/on");
        t.a("关闭", "GET", "/off");
        TYPES.put(t.key, t);
    }

    public static List<Type> all() {
        return new ArrayList<Type>(TYPES.values());
    }

    public static Type get(String key) {
        Type t = TYPES.get(key);
        return t != null ? t : TYPES.get("generic");
    }

    public static String labelOf(String key) {
        Type t = TYPES.get(key);
        return t == null ? "自定义设备" : t.label;
    }

    /** 给新设备深拷贝一份默认动作。 */
    public static List<SmartDevice.Action> defaultActions(String key) {
        Type t = get(key);
        List<SmartDevice.Action> out = new ArrayList<SmartDevice.Action>();
        for (SmartDevice.Action a : t.actions) {
            out.add(new SmartDevice.Action(a.name, a.method, a.path, a.body));
        }
        return out;
    }
}
