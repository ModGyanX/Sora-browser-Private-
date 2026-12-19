package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Sora Search Engine backend: real web results.
 *  Configurable Search API key (Serper / Brave / Google CSE) from Settings;
 *  bina key ke DuckDuckGo HTML fallback. Koi fake result nahi — fail ho to
 *  saaf error, "Open in Google" fallback UI me hamesha hai. */
public class SoraSearch {
    public static class Result {
        public String title = "", url = "", snippet = "", imageUrl = "";
    }
    public interface Callback { void onResults(List<Result> results, String error); }

    private final SharedPreferences prefs;
    private final SoraAi ai;
    private final Handler main = new Handler(Looper.getMainLooper());

    public SoraSearch(Context c) {
        prefs = c.getSharedPreferences("sora", Context.MODE_PRIVATE);
        ai = new SoraAi(c);
    }

    public String provider() { return prefs.getString("search_provider", "ddg"); }
    public boolean hasSearchKey() { return ai.hasSearchKey(); }

    /** Zero-key fallback: legacy Brave/CSE key ho to wo, warna DuckDuckGo. */
    public void fetchFallback(String query, boolean images, Callback cb) { fetch(query, images, cb); }

    /** images=true -> image results (jahan provider support kare). */
    public void fetch(String query, boolean images, Callback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                List<Result> r;
                String key = ai.readSearchKey();
                String prov = provider();
                if (false) r = serper(query, key, images); // Serper ab SoraSearchRouter me hai
                else if (key != null && !key.isEmpty() && "brave".equals(prov)) r = brave(query, key, images);
                else if (key != null && !key.isEmpty() && prov.startsWith("cse")) r = cse(query, key, prov, images);
                else r = images ? ddgImages(query) : ddgHtml(query);
                if (r.isEmpty()) throw new Exception("Koi result nahi mila — Open in Google try karo");
                main.post(() -> cb.onResults(r, null));
            } catch (Exception e) {
                String m = e.getMessage() != null ? e.getMessage() : "Search fail ho gaya";
                main.post(() -> cb.onResults(null, m));
            }
        });
    }

    // ---------- DuckDuckGo HTML fallback (no key) ----------
    private List<Result> ddgHtml(String query) throws Exception {
        String html = get("https://html.duckduckgo.com/html/?q=" + enc(query), null);
        List<Result> out = new ArrayList<>();
        Pattern aPat = Pattern.compile(
                "<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
        Pattern sPat = Pattern.compile(
                "<a[^>]*class=\"result__snippet\"[^>]*>(.*?)</a>", Pattern.DOTALL);
        Matcher am = aPat.matcher(html);
        Matcher sm = sPat.matcher(html);
        List<String> snippets = new ArrayList<>();
        while (sm.find()) snippets.add(cleanHtml(sm.group(1)));
        int i = 0;
        while (am.find() && out.size() < 15) {
            Result r = new Result();
            r.url = unwrapDdg(am.group(1));
            r.title = cleanHtml(am.group(2));
            r.snippet = i < snippets.size() ? snippets.get(i) : "";
            i++;
            if (!r.url.startsWith("http") || r.title.isEmpty()) continue;
            out.add(r);
        }
        if (out.isEmpty()) throw new Exception("DuckDuckGo se results parse nahi hue (site badal sakti hai) — Open in Google try karo");
        return out;
    }

    private String unwrapDdg(String href) {
        try {
            String h = href.replace("&amp;", "&");
            if (h.startsWith("//")) h = "https:" + h;
            Uri u = Uri.parse(h);
            String uddg = u.getQueryParameter("uddg");
            return uddg != null ? uddg : h;
        } catch (Exception e) { return href; }
    }

    private List<Result> ddgImages(String query) throws Exception {
        // DDG image JSON ko vqd token chahiye jo search page me milta hai.
        String page = get("https://duckduckgo.com/?q=" + enc(query) + "&iax=images&ia=images", null);
        Matcher m = Pattern.compile("vqd=['\"]([\\d-]+)['\"]").matcher(page);
        if (!m.find()) throw new Exception("Images abhi load nahi hue — Web tab ya Open in Google try karo");
        String json = get("https://duckduckgo.com/i.js?l=us-en&o=json&q=" + enc(query)
                + "&vqd=" + m.group(1) + "&f=,,,&p=1", null);
        JSONArray arr = new JSONObject(json).optJSONArray("results");
        List<Result> out = new ArrayList<>();
        if (arr != null) for (int i = 0; i < arr.length() && out.size() < 24; i++) {
            JSONObject o = arr.getJSONObject(i);
            Result r = new Result();
            r.title = o.optString("title");
            r.url = o.optString("url");
            r.imageUrl = o.optString("thumbnail", o.optString("image"));
            r.snippet = MainActivity.domainOf(r.url);
            if (r.imageUrl.startsWith("http")) out.add(r);
        }
        if (out.isEmpty()) throw new Exception("Images nahi mili — Web tab try karo");
        return out;
    }

    // ---------- Serper ----------
    private List<Result> serper(String query, String key, boolean images) throws Exception {
        JSONObject body = new JSONObject().put("q", query).put("num", 15);
        JSONObject res = post("https://google.serper.dev/" + (images ? "images" : "search"),
                body, "X-API-KEY", key);
        List<Result> out = new ArrayList<>();
        if (images) {
            JSONArray arr = res.optJSONArray("images");
            if (arr != null) for (int i = 0; i < arr.length() && out.size() < 24; i++) {
                JSONObject o = arr.getJSONObject(i);
                Result r = new Result();
                r.title = o.optString("title"); r.url = o.optString("link");
                r.imageUrl = o.optString("imageUrl", o.optString("thumbnailUrl"));
                r.snippet = o.optString("source", MainActivity.domainOf(r.url));
                out.add(r);
            }
        } else {
            JSONArray arr = res.optJSONArray("organic");
            if (arr != null) for (int i = 0; i < arr.length() && out.size() < 15; i++) {
                JSONObject o = arr.getJSONObject(i);
                Result r = new Result();
                r.title = o.optString("title"); r.url = o.optString("link");
                r.snippet = o.optString("snippet");
                out.add(r);
            }
        }
        return out;
    }

    // ---------- Brave ----------
    private List<Result> brave(String query, String key, boolean images) throws Exception {
        String url = "https://api.search.brave.com/res/v1/" + (images ? "images" : "web")
                + "/search?q=" + enc(query) + "&count=15";
        JSONObject res = new JSONObject(get(url, new String[]{"X-Subscription-Token", key, "Accept", "application/json"}));
        List<Result> out = new ArrayList<>();
        if (images) {
            JSONArray arr = res.optJSONArray("results");
            if (arr != null) for (int i = 0; i < arr.length() && out.size() < 24; i++) {
                JSONObject o = arr.getJSONObject(i);
                Result r = new Result();
                r.title = o.optString("title"); r.url = o.optString("url");
                JSONObject th = o.optJSONObject("thumbnail");
                r.imageUrl = th != null ? th.optString("src") : "";
                r.snippet = MainActivity.domainOf(r.url);
                out.add(r);
            }
        } else {
            JSONObject web = res.optJSONObject("web");
            JSONArray arr = web != null ? web.optJSONArray("results") : null;
            if (arr != null) for (int i = 0; i < arr.length() && out.size() < 15; i++) {
                JSONObject o = arr.getJSONObject(i);
                Result r = new Result();
                r.title = cleanHtml(o.optString("title")); r.url = o.optString("url");
                r.snippet = cleanHtml(o.optString("description"));
                out.add(r);
            }
        }
        return out;
    }

    // ---------- Google CSE (provider = "cse:<cx>") ----------
    private List<Result> cse(String query, String key, String prov, boolean images) throws Exception {
        String cx = prov.contains(":") ? prov.substring(prov.indexOf(':') + 1) : "";
        if (cx.isEmpty()) throw new Exception("CSE ke liye Settings me provider 'cse:YOUR_CX' likho");
        String url = "https://www.googleapis.com/customsearch/v1?key=" + enc(key)
                + "&cx=" + enc(cx) + "&q=" + enc(query) + (images ? "&searchType=image" : "");
        JSONObject res = new JSONObject(get(url, null));
        JSONArray arr = res.optJSONArray("items");
        List<Result> out = new ArrayList<>();
        if (arr != null) for (int i = 0; i < arr.length() && out.size() < 15; i++) {
            JSONObject o = arr.getJSONObject(i);
            Result r = new Result();
            r.title = o.optString("title"); r.snippet = o.optString("snippet");
            if (images) {
                r.imageUrl = o.optString("link");
                JSONObject img = o.optJSONObject("image");
                r.url = img != null ? img.optString("contextLink", r.imageUrl) : r.imageUrl;
            } else r.url = o.optString("link");
            out.add(r);
        }
        return out;
    }

    // ---------- HTTP helpers ----------
    private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    private String get(String url, String[] headers) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36");
        if (headers != null) for (int i = 0; i + 1 < headers.length; i += 2)
            c.setRequestProperty(headers[i], headers[i + 1]);
        return read(c);
    }

    private JSONObject post(String url, JSONObject body, String hName, String hVal) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(15000); c.setReadTimeout(25000);
        c.setRequestProperty("Content-Type", "application/json");
        if (hName != null) c.setRequestProperty(hName, hVal);
        c.setDoOutput(true);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        return new JSONObject(read(c));
    }

    private String read(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192]; int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        }
        if (code < 200 || code >= 300) {
            if (code == 401 || code == 403) throw new Exception("Search API key galat hai (HTTP " + code + ") — Settings check karo");
            if (code == 429) throw new Exception("Search quota khatm (HTTP 429) — thodi der baad try karo");
            throw new Exception("Search error HTTP " + code);
        }
        return sb.toString();
    }

    static String cleanHtml(String s) {
        if (s == null) return "";
        return s.replaceAll("<[^>]+>", "")
                .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'")
                .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").trim();
    }
}
