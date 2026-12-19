package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Sora API Vault — 36 key slots (+ Cloudflare account id), sab AES-256-GCM
 *  Android Keystore encrypted, sirf phone ke private storage me.
 *  Koi key APK me baked nahi, koi key log nahi hoti. User API Hub me dalta hai. */
public class SoraApiVault {
    public static final int CAT_AI = 0, CAT_SEARCH = 1, CAT_VOICE = 2, CAT_STUDIO = 3;

    public static class Provider {
        public final String id, name, defModel, defEndpoint, hint;
        public final int cat;
        Provider(String id, String name, int cat, String defModel, String defEndpoint, String hint) {
            this.id = id; this.name = name; this.cat = cat;
            this.defModel = defModel; this.defEndpoint = defEndpoint; this.hint = hint;
        }
    }

    // Exact slot names. Uncertain endpoint blank/editable — guess nahi, safely skip.
    public static final Provider[] PROVIDERS = {
        // Batch 1 — AI (12)
        new Provider("GEMINI_API_KEY","Gemini",CAT_AI,"gemini-3.8-flash",
            "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent","AIza... / AQ.... key"),
        new Provider("GROQ_API_KEY","Groq",CAT_AI,"openai/gpt-oss-120b",
            "https://api.groq.com/openai/v1/chat/completions","gsk_... key"),
        new Provider("OPENROUTER_API_KEY","OpenRouter",CAT_AI,"openrouter/free",
            "https://openrouter.ai/api/v1/chat/completions","sk-or-... key"),
        new Provider("MISTRAL_API_KEY","Mistral",CAT_AI,"mistral-small-latest",
            "https://api.mistral.ai/v1/chat/completions","Mistral API key"),
        new Provider("ZAI_GLM_API_KEY","Z.AI (GLM)",CAT_AI,"","",
            "Endpoint + model apne Z.AI docs se bharo — blank ho to skip hoga"),
        new Provider("CLOUDFLARE_WORKERS_AI_KEY","Cloudflare Workers AI",CAT_AI,"@cf/meta/llama-3.1-8b-instruct",
            "https://api.cloudflare.com/client/v4/accounts/{account}/ai/v1/chat/completions","Account ID neeche wale slot me dalo"),
        new Provider("CLOUDFLARE_ACCOUNT_ID","Cloudflare Account ID",CAT_AI,"","","Workers AI ke liye account id"),
        new Provider("POLLINATIONS_API_KEY","Pollinations",CAT_AI,"","",
            "Endpoint + model docs se bharo — blank ho to skip hoga"),
        new Provider("COHERE_API_KEY","Cohere",CAT_AI,"command-a-03-2025",
            "https://api.cohere.ai/compatibility/v1/chat/completions","Cohere API key"),
        new Provider("TOKEN_HARBOR_API_KEY","Token Harbor",CAT_AI,"","",
            "Endpoint + model docs se bharo — blank ho to skip hoga"),
        new Provider("UNOROUTER_API_KEY","UnoRouter",CAT_AI,"","",
            "Endpoint + model docs se bharo — blank ho to skip hoga"),
        new Provider("LIGHTCANVAS_API_KEY","LightCanvas",CAT_AI,"","",
            "Endpoint + model docs se bharo — blank ho to skip hoga"),
        new Provider("HUGGINGFACE_API_KEY","Hugging Face",CAT_AI,"meta-llama/Llama-3.1-8B-Instruct",
            "https://router.huggingface.co/v1/chat/completions","hf_... key"),
        // Batch 1 — Search (4)
        new Provider("TINYFISH_API_KEY","TinyFish",CAT_SEARCH,"","",
            "Endpoint URL docs se bharo — blank ho to skip hoga"),
        new Provider("EXA_API_KEY","Exa AI",CAT_SEARCH,"","https://api.exa.ai/search","Exa API key"),
        new Provider("TAVILY_API_KEY","Tavily",CAT_SEARCH,"","https://api.tavily.com/search","tvly-... key"),
        new Provider("SERPER_API_KEY","Serper.dev",CAT_SEARCH,"","https://google.serper.dev/search","Serper API key"),
        // Batch 2 — Voice / Translate / Embeddings (9)
        new Provider("DEEPGRAM_API_KEY","Deepgram (STT)",CAT_VOICE,"","",
            "Cloud STT endpoint docs se bharo — blank ho to phone voice chalega"),
        new Provider("ASSEMBLYAI_API_KEY","AssemblyAI (STT)",CAT_VOICE,"","",
            "Cloud STT endpoint docs se bharo — blank ho to phone voice chalega"),
        new Provider("SPEECHMATICS_API_KEY","Speechmatics (STT)",CAT_VOICE,"","",
            "Cloud STT endpoint docs se bharo — blank ho to phone voice chalega"),
        new Provider("GLADIA_API_KEY","Gladia (STT)",CAT_VOICE,"","",
            "Cloud STT endpoint docs se bharo — blank ho to phone voice chalega"),
        new Provider("SARVAM_API_KEY","Sarvam (STT/TTS)",CAT_VOICE,"","",
            "Endpoint docs se bharo — blank ho to native voice chalega"),
        new Provider("ELEVENLABS_API_KEY","ElevenLabs (TTS)",CAT_VOICE,"eleven_multilingual_v2",
            "https://api.elevenlabs.io/v1/text-to-speech/{voice}","Model field me voice_id bhi chalega: model|voice_id"),
        new Provider("SPEECHIFY_API_KEY","Speechify (TTS)",CAT_VOICE,"","",
            "Endpoint docs se bharo — blank ho to native voice chalega"),
        new Provider("DEEPL_API_KEY","DeepL (Translate)",CAT_VOICE,"",
            "https://api-free.deepl.com/v2/translate","Free key :fx wali; Pro ho to endpoint api.deepl.com karo"),
        new Provider("VOYAGE_AI_KEY","Voyage AI (Embeddings)",CAT_VOICE,"voyage-3-lite",
            "https://api.voyageai.com/v1/embeddings","Smart History toggle default OFF hai"),
        // Batch 3 — Studio stored keys (11)
        new Provider("ILOVEAPI_KEY","iLoveAPI",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("AI_HORDE_API_KEY","AI Horde",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("AGNES_AI_KEY","Agnes AI",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("BYTEZ_API_KEY","Bytez",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("STABILITY_AI_KEY","Stability AI",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("KIE_AI_KEY","kie.ai",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("WAVESPEED_API_KEY","WaveSpeed",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("GENMAGIC_API_KEY","GenMagic",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("NOVAI_API_KEY","NovAI",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("FREELIPSYNC_API_KEY","FreeLipSync",CAT_STUDIO,"","","Future tools ke liye stored"),
        new Provider("TUNOVA_API_KEY","Tunova",CAT_STUDIO,"","","Future tools ke liye stored"),
    };

    public static Provider byId(String id) {
        for (Provider p : PROVIDERS) if (p.id.equals(id)) return p;
        return null;
    }
    public static List<Provider> byCat(int cat) {
        List<Provider> out = new ArrayList<>();
        for (Provider p : PROVIDERS) if (p.cat == cat) out.add(p);
        return out;
    }

    private static final String ALIAS = "sora_ai_key"; // purani key se hi decrypt — migration safe
    private final SharedPreferences prefs;
    private static final ConcurrentHashMap<String, Long> COOLDOWN = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> LAST_ERROR = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Integer> TRANSIENT_FAILS = new ConcurrentHashMap<>();

    public SoraApiVault(Context c) {
        prefs = c.getSharedPreferences("sora", Context.MODE_PRIVATE);
        migrateLegacy();
    }

    /** Purani single AI/Search key ko sahi slot me le jao (ek baar). */
    private void migrateLegacy() {
        if (prefs.getBoolean("vault_migrated", false)) return;
        String legacy = readEncryptedRaw("ai_key");
        if (legacy != null && !legacy.isEmpty()) {
            String slot = (legacy.startsWith("AIza") || legacy.startsWith("AQ."))
                    ? "GEMINI_API_KEY" : "GROQ_API_KEY";
            if (!hasKey(slot)) saveKey(slot, legacy);
            String m = prefs.getString("ai_model_name", "");
            if (!m.isEmpty() && "GEMINI_API_KEY".equals(slot)) setModel(slot, m);
        }
        String sk = readEncryptedRaw("search_key");
        String prov = prefs.getString("search_provider", "ddg");
        if (sk != null && !sk.isEmpty() && "serper".equals(prov) && !hasKey("SERPER_API_KEY"))
            saveKey("SERPER_API_KEY", sk);
        prefs.edit().putBoolean("vault_migrated", true).apply();
    }

    // ---- encrypted key storage ----
    /** Paste ki gayi key saaf karo: space/newline/quote, "Bearer " prefix,
     *  "NAME=value" format, aakhir ka comma/semicolon — ye sab 401 ki wajah bante hain. */
    public static String cleanKey(String value) {
        if (value == null) return null;
        String v = value.trim();
        int eq = v.indexOf('=');
        if (eq > 0 && v.substring(0, eq).matches("[A-Za-z0-9_\\- ]+")
                && !v.substring(0, eq).contains(".")) v = v.substring(eq + 1).trim();
        if (v.regionMatches(true, 0, "Bearer ", 0, 7)) v = v.substring(7).trim();
        v = v.replaceAll("\\s+", "");
        while (v.length() > 1 && ((v.startsWith("\"") && v.endsWith("\""))
                || (v.startsWith("'") && v.endsWith("'"))
                || (v.startsWith("`") && v.endsWith("`"))))
            v = v.substring(1, v.length() - 1);
        while (v.endsWith(",") || v.endsWith(";")) v = v.substring(0, v.length() - 1);
        return v;
    }
    public boolean hasKey(String id) { return prefs.contains("vault_" + id + "_enc"); }
    public void saveKey(String id, String value) {
        String v = cleanKey(value);
        if (v == null || v.isEmpty()) return;
        saveEncryptedRaw("vault_" + id, v);
        clearCooldown(id); // edit pe cooldown turant saaf
    }
    /** Purani saved key bhi use pe saaf — dobara paste karne ki zaroorat nahi. */
    public String readKey(String id) { return cleanKey(readEncryptedRaw("vault_" + id)); }
    public void clearKey(String id) {
        prefs.edit().remove("vault_" + id + "_enc").remove("vault_" + id + "_iv").apply();
        clearCooldown(id);
    }
    private void saveEncryptedRaw(String name, String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            byte[] enc = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            prefs.edit()
                .putString(name + "_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
                .putString(name + "_iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .apply();
        } catch (Exception ignored) {}
    }
    private String readEncryptedRaw(String name) {
        try {
            String e = prefs.getString(name + "_enc", null);
            String ivs = prefs.getString(name + "_iv", null);
            if (e == null || ivs == null) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(),
                    new GCMParameterSpec(128, Base64.decode(ivs, Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(e, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception ex) { return null; }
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

    private static String stripQuotes(String v) {
        while (v.length() > 1 && (v.charAt(0) == '"' || v.charAt(0) == '\'' || v.charAt(0) == '`'))
            v = v.substring(1);
        while (v.length() > 1 && (v.charAt(v.length()-1) == '"' || v.charAt(v.length()-1) == '\''
                || v.charAt(v.length()-1) == '`'))
            v = v.substring(0, v.length() - 1);
        return v;
    }

    // ---- toggles / model / endpoint ----
    public boolean isEnabled(String id) { return prefs.getBoolean("vault_on_" + id, true); }
    public void setEnabled(String id, boolean on) { prefs.edit().putBoolean("vault_on_" + id, on).apply(); }
    public String model(String id) {
        Provider p = byId(id);
        String m = prefs.getString("vault_model_" + id, p != null ? p.defModel : "");
        return m == null ? "" : stripQuotes(m.trim());
    }
    public void setModel(String id, String m) {
        if (m != null) prefs.edit().putString("vault_model_" + id, m.trim()).apply();
    }
    public String endpoint(String id) {
        Provider p = byId(id);
        String ep = prefs.getString("vault_ep_" + id, p != null ? p.defEndpoint : "");
        return ep == null ? "" : stripQuotes(ep.replaceAll("\\s+", ""));
    }
    public void setEndpoint(String id, String ep) {
        if (ep != null) prefs.edit().putString("vault_ep_" + id, ep.trim()).apply();
    }
    /** Ready = key hai + enabled + endpoint/model jahan chahiye wahan bhara hai. */
    public boolean isReady(String id) {
        if (!hasKey(id) || !isEnabled(id)) return false;
        Provider p = byId(id);
        if (p == null) return false;
        if (p.cat == CAT_STUDIO || "CLOUDFLARE_ACCOUNT_ID".equals(id)) return true;
        if (endpoint(id).isEmpty()) return false;
        if ("CLOUDFLARE_WORKERS_AI_KEY".equals(id) && !hasKey("CLOUDFLARE_ACCOUNT_ID")) return false;
        return true;
    }
    public int readyCount(int cat) {
        int n = 0;
        for (Provider p : byCat(cat)) if (!"CLOUDFLARE_ACCOUNT_ID".equals(p.id) && isReady(p.id)) n++;
        return n;
    }
    public int savedCount(int cat) {
        int n = 0;
        for (Provider p : byCat(cat)) if (!"CLOUDFLARE_ACCOUNT_ID".equals(p.id) && hasKey(p.id)) n++;
        return n;
    }

    // ---- cooldown tracker ----
    public static boolean inCooldown(String id) {
        Long until = COOLDOWN.get(id);
        return until != null && System.currentTimeMillis() < until;
    }
    public static long cooldownLeftMin(String id) {
        Long until = COOLDOWN.get(id);
        if (until == null) return 0;
        return Math.max(0, (until - System.currentTimeMillis() + 59999) / 60000);
    }
    public static void markError(String id, int httpCode) {
        if (httpCode == 429) {
            COOLDOWN.put(id, System.currentTimeMillis() + 10 * 60000L);
        } else if (httpCode == 401 || httpCode == 403) {
            COOLDOWN.put(id, System.currentTimeMillis() + 30 * 60000L);
        } else {
            // Transient network/server glitch: pehli fail pe cooldown NAHI —
            // lagatar 2 fail ke baad hi 2 minute ka chhota cooldown.
            int n = TRANSIENT_FAILS.containsKey(id) ? TRANSIENT_FAILS.get(id) + 1 : 1;
            TRANSIENT_FAILS.put(id, n);
            if (n >= 2) COOLDOWN.put(id, System.currentTimeMillis() + 2 * 60000L);
        }
        LAST_ERROR.put(id, "HTTP " + httpCode);
    }
    public static void markOk(String id) { COOLDOWN.remove(id); LAST_ERROR.remove(id); TRANSIENT_FAILS.remove(id); }
    public static void clearCooldown(String id) { COOLDOWN.remove(id); LAST_ERROR.remove(id); TRANSIENT_FAILS.remove(id); }
    public static void resetAllCooldowns() { COOLDOWN.clear(); LAST_ERROR.clear(); TRANSIENT_FAILS.clear(); }
    public static String lastError(String id) { return LAST_ERROR.get(id); }

    public String statusOf(String id) {
        if (!hasKey(id)) return "No Key";
        if (!isEnabled(id)) return "Saved";
        if (inCooldown(id)) return "Cooldown " + cooldownLeftMin(id) + "m";
        if (LAST_ERROR.containsKey(id)) return "Error";
        return isReady(id) ? "Active" : "Saved";
    }
}
