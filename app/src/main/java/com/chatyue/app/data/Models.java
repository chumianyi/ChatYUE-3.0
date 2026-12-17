package com.chatyue.app.data;

import android.content.Context;

import com.chatyue.app.net.HttpTransport;
import com.chatyue.app.net.RequestQueue;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 模型列表管理：每个 Provider 独立缓存自己的 /models 端点。
 * 内置 Provider 没填的话默认 BUILTIN_BASE；
 * 手动添加的第三方 Provider 直接拉它的 baseUrl + "/models"。
 * 拉不到 /models 时回退：只显示 Provider 默认 model + 手动填的本地模型。
 */
public final class Models {

    private Models() {
    }

    public interface Callback {
        void onResult(ArrayList<String> models, boolean fromNetwork, String error);
    }

    private static String cacheKey(String providerId) {
        return Prefs.KEY_REMOTE_MODELS + ":" + (providerId == null ? Providers.BUILTIN_ID : providerId);
    }

    public static ArrayList<String> cached(Context c, Provider p) {
        if (p == null) p = Providers.current(c);
        ArrayList<String> out = new ArrayList<String>();
        Set<String> seen = new LinkedHashSet<String>();

        // 1) 网络缓存
        String raw = Prefs.getString(c, cacheKey(p.id), "");
        if (raw != null && raw.length() > 0) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String id = arr.optString(i, null);
                    if (id != null && id.length() > 0 && seen.add(id)) out.add(id);
                }
            } catch (Exception ignored) {
            }
        }
        // 2) Provider 自己的默认 model（即使用户没拉到 /models，也能看见自己在 Provider 里填的那个模型）
        if (p.model != null && p.model.length() > 0 && seen.add(p.model)) {
            out.add(0, p.model); // 放最前
        }
        return out;
    }

    public static boolean hasCache(Context c, Provider p) {
        return cached(c, p).size() > 0;
    }

    /** 后台拉指定 Provider 的 /models。 */
    public static void refresh(final Context c, final Provider p, final Callback cb) {
        final Provider provider = p == null ? Providers.current(c) : p;
        RequestQueue.get().submit(new Runnable() {
            public void run() {
                String base = provider.baseUrl;
                if (base == null || base.length() == 0) base = Providers.BUILTIN_BASE;
                // baseUrl 可能已经带 /v1 或不带，统一规范：去尾斜杠 + /models
                while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
                String url = base + "/models";

                // apiKey：Account.sk 优先，再 Provider.apiKey，再 BUILTIN_KEY
                String apiKey = Account.sk(c);
                if (apiKey == null || apiKey.length() == 0) apiKey = provider.apiKey;
                if (apiKey == null || apiKey.length() == 0) apiKey = Providers.BUILTIN_KEY;

                try {
                    String raw = HttpTransport.get(url, apiKey);
                    ArrayList<String> parsed = parse(raw);
                    // 合并 provider 默认 model（它本来就没被 parse 进去）
                    if (provider.model != null && provider.model.length() > 0) {
                        if (!parsed.contains(provider.model)) parsed.add(0, provider.model);
                    }
                    // 去重
                    LinkedHashSet<String> set = new LinkedHashSet<String>(parsed);
                    final ArrayList<String> models = new ArrayList<String>(set);

                    JSONArray arr = new JSONArray();
                    for (int i = 0; i < models.size(); i++) arr.put(models.get(i));
                    Prefs.setString(c, cacheKey(provider.id), arr.toString());

                    final ArrayList<String> copy = new ArrayList<String>(models);
                    RequestQueue.get().postMain(new Runnable() {
                        public void run() {
                            if (cb != null) cb.onResult(copy, true, null);
                        }
                    });
                } catch (final Throwable t) {
                    final ArrayList<String> fallback = cached(c, provider);
                    RequestQueue.get().postMain(new Runnable() {
                        public void run() {
                            if (cb != null) cb.onResult(fallback, false, t.getMessage());
                        }
                    });
                }
            }
        });
    }

    private static ArrayList<String> parse(String raw) throws Exception {
        ArrayList<String> out = new ArrayList<String>();
        if (raw == null || raw.trim().length() == 0) return out;
        JSONObject root = new JSONObject(raw);
        JSONArray data = root.optJSONArray("data");
        if (data == null) {
            try {
                data = new JSONArray(raw);
            } catch (Exception ignored) {
            }
        }
        if (data == null) return out;
        for (int i = 0; i < data.length(); i++) {
            JSONObject o = data.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", null);
            if (id == null || id.length() == 0) id = o.optString("name", null);
            if (id != null && id.length() > 0) out.add(id);
        }
        return out;
    }

    /** 用户选一个模型。 */
    public static void select(Context c, String modelId) {
        Prefs.setString(c, Prefs.KEY_SELECTED_MODEL, modelId);
        Provider p = Providers.current(c);
        p.model = modelId;
        if (!p.isBuiltin()) Providers.saveCustom(c, p);
    }
}
