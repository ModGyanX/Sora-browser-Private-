package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Sora AI — user ki apni Gemini / Groq (OpenAI-compatible) key, AES-256-GCM
 *  Android Keystore se encrypted local storage. Koi key baked-in nahi, koi fake jawab nahi. */
public class SoraAi {
    public interface Callback { void onResult(String text, String error); }

    private static final String ALIAS = "sora_ai_key";
    private final SharedPreferences prefs;
    private final Context ctxRef;
    private final Handler main = new Handler(Looper.getMainLooper());

    public SoraAi(Context c) { ctxRef = c; prefs = c.getSharedPreferences("sora", Context.MODE_PRIVATE); }

    public boolean hasKey() { return new SoraAiRouter(ctxRef).hasAnyKey() || prefs.contains("ai_key_enc"); }

    /** Editable AI model name (Settings) — future model updates bina rebuild ke.
     *  Default gemini-3.8-flash (purana model 404 de raha tha). */
    public String modelName() { String m = new SoraApiVault(ctxRef).model("GEMINI_API_KEY"); return m.isEmpty() ? "gemini-3.8-flash" : m; }
    public void saveModelName(String m) {
        if (m == null || m.trim().isEmpty()) return;
        new SoraApiVault(ctxRef).setModel("GEMINI_API_KEY", m.trim());
    }

    // Search API key bhi wahi AES-256-GCM Keystore encryption me.
    public boolean hasSearchKey() { return prefs.contains("search_key_enc"); }
    public void saveSearchKey(String key) { saveEncrypted("search_key", key); }
    public void clearSearchKey() { prefs.edit().remove("search_key_enc").remove("search_key_iv").apply(); }
    public String readSearchKey() { return readEncrypted("search_key"); }

    private void saveEncrypted(String name, String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            byte[] enc = cipher.doFinal(value.trim().getBytes(StandardCharsets.UTF_8));
            prefs.edit()
                .putString(name + "_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
                .putString(name + "_iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .apply();
        } catch (Exception ignored) {}
    }
    private String readEncrypted(String name) {
        try {
            byte[] enc = Base64.decode(prefs.getString(name + "_enc", ""), Base64.NO_WRAP);
            byte[] iv = Base64.decode(prefs.getString(name + "_iv", ""), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    public void saveKey(String key) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            byte[] enc = cipher.doFinal(key.trim().getBytes(StandardCharsets.UTF_8));
            prefs.edit()
                .putString("ai_key_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
                .putString("ai_key_iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .apply();
        } catch (Exception e) { /* key save nahi hui — hasKey() false rahega */ }
    }

    public void clearKey() { prefs.edit().remove("ai_key_enc").remove("ai_key_iv").apply(); }

    private String readKey() {
        try {
            byte[] enc = Base64.decode(prefs.getString("ai_key_enc", ""), Base64.NO_WRAP);
            byte[] iv = Base64.decode(prefs.getString("ai_key_iv", ""), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return (SecretKey) ks.getKey(ALIAS, null);
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return gen.generateKey();
    }

    /** Background thread pe API call, jawab main thread pe. v4: multi-provider router. */
    public void ask(String prompt, Callback cb) {
        new SoraAiRouter(ctxRef).ask(prompt, (text, provider, error) ->
                cb.onResult(error != null ? null : text + (provider != null ? "\n\n— " + provider : ""), error));
    }
    public void askWithProvider(String prompt, SoraAiRouter.Callback cb) {
        new SoraAiRouter(ctxRef).ask(prompt, cb);
    }

    private boolean isGeminiKey(String key) {
        return key.startsWith("AIza") || key.startsWith("AQ.");
    }

    private String askGemini(String key, String prompt) throws Exception {
        String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/" + modelName() + ":generateContent?key=" + key;
        JSONObject part = new JSONObject().put("text", prompt);
        JSONObject content = new JSONObject().put("parts", new JSONArray().put(part));
        JSONObject body = new JSONObject().put("contents", new JSONArray().put(content));
        JSONObject res = postJson(endpoint, body, null);
        JSONArray candidates = res.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0)
            throw new Exception("Gemini ne jawab nahi diya — key/model check karo");
        JSONArray parts = candidates.getJSONObject(0).getJSONObject("content").optJSONArray("parts");
        StringBuilder sb = new StringBuilder();
        if (parts != null) for (int i = 0; i < parts.length(); i++)
            sb.append(parts.getJSONObject(i).optString("text"));
        if (sb.length() == 0) throw new Exception("Gemini ka jawab khaali aaya");
        return sb.toString().trim();
    }

    private String askOpenAiCompatible(String key, String prompt) throws Exception {
        // Default Groq (free, fast). Custom endpoint Settings pref se badal sakte hain.
        String endpoint = prefs.getString("ai_endpoint", "https://api.groq.com/openai/v1/chat/completions");
        String model = modelName();
        if (model.startsWith("gemini")) model = prefs.getString("ai_model", "llama-3.3-70b-versatile");
        JSONObject msg = new JSONObject().put("role", "user").put("content", prompt);
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("messages", new JSONArray().put(msg))
                .put("temperature", 0.5);
        JSONObject res = postJson(endpoint, body, "Bearer " + key);
        JSONArray choices = res.optJSONArray("choices");
        if (choices == null || choices.length() == 0)
            throw new Exception("AI ne jawab nahi diya — key check karo");
        String text = choices.getJSONObject(0).getJSONObject("message").optString("content");
        if (text == null || text.trim().isEmpty()) throw new Exception("AI ka jawab khaali aaya");
        return text.trim();
    }

    private JSONObject postJson(String endpoint, JSONObject body, String auth) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000); conn.setReadTimeout(60000);
        conn.setRequestProperty("Content-Type", "application/json");
        if (auth != null) conn.setRequestProperty("Authorization", auth);
        conn.setDoOutput(true);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line; while ((line = r.readLine()) != null) sb.append(line);
        }
        if (code < 200 || code >= 300) {
            String detail = "";
            try { detail = new JSONObject(sb.toString()).optJSONObject("error") != null
                    ? new JSONObject(sb.toString()).getJSONObject("error").optString("message") : ""; }
            catch (Exception ignored) {}
            if (code == 400) throw new Exception("AI request galat hai (400) — key ya model naam check karo"
                    + (detail.isEmpty() ? "" : ": " + detail));
            if (code == 401 || code == 403) throw new Exception("AI key invalid hai (HTTP " + code + ") — Settings me sahi key dalo");
            if (code == 404) throw new Exception("AI model nahi mila (404) — model purana/band ho gaya hoga. "
                    + "Settings me AI Model Name badlo (abhi: " + modelName() + ")");
            if (code == 429) throw new Exception("AI quota khatm (429) — thodi der baad try karo ya key ka plan check karo");
            if (code >= 500) throw new Exception("AI server error (HTTP " + code + ") — thodi der baad try karo");
            throw new Exception("AI error " + code + (detail.isEmpty() ? " — key check karo" : ": " + detail));
        }
        return new JSONObject(sb.toString());
    }
}
