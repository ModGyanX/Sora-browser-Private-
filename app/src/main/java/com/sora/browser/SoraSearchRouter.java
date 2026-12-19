package com.sora.browser;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.*;
import java.util.concurrent.Executors;

/** Sora Search Router — TinyFish -> Exa -> Tavily -> Serper -> DuckDuckGo -> Google fallback.
 *  Engine badge ke saath. Fail provider cooldown me, agla try. Fake result kabhi nahi. */
public class SoraSearchRouter {
    public interface Callback { void onResults(List<SoraSearch.Result> results, String engine, String error); }

    private final Context ctx;
    private final SoraApiVault vault;
    private final Handler main = new Handler(Looper.getMainLooper());

    public SoraSearchRouter(Context c) { ctx = c; vault = new SoraApiVault(c); }

    public void fetch(String query, boolean images, Callback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            String[] chain = {"TINYFISH_API_KEY","EXA_API_KEY","TAVILY_API_KEY","SERPER_API_KEY"};
            String lastErr = null;
            for (String id : chain) {
                if (!vault.isReady(id) || SoraApiVault.inCooldown(id)) continue;
                if (images && !"SERPER_API_KEY".equals(id) && !"TINYFISH_API_KEY".equals(id)) continue;
                try {
                    List<SoraSearch.Result> r = call(id, query, images);
                    if (r == null || r.isEmpty()) throw new Exception("koi result nahi");
                    SoraApiVault.markOk(id);
                    String engine = "Via " + SoraApiVault.byId(id).name.replace(".dev", "");
                    main.post(() -> cb.onResults(r, engine, null));
                    return;
                } catch (SoraHttp.HttpError e) {
                    SoraApiVault.markError(id, e.code);
                    lastErr = SoraApiVault.byId(id).name + ": " + SoraHttp.friendly(e);
                } catch (Exception e) {
                    SoraApiVault.markError(id, 0);
                    lastErr = SoraApiVault.byId(id).name + " fail";
                }
            }
            // Zero-key safety net: DuckDuckGo (purana tested parser) / legacy Brave-CSE
            final String lastErrFinal = lastErr;
            new SoraSearch(ctx).fetchFallback(query, images, (results, error) -> {
                if (error == null && results != null && !results.isEmpty())
                    cb.onResults(results, "Via DuckDuckGo", null);
                else cb.onResults(null, null,
                        (lastErrFinal != null ? lastErrFinal + " • " : "") +
                        (error != null ? error : "Search fail — Open in Google try karo"));
            });
        });
    }

    public void test(String id, SoraAiRouter.TestCallback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            long t0 = System.currentTimeMillis();
            try {
                if (!vault.hasKey(id)) { main.post(() -> cb.onTest("No Key")); return; }
                if (vault.endpoint(id).isEmpty()) { main.post(() -> cb.onTest("Endpoint Needed")); return; }
                SoraApiVault.clearCooldown(id);
                List<SoraSearch.Result> r = call(id, "Sora Browser", false);
                if (r == null || r.isEmpty()) throw new Exception("koi result nahi");
                SoraApiVault.markOk(id);
                main.post(() -> cb.onTest("OK • " + (System.currentTimeMillis() - t0) + "ms"));
            } catch (SoraHttp.HttpError e) {
                SoraApiVault.markError(id, e.code);
                main.post(() -> cb.onTest(e.getMessage()));
            } catch (Exception e) {
                SoraApiVault.markError(id, 0);
                main.post(() -> cb.onTest(SoraHttp.friendly(e)));
            }
        });
    }

    private List<SoraSearch.Result> call(String id, String query, boolean images) throws Exception {
        String key = vault.readKey(id);
        String ep = vault.endpoint(id);
        switch (id) {
            case "EXA_API_KEY": {
                JSONObject body = new JSONObject().put("query", query).put("numResults", 10)
                        .put("type", "auto")
                        .put("contents", new JSONObject().put("highlights", true));
                Map<String,String> h = new HashMap<>(); h.put("x-api-key", key);
                JSONObject res = SoraHttp.postJson(ep, body, h);
                JSONArray arr = res.optJSONArray("results");
                List<SoraSearch.Result> out = new ArrayList<>();
                if (arr != null) for (int i = 0; i < arr.length() && out.size() < 15; i++) {
                    JSONObject o = arr.getJSONObject(i);
                    SoraSearch.Result r = new SoraSearch.Result();
                    r.title = o.optString("title"); r.url = o.optString("url");
                    JSONArray hl = o.optJSONArray("highlights");
                    r.snippet = hl != null && hl.length() > 0 ? hl.optString(0) : o.optString("text");
                    if (r.snippet.length() > 220) r.snippet = r.snippet.substring(0, 220);
                    if (r.url.startsWith("http")) out.add(r);
                }
                return out;
            }
            case "TAVILY_API_KEY": {
                JSONObject body = new JSONObject().put("query", query)
                        .put("search_depth", "basic").put("max_results", 10);
                Map<String,String> h = new HashMap<>(); h.put("Authorization", "Bearer " + key);
                JSONObject res = SoraHttp.postJson(ep, body, h);
                JSONArray arr = res.optJSONArray("results");
                List<SoraSearch.Result> out = new ArrayList<>();
                if (arr != null) for (int i = 0; i < arr.length() && out.size() < 15; i++) {
                    JSONObject o = arr.getJSONObject(i);
                    SoraSearch.Result r = new SoraSearch.Result();
                    r.title = o.optString("title"); r.url = o.optString("url");
                    r.snippet = o.optString("content");
                    if (r.snippet.length() > 220) r.snippet = r.snippet.substring(0, 220);
                    if (r.url.startsWith("http")) out.add(r);
                }
                return out;
            }
            case "SERPER_API_KEY": {
                String url = ep;
                if (images) url = url.replace("/search", "/images");
                JSONObject body = new JSONObject().put("q", query).put("num", 15);
                Map<String,String> h = new HashMap<>(); h.put("X-API-KEY", key);
                JSONObject res = SoraHttp.postJson(url, body, h);
                List<SoraSearch.Result> out = new ArrayList<>();
                if (images) {
                    JSONArray arr = res.optJSONArray("images");
                    if (arr != null) for (int i = 0; i < arr.length() && out.size() < 24; i++) {
                        JSONObject o = arr.getJSONObject(i);
                        SoraSearch.Result r = new SoraSearch.Result();
                        r.title = o.optString("title"); r.url = o.optString("link");
                        r.imageUrl = o.optString("imageUrl", o.optString("thumbnailUrl"));
                        r.snippet = o.optString("source", MainActivity.domainOf(r.url));
                        out.add(r);
                    }
                } else {
                    JSONArray arr = res.optJSONArray("organic");
                    if (arr != null) for (int i = 0; i < arr.length() && out.size() < 15; i++) {
                        JSONObject o = arr.getJSONObject(i);
                        SoraSearch.Result r = new SoraSearch.Result();
                        r.title = o.optString("title"); r.url = o.optString("link");
                        r.snippet = o.optString("snippet");
                        out.add(r);
                    }
                }
                return out;
            }
            case "TINYFISH_API_KEY": {
                // Configurable adapter: endpoint user docs se bharega. POST JSON {query},
                // Bearer auth. Response me results/items array (title/url/snippet) expect.
                JSONObject body = new JSONObject().put("query", query).put("numResults", 10);
                Map<String,String> h = new HashMap<>(); h.put("Authorization", "Bearer " + key);
                JSONObject res = SoraHttp.postJson(ep, body, h);
                JSONArray arr = res.optJSONArray("results");
                if (arr == null) arr = res.optJSONArray("items");
                List<SoraSearch.Result> out = new ArrayList<>();
                if (arr != null) for (int i = 0; i < arr.length() && out.size() < 15; i++) {
                    JSONObject o = arr.getJSONObject(i);
                    SoraSearch.Result r = new SoraSearch.Result();
                    r.title = o.optString("title"); r.url = o.optString("url", o.optString("link"));
                    r.snippet = o.optString("snippet", o.optString("description"));
                    r.imageUrl = o.optString("imageUrl", o.optString("thumbnail"));
                    if (r.url.startsWith("http")) out.add(r);
                }
                return out;
            }
        }
        throw new Exception("unknown search provider");
    }
}
