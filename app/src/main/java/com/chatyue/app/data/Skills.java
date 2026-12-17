package com.chatyue.app.data;

import android.content.Context;

import com.chatyue.app.net.HttpTransport;
import com.chatyue.app.net.RequestQueue;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/**
 * 技能：一组可开关的能力描述，开启后会作为约束片段拼进系统提示词。
 * 5.0 起支持远程技能商店 http://137.175.107.153:24513/skills。
 */
public final class Skills {

    public static final String REMOTE_URL = "http://137.175.107.153:24513/skills";

    public static class Skill {
        public String id;
        public String name;
        public String desc;
        public String prompt;
        public int icon;
        public boolean remote;

        public Skill(String id, String name, String desc, String prompt, int icon) {
            this.id = id;
            this.name = name;
            this.desc = desc;
            this.prompt = prompt;
            this.icon = icon;
            this.remote = false;
        }
    }

    private Skills() {
    }

    public static Skill[] builtin() {
        return new Skill[]{
                new Skill("summarize", "结构化总结", "长文先给结论，再列要点",
                        "当用户要求总结时，先给一句话结论，再给不超过五条要点。", 29),
                new Skill("steps", "步骤化执行", "任何任务都拆成可勾选步骤",
                        "遇到需要动手的任务，输出编号步骤，每步以动词开头。", 33),
                new Skill("code", "代码讲解", "给完整实现再讲关键点",
                        "给代码时先给可直接运行的完整实现，再解释关键设计与边界。", 24),
                new Skill("polish", "中文润色", "去掉翻译腔与冗余",
                        "改写中文时去掉翻译腔、避免「首先其次最后」的模板句式。", 34),
                new Skill("socratic", "反问澄清", "信息不足时先问三个问题",
                        "当需求缺少关键信息时，先提不超过三个澄清问题，再给初步方案。", 27),
                new Skill("brief", "极简回答", "能一句说清就不写两段",
                        "默认用最短篇幅回答；只有用户要求展开时才写长。", 36)
        };
    }

    /** 无参版本：仅返回内置技能。原 AssetsPage / SkillPage 老调用兼容。 */
    public static Skill[] all() {
        return builtin();
    }

    public static ArrayList<Skill> remote(Context c) {
        ArrayList<Skill> out = new ArrayList<Skill>();
        String raw = Prefs.getString(c, Prefs.KEY_REMOTE_SKILLS, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Skill s = new Skill(
                        o.optString("id", "r" + i),
                        o.optString("name", "远程技能"),
                        o.optString("desc", ""),
                        o.optString("prompt", ""),
                        35); // 远程技能用 GLOBE 图标
                s.remote = true;
                out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static ArrayList<Skill> all(Context c) {
        ArrayList<Skill> list = new ArrayList<Skill>();
        Skill[] b = builtin();
        for (int i = 0; i < b.length; i++) list.add(b[i]);
        list.addAll(remote(c));
        return list;
    }

    public static boolean enabled(Context c, String id) {
        String raw = Prefs.getString(c, Prefs.KEY_SKILLS, "");
        if (raw == null || raw.length() == 0) return false;
        String[] parts = raw.split(",");
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].trim().equals(id)) return true;
        }
        return false;
    }

    public static void setEnabled(Context c, String id, boolean on) {
        String raw = Prefs.getString(c, Prefs.KEY_SKILLS, "");
        StringBuilder sb = new StringBuilder();
        if (raw != null) {
            String[] parts = raw.split(",");
            for (int i = 0; i < parts.length; i++) {
                String p = parts[i].trim();
                if (p.length() == 0 || p.equals(id)) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(p);
            }
        }
        if (on) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        Prefs.setString(c, Prefs.KEY_SKILLS, sb.toString());
    }

    /** 拼成一段约束，追加在系统提示词之后。 */
    public static String compose(Context c) {
        ArrayList<Skill> list = all(c);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (enabled(c, list.get(i).id)) {
                if (sb.length() > 0) sb.append('\n');
                sb.append("- ").append(list.get(i).prompt);
            }
        }
        return sb.toString();
    }

    public static int enabledCount(Context c) {
        int n = 0;
        ArrayList<Skill> list = all(c);
        for (int i = 0; i < list.size(); i++) if (enabled(c, list.get(i).id)) n++;
        return n;
    }

    // ------------------------------------------------- 远程拉取

    public interface RemoteCallback {
        void onResult(ArrayList<Skill> skills, boolean fromNetwork, String error);
    }

    public static void fetchRemote(final Context c, final RemoteCallback cb) {
        RequestQueue.get().submit(new Runnable() {
            public void run() {
                try {
                    String raw = HttpTransport.get(REMOTE_URL, null);
                    ArrayList<Skill> skills = new ArrayList<Skill>();
                    JSONArray arr = new JSONArray(raw);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        Skill s = new Skill(
                                o.optString("id", "r" + i),
                                o.optString("name", "远程技能"),
                                o.optString("desc", ""),
                                o.optString("prompt", ""),
                                35);
                        s.remote = true;
                        skills.add(s);
                    }
                    JSONArray store = new JSONArray();
                    for (int i = 0; i < skills.size(); i++) {
                        Skill sk = skills.get(i);
                        JSONObject j = new JSONObject();
                        j.put("id", sk.id);
                        j.put("name", sk.name);
                        j.put("desc", sk.desc);
                        j.put("prompt", sk.prompt);
                        store.put(j);
                    }
                    Prefs.setString(c, Prefs.KEY_REMOTE_SKILLS, store.toString());
                    final ArrayList<Skill> copy = skills;
                    RequestQueue.get().postMain(new Runnable() {
                        public void run() {
                            if (cb != null) cb.onResult(copy, true, null);
                        }
                    });
                } catch (final Throwable t) {
                    RequestQueue.get().postMain(new Runnable() {
                        public void run() {
                            if (cb != null) cb.onResult(remote(c), false, t.getMessage());
                        }
                    });
                }
            }
        });
    }
}
