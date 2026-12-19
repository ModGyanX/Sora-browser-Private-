package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.*;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.util.*;
import java.util.concurrent.Executors;

/** Voice + Translate modules.
 *  STT: phone SpeechRecognizer default (MainActivity), cloud configurable adapter optional.
 *  TTS: ElevenLabs -> Sarvam -> Speechify (configured ho to), warna native TextToSpeech hamesha.
 *  Translate: DeepL (configured) -> SoraAiRouter fallback. Voyage embeddings smart history. */
public class SoraVoice {
    public interface TextCallback { void onText(String text, String error); }
    public interface DoneCallback { void onDone(String info, String error); }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final SoraApiVault vault;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private MediaPlayer player;
    private AudioRecord recorder;
    private volatile boolean recording;
    private ByteArrayOutputStream pcm;

    public SoraVoice(Context c) {
        ctx = c; prefs = c.getSharedPreferences("sora", Context.MODE_PRIVATE);
        vault = new SoraApiVault(c);
    }
    public boolean cloudSttOn() { return prefs.getBoolean("cloud_stt", false); }
    public boolean smartHistoryOn() { return prefs.getBoolean("smart_history", false); }

    // ---------- Cloud STT (configurable endpoint, WAV POST) ----------
    private static final String[] STT_CHAIN = {
        "DEEPGRAM_API_KEY","ASSEMBLYAI_API_KEY","SPEECHMATICS_API_KEY","GLADIA_API_KEY","SARVAM_API_KEY"};

    public boolean cloudSttReady() {
        if (!cloudSttOn()) return false;
        for (String id : STT_CHAIN) if (vault.isReady(id) && !SoraApiVault.inCooldown(id)) return true;
        return false;
    }
    public void startRecording() throws Exception {
        int rate = 16000;
        int buf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(buf, 8192));
        if (recorder.getState() != AudioRecord.STATE_INITIALIZED) throw new Exception("Mic start nahi hua");
        pcm = new ByteArrayOutputStream();
        recording = true;
        recorder.startRecording();
        Executors.newSingleThreadExecutor().execute(() -> {
            byte[] b = new byte[4096];
            while (recording) {
                int n = recorder.read(b, 0, b.length);
                if (n > 0) pcm.write(b, 0, n);
            }
        });
    }
    public void stopAndTranscribe(TextCallback cb) {
        recording = false;
        try { if (recorder != null) { recorder.stop(); recorder.release(); } } catch (Exception ignored) {}
        recorder = null;
        byte[] wav = wavWrap(pcm != null ? pcm.toByteArray() : new byte[0], 16000);
        Executors.newSingleThreadExecutor().execute(() -> {
            String lastErr = null;
            for (String id : STT_CHAIN) {
                if (!vault.isReady(id) || SoraApiVault.inCooldown(id)) continue;
                try {
                    Map<String,String> h = new HashMap<>();
                    h.put("Authorization", "Bearer " + vault.readKey(id));
                    SoraHttp.Resp r = SoraHttp.request("POST", vault.endpoint(id), wav, "audio/wav", h, 15000, 45000);
                    if (r.code < 200 || r.code >= 300) throw SoraHttp.error(r);
                    String text = parseTranscript(r.body);
                    if (text == null || text.trim().isEmpty()) throw new Exception("transcript khaali");
                    SoraApiVault.markOk(id);
                    main.post(() -> cb.onText(text.trim(), null));
                    return;
                } catch (SoraHttp.HttpError e) {
                    SoraApiVault.markError(id, e.code); lastErr = e.getMessage();
                } catch (Exception e) {
                    SoraApiVault.markError(id, 0); lastErr = "cloud STT fail";
                }
            }
            String err = lastErr != null ? lastErr : "Cloud STT configured nahi — API Hub me endpoint bharo";
            main.post(() -> cb.onText(null, err));
        });
    }
    private String parseTranscript(String body) {
        try {
            JSONObject o = new JSONObject(body);
            String t = o.optString("transcript", o.optString("text", ""));
            if (!t.isEmpty()) return t;
            JSONObject res = o.optJSONObject("results");
            if (res != null) {
                JSONArray ch = res.optJSONArray("channels");
                if (ch != null && ch.length() > 0) {
                    JSONArray alt = ch.getJSONObject(0).optJSONArray("alternatives");
                    if (alt != null && alt.length() > 0) return alt.getJSONObject(0).optString("transcript");
                }
            }
        } catch (Exception ignored) {}
        return body != null && body.length() < 500 ? body : null;
    }
    private byte[] wavWrap(byte[] pcmData, int rate) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            int total = 36 + pcmData.length;
            out.write("RIFF".getBytes()); writeIntLE(out, total); out.write("WAVEfmt ".getBytes());
            writeIntLE(out, 16); writeShortLE(out, 1); writeShortLE(out, 1);
            writeIntLE(out, rate); writeIntLE(out, rate * 2); writeShortLE(out, 2); writeShortLE(out, 16);
            out.write("data".getBytes()); writeIntLE(out, pcmData.length); out.write(pcmData);
        } catch (Exception ignored) {}
        return out.toByteArray();
    }
    private void writeIntLE(ByteArrayOutputStream o, int v) { o.write(v); o.write(v >> 8); o.write(v >> 16); o.write(v >> 24); }
    private void writeShortLE(ByteArrayOutputStream o, int v) { o.write(v); o.write(v >> 8); }

    // ---------- TTS Read Aloud ----------
    public void speak(String text, DoneCallback cb) {
        if (text == null || text.trim().isEmpty()) { cb.onDone(null, "Padhne ke liye text nahi hai"); return; }
        String clipped = text.length() > 2500 ? text.substring(0, 2500) : text;
        Executors.newSingleThreadExecutor().execute(() -> {
            // ElevenLabs (verified endpoint shape) -> Sarvam/Speechify configurable
            String[] chain = {"ELEVENLABS_API_KEY","SARVAM_API_KEY","SPEECHIFY_API_KEY"};
            for (String id : chain) {
                if (!vault.isReady(id) || SoraApiVault.inCooldown(id)) continue;
                try {
                    byte[] audio = ttsCloud(id, clipped);
                    if (audio == null || audio.length < 100) throw new Exception("audio khaali");
                    SoraApiVault.markOk(id);
                    main.post(() -> playAudio(audio, SoraApiVault.byId(id).name, clipped, cb));
                    return;
                } catch (SoraHttp.HttpError e) { SoraApiVault.markError(id, e.code); }
                  catch (Exception e) { SoraApiVault.markError(id, 0); }
            }
            main.post(() -> speakNative(clipped, cb));
        });
    }
    private byte[] ttsCloud(String id, String text) throws Exception {
        String key = vault.readKey(id);
        if ("ELEVENLABS_API_KEY".equals(id)) {
            String model = vault.model(id), voice = "JBFqnCBsd6RMkjVDRZzb"; // default public voice id
            if (model.contains("|")) { String[] p = model.split("\\|", 2); model = p[0]; voice = p[1]; }
            String url = vault.endpoint(id).replace("{voice}", voice);
            JSONObject body = new JSONObject().put("text", text)
                    .put("model_id", model.isEmpty() ? "eleven_multilingual_v2" : model);
            Map<String,String> h = new HashMap<>();
            h.put("xi-api-key", key); h.put("Accept", "audio/mpeg");
            SoraHttp.Resp r = SoraHttp.request("POST", url,
                    body.toString().getBytes("UTF-8"), "application/json", h, 15000, 45000);
            if (r.code < 200 || r.code >= 300) throw SoraHttp.error(r);
            return r.bytes;
        }
        // Sarvam / Speechify: configurable endpoint, POST {text} Bearer, audio bytes expect.
        JSONObject body = new JSONObject().put("text", text).put("input", text);
        Map<String,String> h = new HashMap<>(); h.put("Authorization", "Bearer " + key);
        SoraHttp.Resp r = SoraHttp.request("POST", vault.endpoint(id),
                body.toString().getBytes("UTF-8"), "application/json", h, 15000, 45000);
        if (r.code < 200 || r.code >= 300) throw SoraHttp.error(r);
        String ct = r.body != null && r.body.startsWith("{") ? "json" : "audio";
        if ("json".equals(ct)) {
            JSONObject o = new JSONObject(r.body);
            String b64 = o.optString("audio", o.optString("audioContent", ""));
            if (!b64.isEmpty()) return android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            throw new Exception("audio response samajh nahi aaya");
        }
        return r.bytes;
    }
    private void playAudio(byte[] audio, String via, String fallbackText, DoneCallback cb) {
        try {
            File f = new File(ctx.getCacheDir(), "sora_tts.mp3");
            try (FileOutputStream fos = new FileOutputStream(f)) { fos.write(audio); }
            stopSpeaking();
            player = new MediaPlayer();
            player.setDataSource(f.getAbsolutePath());
            player.prepare(); player.start();
            cb.onDone("Listen • Via " + via, null);
        } catch (Exception e) { speakNative(fallbackText, cb); }
    }
    private void speakNative(String text, DoneCallback cb) {
        if (text == null || text.isEmpty()) { cb.onDone(null, "Audio play nahi hua"); return; }
        if (tts == null) {
            tts = new TextToSpeech(ctx, status -> {
                if (status == TextToSpeech.SUCCESS) {
                    tts.setLanguage(new Locale("hi", "IN"));
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "sora");
                    cb.onDone("Listen • Phone voice", null);
                } else cb.onDone(null, "Phone voice available nahi");
            });
        } else {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "sora");
            cb.onDone("Listen • Phone voice", null);
        }
    }
    public boolean isSpeaking() {
        try { if (player != null && player.isPlaying()) return true; } catch (Exception ignored) {}
        try { return tts != null && tts.isSpeaking(); } catch (Exception ignored) { return false; }
    }
    public void stop() { stopSpeaking(); }
    public void stopSpeaking() {
        try { if (player != null) { player.stop(); player.release(); player = null; } } catch (Exception ignored) {}
        try { if (tts != null) tts.stop(); } catch (Exception ignored) {}
    }

    // ---------- Translate ----------
    public void translate(String text, String target, TextCallback cb) {
        // Hinglish DeepL me nahi hota — AI router. Hindi/Odia/English DeepL try, phir AI.
        boolean deeplOk = !"Hinglish".equals(target) && vault.isReady("DEEPL_API_KEY")
                && !SoraApiVault.inCooldown("DEEPL_API_KEY");
        if (!deeplOk) { translateViaAi(text, target, cb); return; }
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                String lang = "Hindi".equals(target) ? "HI" : "Odia".equals(target) ? "OR" : "EN-US";
                String form = "text=" + SoraHttp.enc(text) + "&target_lang=" + lang;
                Map<String,String> h = new HashMap<>();
                h.put("Authorization", "DeepL-Auth-Key " + vault.readKey("DEEPL_API_KEY"));
                SoraHttp.Resp r = SoraHttp.request("POST", vault.endpoint("DEEPL_API_KEY"),
                        form.getBytes("UTF-8"), "application/x-www-form-urlencoded", h, 15000, 45000);
                if (r.code < 200 || r.code >= 300) throw SoraHttp.error(r);
                JSONArray arr = new JSONObject(r.body).optJSONArray("translations");
                String out = arr != null && arr.length() > 0 ? arr.getJSONObject(0).optString("text") : "";
                if (out.isEmpty()) throw new Exception("DeepL jawab khaali");
                SoraApiVault.markOk("DEEPL_API_KEY");
                main.post(() -> cb.onText(out + "\n\n— Via DeepL", null));
            } catch (SoraHttp.HttpError e) {
                SoraApiVault.markError("DEEPL_API_KEY", e.code);
                main.post(() -> translateViaAi(text, target, cb));
            } catch (Exception e) {
                SoraApiVault.markError("DEEPL_API_KEY", 0);
                main.post(() -> translateViaAi(text, target, cb));
            }
        });
    }
    private void translateViaAi(String text, String target, TextCallback cb) {
        String clipped = text.length() > 6000 ? text.substring(0, 6000) : text;
        new SoraAiRouter(ctx).ask("Is text ko " + target + " me translate karo. Sirf translation do:\n\n" + clipped,
                (ans, provider, error) -> cb.onText(
                        error != null ? null : ans + (provider != null ? "\n\n— " + provider : ""), error));
    }

    // ---------- Voyage embeddings (smart history, experimental, default OFF) ----------
    public void embed(List<String> texts, EmbedCallback cb) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                if (!vault.isReady("VOYAGE_AI_KEY")) throw new Exception("Voyage key API Hub me dalo");
                JSONObject body = new JSONObject().put("model", vault.model("VOYAGE_AI_KEY"))
                        .put("input", new JSONArray(texts));
                Map<String,String> h = new HashMap<>();
                h.put("Authorization", "Bearer " + vault.readKey("VOYAGE_AI_KEY"));
                JSONObject res = SoraHttp.postJson(vault.endpoint("VOYAGE_AI_KEY"), body, h);
                JSONArray data = res.optJSONArray("data");
                List<double[]> out = new ArrayList<>();
                if (data != null) for (int i = 0; i < data.length(); i++) {
                    JSONArray e = data.getJSONObject(i).optJSONArray("embedding");
                    double[] v = new double[e != null ? e.length() : 0];
                    for (int j = 0; j < v.length; j++) v[j] = e.optDouble(j);
                    out.add(v);
                }
                SoraApiVault.markOk("VOYAGE_AI_KEY");
                main.post(() -> cb.onEmbed(out, null));
            } catch (SoraHttp.HttpError e) {
                SoraApiVault.markError("VOYAGE_AI_KEY", e.code);
                main.post(() -> cb.onEmbed(null, e.getMessage()));
            } catch (Exception e) {
                main.post(() -> cb.onEmbed(null, SoraHttp.friendly(e)));
            }
        });
    }
    public interface EmbedCallback { void onEmbed(List<double[]> vectors, String error); }
    public static double cosine(double[] a, double[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return -1;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]; }
        return (na == 0 || nb == 0) ? -1 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
