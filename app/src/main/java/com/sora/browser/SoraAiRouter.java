package com.sora.browser;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.*;
import java.util.concurrent.Executors;

/** Sora AI Router — priority fallback chain. Disabled/empty/cooldown provider skip.
 *  Jawab ke saath provider badge ("Via Gemini 3.8"). Keys kabhi log nahi. */
public class SoraAiRouter {
    public interface Callback { void onResult(String text, String providerLabel, String error); }
    public interface TestCallback { void onTest(String feedback); }

    private static final String[] CHAIN = {
        "GEMINI_API_KEY","GROQ_API_KEY","OPENROUTER_API_KEY","MISTRAL_API_KEY",
        "ZAI_GLM_API_KEY","COHERE_API_KEY","CLOUDFLARE_WORKERS_AI_KEY","POLLINATIONS_API_KEY",
        "TOKEN_HARBOR_API_KEY","UNOROUTER_API_KEY","LIGHTCANVAS_API_KEY","HUGGINGFACE_API_KEY"
    };
    private final SoraApiVault vault;
    private final Handler main = new Handler(Looper.getMainLooper());

    public SoraAiRouter(Context c) { vault = new SoraApiVault(c); }
    public SoraApiVault vault() { return vault; }
    public boolean hasAnyKey() {
        for (String id : CHAIN) if (vault.isReady(id)) return true;
        return false;
    }

    public void ask(String prompt, Callback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            String lastErr = null;
            for (String id : CHAIN) {
                if (!vault.isReady(id) || SoraApiVault.inCooldown(id)) continue;
                try {
                    String[] r = callProvider(id, prompt);
                    SoraApiVault.markOk(id);
                    main.post(() -> cb.onResult(r[0], r[1], null));
                    return;
                } catch (SoraHttp.HttpError e) {
                    SoraApiVault.markError(id, e.code);
                    lastErr = SoraApiVault.byId(id).name + ": " + e.getMessage();
                } catch (Exception e) {
                    SoraApiVault.markError(id, 0);
                    lastErr = SoraApiVault.byId(id).name + ": " + SoraHttp.friendly(e);
                }
            }
            String err = lastErr != null
                    ? "Sab AI providers fail hue. Aakhri: " + lastErr + " — API Hub me key/test check karo."
                    : "Koi AI key ready nahi hai. Settings > API Hub me apni key dalo — koi fake jawab nahi milega.";
            main.post(() -> cb.onResult(null, null, err));
        });
    }

    /** Ek provider ko test karo (API Hub Save & Test). */
    public void test(String id, TestCallback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            long t0 = System.currentTimeMillis();
            try {
                if (!vault.hasKey(id)) { main.post(() -> cb.onTest("No Key")); return; }
                if (vault.endpoint(id).isEmpty()) { main.post(() -> cb.onTest("Endpoint Needed")); return; }
                SoraApiVault.clearCooldown(id);
                callProvider(id, "Reply with exactly: OK");
                SoraApiVault.markOk(id);
                long ms = System.currentTimeMillis() - t0;
                main.post(() -> cb.onTest("OK • " + ms + "ms"));
            } catch (SoraHttp.HttpError e) {
                SoraApiVault.markError(id, e.code);
                main.post(() -> cb.onTest(e.getMessage()));
            } catch (Exception e) {
                SoraApiVault.markError(id, 0);
                main.post(() -> cb.onTest(SoraHttp.friendly(e)));
            }
        });
    }

    /** @return {answer, providerLabel} */
    private String[] callProvider(String id, String prompt) throws Exception {
        String key = vault.readKey(id);
        if (key == null || key.isEmpty()) throw new Exception("key nahi mili");
        if ("GEMINI_API_KEY".equals(id)) return askGemini(key, prompt);
        return askOpenAiCompatible(id, key, prompt);
    }

    private String[] askGemini(String key, String prompt) throws Exception {
        // Model fallback: user model pehle, phir chain. 404/429 pe agla model.
        LinkedHashSet<String> models = new LinkedHashSet<>();
        String userModel = vault.model("GEMINI_API_KEY");
        if (!userModel.isEmpty()) models.add(userModel);
        models.addAll(Arrays.asList("gemini-3.8-flash","gemini-3.6-flash","gemini-3.5-flash-lite","gemini-4-hydrogen"));
        Exception last = null;
        for (String model : models) {
            try {
                String ep = vault.endpoint("GEMINI_API_KEY").replace("{model}", model);
                // AQ. Auth keys ke liye x-goog-api-key header hi sahi tareeka hai
                // (?key= URL me key bhi expose hoti hai, purana tareeka hata diya).
                Map<String,String> headers = new HashMap<>();
                headers.put("x-goog-api-key", key);
                JSONObject body = new JSONObject().put("contents", new JSONArray().put(
                        new JSONObject().put("parts", new JSONArray().put(
                                new JSONObject().put("text", prompt)))));
                JSONObject res = SoraHttp.postJson(ep, body, headers);
                JSONArray cand = res.optJSONArray("candidates");
                if (cand == null || cand.length() == 0) throw new Exception("Gemini ne jawab nahi diya");
                JSONArray parts = cand.getJSONObject(0).getJSONObject("content").optJSONArray("parts");
                StringBuilder sb = new StringBuilder();
                if (parts != null) for (int i = 0; i < parts.length(); i++)
                    sb.append(parts.getJSONObject(i).optString("text"));
                if (sb.length() == 0) throw new Exception("Gemini ka jawab khaali aaya");
                String label = "Via Gemini " + model.replace("gemini-", "").replace("-flash", "").replace("-lite", " Lite");
                return new String[]{sb.toString().trim(), label};
            } catch (SoraHttp.HttpError e) {
                last = e;
                if (e.code == 404 || e.code == 429) continue; // agla model try karo
                throw e;
            } catch (Exception e) {
                // Network glitch pe SoraHttp pehle hi 3 retry kar chuka hai —
                // baaki models pe wahi fail dohrana sirf time waste hai.
                throw e;
            }
        }
        throw last != null ? last : new Exception("Gemini fail ho gaya");
    }

    private String[] askOpenAiCompatible(String id, String key, String prompt) throws Exception {
        String ep = vault.endpoint(id);
        if ("CLOUDFLARE_WORKERS_AI_KEY".equals(id)) {
            String acc = vault.readKey("CLOUDFLARE_ACCOUNT_ID");
            if (acc == null || acc.isEmpty()) throw new Exception("Cloudflare Account ID API Hub me dalo");
            ep = ep.replace("{account}", acc.trim());
        }
        String model = vault.model(id);
        if (model.isEmpty()) throw new Exception("Model naam API Hub me bharo");
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("messages", new JSONArray().put(
                        new JSONObject().put("role", "user").put("content", prompt)))
                .put("temperature", 0.5);
        Map<String,String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + key);
        if ("OPENROUTER_API_KEY".equals(id)) {
            headers.put("HTTP-Referer", "https://sora.browser");
            headers.put("X-Title", "Sora Browser");
        }
        JSONObject res = SoraHttp.postJson(ep, body, headers);
        JSONArray choices = res.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new Exception("AI ne jawab nahi diya");
        JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
        String text = msg != null ? msg.optString("content") : "";
        if (text == null || text.trim().isEmpty()) throw new Exception("AI ka jawab khaali aaya");
        return new String[]{text.trim(), "Via " + SoraApiVault.byId(id).name};
    }

    /** Sora Lens vision: Gemini inline_data pehle, phir OpenAI-compatible multimodal.
     *  base64Jpeg <=1024px JPEG (caller compress karta hai). Key kabhi log nahi. */
    public void askVision(String prompt, String base64Jpeg, Callback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            String lastErr = null;
            for (String id : CHAIN) {
                if (!vault.isReady(id) || SoraApiVault.inCooldown(id)) continue;
                try {
                    String key = vault.readKey(id);
                    if (key == null || key.isEmpty()) continue;
                    String[] r = "GEMINI_API_KEY".equals(id)
                            ? askGeminiVision(key, prompt, base64Jpeg)
                            : askOpenAiVision(id, key, prompt, base64Jpeg);
                    SoraApiVault.markOk(id);
                    main.post(() -> cb.onResult(r[0], r[1], null));
                    return;
                } catch (SoraHttp.HttpError e) {
                    SoraApiVault.markError(id, e.code);
                    lastErr = SoraApiVault.byId(id).name + ": " + e.getMessage();
                } catch (Exception e) {
                    lastErr = SoraApiVault.byId(id).name + ": " + SoraHttp.friendly(e);
                }
            }
            String err = lastErr != null
                    ? "Vision fail hua. Aakhri: " + lastErr + " — API Hub me Gemini key check karo."
                    : "Lens ke liye Gemini key chahiye. Settings > API Hub me key dalo — koi fake jawab nahi.";
            main.post(() -> cb.onResult(null, null, err));
        });
    }

    private String[] askGeminiVision(String key, String prompt, String base64Jpeg) throws Exception {
        LinkedHashSet<String> models = new LinkedHashSet<>();
        String userModel = vault.model("GEMINI_API_KEY");
        if (!userModel.isEmpty()) models.add(userModel);
        models.addAll(Arrays.asList("gemini-3.8-flash","gemini-3.6-flash","gemini-3.5-flash-lite"));
        Exception last = null;
        for (String model : models) {
            try {
                String ep = vault.endpoint("GEMINI_API_KEY").replace("{model}", model);
                Map<String,String> headers = new HashMap<>();
                headers.put("x-goog-api-key", key);
                JSONObject inline = new JSONObject()
                        .put("mime_type", "image/jpeg").put("data", base64Jpeg);
                JSONArray parts = new JSONArray()
                        .put(new JSONObject().put("text", prompt))
                        .put(new JSONObject().put("inline_data", inline));
                JSONObject body = new JSONObject().put("contents", new JSONArray().put(
                        new JSONObject().put("parts", parts)));
                JSONObject res = SoraHttp.postJson(ep, body, headers);
                JSONArray cand = res.optJSONArray("candidates");
                if (cand == null || cand.length() == 0) throw new Exception("Gemini ne jawab nahi diya");
                JSONArray rp = cand.getJSONObject(0).getJSONObject("content").optJSONArray("parts");
                StringBuilder sb = new StringBuilder();
                if (rp != null) for (int i = 0; i < rp.length(); i++)
                    sb.append(rp.getJSONObject(i).optString("text"));
                if (sb.length() == 0) throw new Exception("Gemini ka jawab khaali aaya");
                return new String[]{sb.toString().trim(), "Via Gemini Vision"};
            } catch (SoraHttp.HttpError e) {
                last = e;
                if (e.code == 404 || e.code == 429) continue;
                throw e;
            }
        }
        throw last != null ? last : new Exception("Gemini Vision fail");
    }

    private String[] askOpenAiVision(String id, String key, String prompt, String base64Jpeg) throws Exception {
        String ep = vault.endpoint(id);
        if (ep == null || ep.isEmpty()) throw new Exception("Endpoint nahi hai");
        if ("CLOUDFLARE_WORKERS_AI_KEY".equals(id)) {
            String acc = vault.readKey("CLOUDFLARE_ACCOUNT_ID");
            if (acc == null || acc.isEmpty()) throw new Exception("Cloudflare Account ID dalo");
            ep = ep.replace("{account}", acc.trim());
        }
        String model = vault.model(id);
        if (model.isEmpty()) throw new Exception("Model naam bharo");
        JSONArray content = new JSONArray()
                .put(new JSONObject().put("type", "text").put("text", prompt))
                .put(new JSONObject().put("type", "image_url").put("image_url",
                        new JSONObject().put("url", "data:image/jpeg;base64," + base64Jpeg)));
        JSONObject body = new JSONObject().put("model", model)
                .put("messages", new JSONArray().put(new JSONObject()
                        .put("role", "user").put("content", content)))
                .put("temperature", 0.5);
        Map<String,String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + key);
        if ("OPENROUTER_API_KEY".equals(id)) {
            headers.put("HTTP-Referer", "https://sora.browser");
            headers.put("X-Title", "Sora Browser");
        }
        JSONObject res = SoraHttp.postJson(ep, body, headers);
        JSONArray choices = res.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new Exception("AI ne jawab nahi diya");
        JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
        Object c = msg != null ? msg.opt("content") : null;
        String text = c instanceof String ? (String) c : "";
        if (text.trim().isEmpty()) throw new Exception("Vision jawab khaali (model image support nahi karta hoga)");
        return new String[]{text.trim(), "Via " + SoraApiVault.byId(id).name + " Vision"};
    }
}
