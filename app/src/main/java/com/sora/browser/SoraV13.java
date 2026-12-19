package com.sora.browser;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Base64;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** v13 V9: Voice Orb mode, Study flashcards/quiz, encrypted form autofill
 *  profile, health/cold-start stats. Plain Java, zero emoji. */
public final class SoraV13 {
    private SoraV13() {}

    public static volatile long coldStartMs = -1;
    public static final long bootStartNs = System.nanoTime();

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
    static void toast(Context c, String m) {
        try { Toast.makeText(c, m, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {}
    }
    static void haptic(View v) {
        try { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); }
        catch (Exception ignored) {}
    }
    static TextView tv(Context c, String t, float sp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(t); v.setTextSize(sp); v.setTextColor(color);
        if (bold) v.setTypeface(null, android.graphics.Typeface.BOLD);
        return v;
    }
    static TextView btn(Context c, String label, Runnable action) {
        TextView b = tv(c, label, 14, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackgroundResource(R.drawable.bg_glass_pill_button);
        b.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(c, 12); b.setLayoutParams(lp);
        b.setOnClickListener(v -> { haptic(v); try { action.run(); } catch (Exception ignored) {} });
        return b;
    }
    static EditText input(Context c, String hint, String value) {
        EditText e = new EditText(c);
        e.setHint(hint); e.setHintTextColor(0x80FFFFFF); e.setTextColor(0xFFFFFFFF);
        e.setTextSize(14); e.setSingleLine(true);
        e.setBackgroundResource(R.drawable.bg_input);
        e.setPadding(dp(c, 13), dp(c, 12), dp(c, 13), dp(c, 12));
        if (value != null) e.setText(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(c, 10); e.setLayoutParams(lp);
        return e;
    }

    public static class Sheet { public Dialog d; public LinearLayout list; }
    public static Sheet sheet(Activity a, String title, String subtitle) {
        Sheet u = new Sheet();
        u.d = new Dialog(a);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_smoked_sheet);
        root.setPadding(dp(a, 18), dp(a, 16), dp(a, 18), dp(a, 18));
        TextView t = tv(a, title, 19, 0xFFFFFFFF, true);
        root.addView(t);
        if (subtitle != null) {
            TextView s = tv(a, subtitle, 12.5f, 0xB3FFFFFF, false);
            s.setPadding(0, dp(a, 3), 0, 0); root.addView(s);
        }
        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.66f);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, maxH);
        sclp.topMargin = dp(a, 8); scroll.setLayoutParams(sclp);
        u.list = new LinearLayout(a);
        u.list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(u.list, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll);
        u.d.setContentView(root);
        if (u.d.getWindow() != null) {
            u.d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            u.d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            u.d.getWindow().setGravity(Gravity.BOTTOM);
            u.d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            u.d.getWindow().setDimAmount(0.55f);
            u.d.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return u;
    }

    // ---------- Encrypted form profile ----------
    private static final String FORM_ALIAS = "sora_form_profile";
    public static final String[] FORM_KEYS =
            {"name", "email", "phone", "address", "city", "state", "pin"};
    private static final String[] FORM_LABELS =
            {"Full Name", "Email", "Phone Number", "Street Address", "City", "State", "PIN Code"};

    private static SecretKey formKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(FORM_ALIAS))
            return ((KeyStore.SecretKeyEntry) ks.getEntry(FORM_ALIAS, null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(FORM_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return g.generateKey();
    }

    public static JSONObject loadFormProfile(Context c) {
        try {
            SharedPreferences p = c.getSharedPreferences("sora", Context.MODE_PRIVATE);
            String enc = p.getString("form_profile_enc", null);
            String iv = p.getString("form_profile_iv", null);
            if (enc == null || iv == null) return new JSONObject();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, formKey(),
                    new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            byte[] plain = cipher.doFinal(Base64.decode(enc, Base64.NO_WRAP));
            return new JSONObject(new String(plain, StandardCharsets.UTF_8));
        } catch (Exception e) { return new JSONObject(); }
    }

    public static boolean hasFormProfile(Context c) {
        JSONObject o = loadFormProfile(c);
        for (String k : FORM_KEYS) if (!o.optString(k).trim().isEmpty()) return true;
        return false;
    }

    private static void saveFormProfile(Context c, JSONObject o) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, formKey());
        byte[] enc = cipher.doFinal(o.toString().getBytes(StandardCharsets.UTF_8));
        c.getSharedPreferences("sora", Context.MODE_PRIVATE).edit()
                .putString("form_profile_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
                .putString("form_profile_iv",
                        Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .apply();
    }

    public static void showFormSheet(Activity a) {
        try {
            SharedPreferences prefs = a.getSharedPreferences("sora", Context.MODE_PRIVATE);
            JSONObject cur = loadFormProfile(a);
            Sheet u = sheet(a, "Addresses & Forms",
                    "Profile encrypted save hota hai. HTTPS checkout/form page pe Autofill pill aayega. Incognito me band.");
            EditText[] fields = new EditText[FORM_KEYS.length];
            for (int i = 0; i < FORM_KEYS.length; i++) {
                fields[i] = input(a, FORM_LABELS[i], cur.optString(FORM_KEYS[i]));
                if ("email".equals(FORM_KEYS[i]))
                    fields[i].setInputType(android.text.InputType.TYPE_CLASS_TEXT
                            | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
                if ("phone".equals(FORM_KEYS[i]) || "pin".equals(FORM_KEYS[i]))
                    fields[i].setInputType(android.text.InputType.TYPE_CLASS_PHONE);
                u.list.addView(fields[i]);
            }
            LinearLayout bioRow = new LinearLayout(a);
            bioRow.setOrientation(LinearLayout.HORIZONTAL);
            bioRow.setGravity(Gravity.CENTER_VERTICAL);
            bioRow.setPadding(0, dp(a, 14), 0, 0);
            TextView bioLabel = tv(a, "Autofill se pehle fingerprint/PIN", 13.5f, 0xF2FFFFFF, false);
            bioRow.addView(bioLabel, new LinearLayout.LayoutParams(0, -2, 1f));
            Switch bio = new Switch(a);
            bio.setChecked(prefs.getBoolean("form_bio", false));
            bio.setOnCheckedChangeListener((v, on) ->
                    prefs.edit().putBoolean("form_bio", on).apply());
            bioRow.addView(bio);
            u.list.addView(bioRow);
            u.list.addView(btn(a, "Save Karo", () -> {
                try {
                    JSONObject o = new JSONObject();
                    for (int i = 0; i < FORM_KEYS.length; i++)
                        o.put(FORM_KEYS[i], fields[i].getText().toString().trim());
                    saveFormProfile(a, o);
                    toast(a, "Form profile save ho gaya (encrypted)");
                    u.d.dismiss();
                } catch (Exception e) { toast(a, "Save nahi ho paya"); }
            }));
            u.list.addView(btn(a, "Profile Delete Karo", () -> {
                prefs.edit().remove("form_profile_enc").remove("form_profile_iv").apply();
                toast(a, "Form profile delete ho gaya");
                u.d.dismiss();
            }));
            u.d.show();
        } catch (Exception e) { toast(a, "Form profile nahi khula"); }
    }

    /** JS: kitne autofill-able fields hain (password fields nahi gin-te). */
    public static String autofillDetectJs() {
        return "(function(){try{var n=0;var els=document.querySelectorAll('input,textarea');"
            + "for(var i=0;i<els.length;i++){var e=els[i];var t=(e.type||'text').toLowerCase();"
            + "if(t=='password'||t=='hidden'||t=='submit'||t=='checkbox'||t=='radio')continue;"
            + "var s=((e.getAttribute('autocomplete')||'')+' '+(e.name||'')+' '+(e.id||'')+' '+(e.placeholder||'')).toLowerCase();"
            + "if(/email|phone|tel|mobile|name|address|street|city|state|postal|zip|pin/.test(s))n++;}"
            + "return n;}catch(e){return 0;}})()";
    }

    /** JS: profile fields bharo, input+change events ke saath. */
    public static String autofillFillJs(JSONObject p) {
        String json = p == null ? "{}" : p.toString();
        return "(function(){try{var P=" + json + ";var filled=0;"
            + "function setVal(e,v){if(!v)return;var d=Object.getOwnPropertyDescriptor("
            + "e.tagName=='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype,'value');"
            + "if(d&&d.set)d.set.call(e,v);else e.value=v;"
            + "e.dispatchEvent(new Event('input',{bubbles:true}));"
            + "e.dispatchEvent(new Event('change',{bubbles:true}));filled++;}"
            + "var els=document.querySelectorAll('input,textarea');"
            + "for(var i=0;i<els.length;i++){var e=els[i];var t=(e.type||'text').toLowerCase();"
            + "if(t=='password'||t=='hidden'||t=='submit'||t=='checkbox'||t=='radio')continue;"
            + "var ac=(e.getAttribute('autocomplete')||'').toLowerCase();"
            + "var s=(ac+' '+(e.name||'')+' '+(e.id||'')+' '+(e.placeholder||'')).toLowerCase();"
            + "if(ac=='email'||/e-?mail/.test(s))setVal(e,P.email);"
            + "else if(ac=='tel'||/phone|mobile|tel/.test(s))setVal(e,P.phone);"
            + "else if(ac=='postal-code'||/postal|zip|pin.?code/.test(s))setVal(e,P.pin);"
            + "else if(ac=='street-address'||/street|address/.test(s))setVal(e,P.address);"
            + "else if(/city/.test(s))setVal(e,P.city);"
            + "else if(/state|region/.test(s))setVal(e,P.state);"
            + "else if(ac=='name'||/full.?name|your.?name|^name$|\\bname\\b/.test(s))setVal(e,P.name);}"
            + "return filled;}catch(e){return 0;}})()";
    }

    /** Fingerprint/PIN gate (form autofill ke liye, jab toggle on ho). */
    public static void requireBio(Activity a, Runnable action) {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                android.hardware.biometrics.BiometricPrompt prompt =
                    new android.hardware.biometrics.BiometricPrompt.Builder(a)
                        .setTitle("Sora Autofill")
                        .setSubtitle("Fingerprint / PIN se confirm karo")
                        .setAllowedAuthenticators(
                            android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
                            | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                        .build();
                prompt.authenticate(new android.os.CancellationSignal(), a.getMainExecutor(),
                    new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(
                                android.hardware.biometrics.BiometricPrompt.AuthenticationResult r) {
                            action.run();
                        }
                        @Override public void onAuthenticationError(int code, CharSequence msg) {
                            toast(a, "Confirm nahi hua — autofill band");
                        }
                    });
                return;
            } catch (Exception ignored) {}
        }
        toast(a, "Phone pe fingerprint/PIN set nahi hai");
        action.run();
    }

    // ---------- Study Mode: flashcards + quiz ----------
    public static class StudyDeck {
        public final List<String[]> cards = new ArrayList<>(); // [q,a]
        public final List<Object[]> quiz = new ArrayList<>();  // [q, String[] options, int correct]
    }

    /** AI jawab se deck parse — fences/extra text/malformed sab safe. */
    public static StudyDeck parseStudy(String raw) {
        StudyDeck deck = new StudyDeck();
        if (raw == null) return deck;
        try {
            int s = raw.indexOf('{'), e = raw.lastIndexOf('}');
            if (s < 0 || e <= s) return deck;
            JSONObject o = new JSONObject(raw.substring(s, e + 1));
            JSONArray cards = o.optJSONArray("flashcards");
            if (cards != null) for (int i = 0; i < cards.length() && deck.cards.size() < 8; i++) {
                JSONObject c = cards.optJSONObject(i);
                if (c == null) continue;
                String q = c.optString("q").trim(), a = c.optString("a").trim();
                if (!q.isEmpty() && !a.isEmpty()) deck.cards.add(new String[]{q, a});
            }
            JSONArray quiz = o.optJSONArray("quiz");
            if (quiz != null) for (int i = 0; i < quiz.length() && deck.quiz.size() < 5; i++) {
                JSONObject c = quiz.optJSONObject(i);
                if (c == null) continue;
                String q = c.optString("q").trim();
                JSONArray opts = c.optJSONArray("options");
                if (q.isEmpty() || opts == null || opts.length() < 2) continue;
                String[] options = new String[Math.min(4, opts.length())];
                for (int j = 0; j < options.length; j++) options[j] = opts.optString(j).trim();
                int correct = c.optInt("correct", 0);
                if (correct < 0 || correct >= options.length) correct = 0;
                deck.quiz.add(new Object[]{q, options, correct});
            }
        } catch (Exception ignored) {}
        return deck;
    }

    public static void showStudyDeck(Activity a, String title, String url, String text) {
        try {
            if (text == null || text.trim().length() < 80) {
                toast(a, "Study ke liye page pe text kam hai");
                return;
            }
            SoraAi ai = new SoraAi(a);
            if (!ai.hasKey()) {
                toast(a, "AI key nahi dali — Settings > API Hub me key dalo");
                return;
            }
            Sheet u = sheet(a, "Study Mode", "Flashcards aur quiz ban rahe hain...");
            TextView status = tv(a, "AI padh raha hai, thoda wait karo...", 13.5f, 0xE6FFFFFF, false);
            status.setPadding(0, dp(a, 12), 0, 0);
            u.list.addView(status);
            u.d.show();
            String clipped = text.length() > 6000 ? text.substring(0, 6000) : text;
            String prompt = "Neeche diye text se study material banao. SIRF valid JSON do, "
                + "koi extra text/markdown nahi. Format: {\"flashcards\":[{\"q\":\"...\",\"a\":\"...\"}],"
                + "\"quiz\":[{\"q\":\"...\",\"options\":[\"...\",\"...\",\"...\",\"...\"],\"correct\":0}]}. "
                + "6-8 flashcards aur 5 MCQ. Sawal-jawab simple Hinglish/English mix me, text se hi.\n\n"
                + clipped;
            ai.askWithProvider(prompt, (answer, provider, error) -> {
                if (!u.d.isShowing()) return;
                if (error != null) { status.setText(error); return; }
                StudyDeck deck = parseStudy(answer);
                if (deck.cards.isEmpty() && deck.quiz.isEmpty()) {
                    status.setText("AI jawab samajh nahi aaya — dobara try karo. Koi fake cards nahi bane.");
                    return;
                }
                renderStudy(a, u, title, url, deck, provider);
            });
        } catch (Exception e) { toast(a, "Study Mode nahi khula"); }
    }

    static void renderStudy(Activity a, Sheet u, String title, String url,
                                    StudyDeck deck, String provider) {
        u.list.removeAllViews();
        if (provider != null) {
            TextView badge = tv(a, provider, 11.5f, 0xFF9FE8FF, true);
            u.list.addView(badge);
        }
        // Tab pills
        LinearLayout tabs = new LinearLayout(a);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(0, dp(a, 10), 0, 0);
        TextView cardsTab = tv(a, "Flashcards (" + deck.cards.size() + ")", 13.5f, 0xFFFFFFFF, true);
        TextView quizTab = tv(a, "Quick Quiz (" + deck.quiz.size() + ")", 13.5f, 0xB3FFFFFF, true);
        for (TextView t : new TextView[]{cardsTab, quizTab}) {
            t.setGravity(Gravity.CENTER);
            t.setBackgroundResource(R.drawable.bg_glass_pill_button);
            t.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.rightMargin = dp(a, 8); t.setLayoutParams(lp);
            tabs.addView(t);
        }
        u.list.addView(tabs);
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        u.list.addView(body);

        final int[] cardIdx = {0};
        final boolean[] flipped = {false};
        Runnable[] renderCards = new Runnable[1];
        renderCards[0] = () -> {
            body.removeAllViews();
            if (deck.cards.isEmpty()) {
                body.addView(tv(a, "Flashcards nahi bane.", 13.5f, 0xE6FFFFFF, false));
                return;
            }
            String[] card = deck.cards.get(cardIdx[0]);
            TextView counter = tv(a, "Card " + (cardIdx[0] + 1) + " / " + deck.cards.size()
                    + "  •  tap = jawab, swipe = agla/pichla", 12, 0x99FFFFFF, false);
            counter.setPadding(0, dp(a, 12), 0, dp(a, 8));
            body.addView(counter);
            FrameLayout cardView = new FrameLayout(a);
            cardView.setBackgroundResource(R.drawable.bg_glass_tile);
            cardView.setCameraDistance(dp(a, 1200));
            TextView face = tv(a, flipped[0] ? card[1] : card[0], 17,
                    flipped[0] ? 0xFF9FE8FF : 0xFFFFFFFF, true);
            face.setGravity(Gravity.CENTER);
            face.setPadding(dp(a, 20), dp(a, 24), dp(a, 20), dp(a, 24));
            cardView.addView(face, new FrameLayout.LayoutParams(-1, -1));
            cardView.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(a, 200)));
            final float[] downX = {0};
            cardView.setOnTouchListener((v, ev) -> {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) downX[0] = ev.getX();
                if (ev.getAction() == MotionEvent.ACTION_UP) {
                    float dx = ev.getX() - downX[0];
                    if (Math.abs(dx) > dp(a, 56)) {
                        haptic(v);
                        cardIdx[0] = (cardIdx[0] + (dx < 0 ? 1 : deck.cards.size() - 1))
                                % deck.cards.size();
                        flipped[0] = false;
                        renderCards[0].run();
                    } else {
                        haptic(v);
                        v.animate().rotationY(90f).setDuration(160).withEndAction(() -> {
                            flipped[0] = !flipped[0];
                            face.setText(flipped[0] ? card[1] : card[0]);
                            face.setTextColor(flipped[0] ? 0xFF9FE8FF : 0xFFFFFFFF);
                            v.setRotationY(-90f);
                            v.animate().rotationY(0f).setDuration(160).start();
                        }).start();
                    }
                }
                return true;
            });
            body.addView(cardView);
            LinearLayout nav = new LinearLayout(a);
            nav.setOrientation(LinearLayout.HORIZONTAL);
            TextView prev = btn(a, "Pichla", () -> {
                cardIdx[0] = (cardIdx[0] + deck.cards.size() - 1) % deck.cards.size();
                flipped[0] = false; renderCards[0].run();
            });
            TextView next = btn(a, "Agla", () -> {
                cardIdx[0] = (cardIdx[0] + 1) % deck.cards.size();
                flipped[0] = false; renderCards[0].run();
            });
            prev.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
            nlp.leftMargin = dp(a, 10); next.setLayoutParams(nlp);
            nav.addView(prev); nav.addView(next);
            body.addView(nav);
        };

        Runnable renderQuiz = () -> {
            body.removeAllViews();
            if (deck.quiz.isEmpty()) {
                body.addView(tv(a, "Quiz nahi bana.", 13.5f, 0xE6FFFFFF, false));
                return;
            }
            final int[] score = {0};
            final int[] answered = {0};
            TextView scoreTv = tv(a, "Score: 0 / " + deck.quiz.size(), 14, 0xFF9FE8FF, true);
            scoreTv.setPadding(0, dp(a, 12), 0, 0);
            body.addView(scoreTv);
            for (Object[] item : deck.quiz) {
                String q = (String) item[0];
                String[] options = (String[]) item[1];
                int correct = (Integer) item[2];
                TextView qTv = tv(a, q, 15, 0xFFFFFFFF, true);
                qTv.setPadding(0, dp(a, 16), 0, dp(a, 4));
                body.addView(qTv);
                final boolean[] done = {false};
                List<TextView> optViews = new ArrayList<>();
                for (int i = 0; i < options.length; i++) {
                    final int oi = i;
                    TextView opt = btn(a, options[i], () -> {});
                    opt.setGravity(Gravity.CENTER_VERTICAL);
                    optViews.add(opt);
                    opt.setOnClickListener(v -> {
                        if (done[0]) return;
                        done[0] = true; answered[0]++;
                        haptic(v);
                        if (oi == correct) score[0]++;
                        for (int j = 0; j < optViews.size(); j++) {
                            if (j == correct) optViews.get(j).setTextColor(0xFF7DFFB2);
                            else if (j == oi) optViews.get(j).setTextColor(0xFFFF8FA3);
                            else optViews.get(j).setTextColor(0x80FFFFFF);
                        }
                        scoreTv.setText("Score: " + score[0] + " / " + deck.quiz.size()
                                + (answered[0] == deck.quiz.size()
                                    ? (score[0] == deck.quiz.size() ? "  •  Perfect!" : "  •  Ho gaya")
                                    : ""));
                    });
                    body.addView(opt);
                }
            }
        };

        cardsTab.setOnClickListener(v -> {
            haptic(v); cardsTab.setTextColor(0xFFFFFFFF); quizTab.setTextColor(0xB3FFFFFF);
            renderCards[0].run();
        });
        quizTab.setOnClickListener(v -> {
            haptic(v); quizTab.setTextColor(0xFFFFFFFF); cardsTab.setTextColor(0xB3FFFFFF);
            renderQuiz.run();
        });
        renderCards[0].run();

        u.list.addView(btn(a, "Save Deck to Sora Notes", () -> {
            try {
                SharedPreferences prefs = a.getSharedPreferences("sora", Context.MODE_PRIVATE);
                JSONArray notes;
                try { notes = new JSONArray(prefs.getString("sora_notes", "[]")); }
                catch (Exception e) { notes = new JSONArray(); }
                StringBuilder sb = new StringBuilder("Study Deck — ")
                        .append(title == null ? "" : title).append("\n");
                for (String[] c : deck.cards)
                    sb.append("\nQ: ").append(c[0]).append("\nA: ").append(c[1]).append("\n");
                for (Object[] item : deck.quiz) {
                    String[] options = (String[]) item[1];
                    sb.append("\nQuiz: ").append(item[0])
                      .append("\nSahi jawab: ").append(options[(Integer) item[2]]).append("\n");
                }
                JSONObject o = new JSONObject();
                o.put("id", "n" + System.currentTimeMillis());
                o.put("text", sb.toString());
                o.put("title", "Study Deck — " + (title == null ? "" : title));
                o.put("url", url == null ? "" : url);
                o.put("time", System.currentTimeMillis());
                JSONArray out = new JSONArray(); out.put(o);
                for (int i = 0; i < notes.length(); i++) out.put(notes.getJSONObject(i));
                prefs.edit().putString("sora_notes", out.toString()).apply();
                toast(a, "Deck Notes me save ho gaya");
            } catch (Exception e) { toast(a, "Save nahi ho paya"); }
        }));
    }

    /** Pehle se bane deck ko sheet me dikhao (PDF vision study ke liye). */
    public static void showDeck(Activity a, String title, String url,
                                StudyDeck deck, String provider) {
        try {
            Sheet u = sheet(a, "Study Mode", title);
            u.d.show();
            renderStudy(a, u, title, url, deck, provider);
        } catch (Exception e) { toast(a, "Study deck nahi khula"); }
    }

    // ---------- Voice Orb hands-free mode ----------
    private static class VoiceState {
        boolean closed, muted, listening, speaking, cloudRecording, usePage = true;
        SpeechRecognizer recognizer;
        SoraVoice voice;
        SoraVoiceOrbView orb;
        TextView status, subtitle, muteBtn;
        String pageText;
    }

    public static void showVoiceMode(Activity a, String pageText, Runnable onTextChat) {
        try {
            SharedPreferences prefs = a.getSharedPreferences("sora", Context.MODE_PRIVATE);
            VoiceState st = new VoiceState();
            st.pageText = pageText;
            st.voice = new SoraVoice(a);
            Dialog d = new Dialog(a);
            LinearLayout root = new LinearLayout(a);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            root.setBackgroundResource(R.drawable.bg_smoked_sheet);
            root.setPadding(dp(a, 20), dp(a, 18), dp(a, 20), dp(a, 20));

            LinearLayout header = new LinearLayout(a);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = tv(a, "Sora Voice", 19, 0xFFFFFFFF, true);
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            ImageView close = new ImageView(a);
            close.setImageResource(R.drawable.ic_close);
            close.setBackgroundResource(R.drawable.bg_glass_circle);
            close.setPadding(dp(a, 9), dp(a, 9), dp(a, 9), dp(a, 9));
            close.setOnClickListener(v -> d.dismiss());
            header.addView(close, new LinearLayout.LayoutParams(dp(a, 38), dp(a, 38)));
            root.addView(header, new LinearLayout.LayoutParams(-1, -2));

            st.orb = new SoraVoiceOrbView(a);
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(dp(a, 220), dp(a, 220));
            olp.topMargin = dp(a, 10);
            root.addView(st.orb, olp);
            st.status = tv(a, "Mic dabao aur bolo", 14, 0xFF9FE8FF, true);
            st.status.setGravity(Gravity.CENTER);
            root.addView(st.status);
            st.subtitle = tv(a, "", 15, 0xF2FFFFFF, false);
            st.subtitle.setGravity(Gravity.CENTER);
            st.subtitle.setPadding(dp(a, 6), dp(a, 10), dp(a, 6), 0);
            st.subtitle.setMinHeight(dp(a, 64));
            root.addView(st.subtitle, new LinearLayout.LayoutParams(-1, -2));

            // Toggles: page context + cloud STT
            LinearLayout toggles = new LinearLayout(a);
            toggles.setOrientation(LinearLayout.HORIZONTAL);
            toggles.setGravity(Gravity.CENTER_VERTICAL);
            toggles.setPadding(0, dp(a, 8), 0, 0);
            TextView ctxLabel = tv(a, "Use Page Context", 12.5f, 0xE6FFFFFF, false);
            toggles.addView(ctxLabel, new LinearLayout.LayoutParams(0, -2, 1f));
            Switch ctxSw = new Switch(a);
            ctxSw.setChecked(pageText != null && !pageText.trim().isEmpty());
            st.usePage = ctxSw.isChecked();
            ctxSw.setEnabled(pageText != null && !pageText.trim().isEmpty());
            ctxSw.setOnCheckedChangeListener((v, on) -> st.usePage = on);
            toggles.addView(ctxSw);
            TextView cloudLabel = tv(a, "  Cloud STT", 12.5f, 0xE6FFFFFF, false);
            toggles.addView(cloudLabel);
            Switch cloudSw = new Switch(a);
            cloudSw.setChecked(prefs.getBoolean("cloud_stt", false));
            cloudSw.setOnCheckedChangeListener((v, on) ->
                    prefs.edit().putBoolean("cloud_stt", on).apply());
            toggles.addView(cloudSw);
            root.addView(toggles, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout controls = new LinearLayout(a);
            controls.setOrientation(LinearLayout.HORIZONTAL);
            TextView micBtn = btn(a, "Bolo (Mic)", () -> toggleVoiceListen(a, st));
            TextView interruptBtn = btn(a, "Interrupt", () -> {
                st.voice.stopSpeaking();
                st.speaking = false;
                if (!st.muted) startVoiceListen(a, st);
            });
            st.muteBtn = btn(a, "Mute", () -> {
                st.muted = !st.muted;
                st.muteBtn.setText(st.muted ? "Unmute" : "Mute");
                if (st.muted) { stopVoiceListen(st); st.voice.stopSpeaking(); setVoiceStatus(st, "Mute hai", 0); }
                else startVoiceListen(a, st);
            });
            for (TextView b : new TextView[]{micBtn, interruptBtn, st.muteBtn}) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                lp.rightMargin = dp(a, 8); b.setLayoutParams(lp);
                controls.addView(b);
            }
            root.addView(controls, new LinearLayout.LayoutParams(-1, -2));
            root.addView(btn(a, "Text Chat pe jao", () -> {
                d.dismiss();
                if (onTextChat != null) onTextChat.run();
            }));

            d.setContentView(root);
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                d.getWindow().setGravity(Gravity.BOTTOM);
                d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                d.getWindow().setDimAmount(0.68f);
            }
            d.setOnDismissListener(x -> {
                st.closed = true;
                stopVoiceListen(st);
                try { if (st.recognizer != null) st.recognizer.destroy(); } catch (Exception ignored) {}
                try { st.voice.stopSpeaking(); } catch (Exception ignored) {}
                try { st.orb.setMode(0); } catch (Exception ignored) {}
            });
            d.show();
            // Mic permission graceful: bina permission text chat fallback
            if (a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 913);
                setVoiceStatus(st, "Mic permission do, phir Bolo dabao. Nahi to Text Chat use karo.", 0);
            } else {
                startVoiceListen(a, st);
            }
        } catch (Exception e) { toast(a, "Voice Mode nahi khula"); }
    }

    private static void setVoiceStatus(VoiceState st, String text, int orbMode) {
        try {
            st.status.setText(text);
            st.orb.setMode(orbMode);
        } catch (Exception ignored) {}
    }

    private static void toggleVoiceListen(Activity a, VoiceState st) {
        if (st.cloudRecording || st.listening) {
            if (st.cloudRecording) finishCloudListen(a, st);
            else stopVoiceListen(st);
            setVoiceStatus(st, "Ruk gaya — Bolo dabao", 0);
            return;
        }
        if (a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 913);
            setVoiceStatus(st, "Mic permission chahiye — allow karke dobara Bolo dabao", 0);
            return;
        }
        st.muted = false;
        if (st.muteBtn != null) st.muteBtn.setText("Mute");
        startVoiceListen(a, st);
    }

    private static void stopVoiceListen(VoiceState st) {
        st.listening = false;
        try { if (st.recognizer != null) st.recognizer.cancel(); } catch (Exception ignored) {}
        try { st.orb.setLevel(0f); } catch (Exception ignored) {}
    }

    private static void startVoiceListen(Activity a, VoiceState st) {
        if (st.closed || st.muted) return;
        SharedPreferences prefs = a.getSharedPreferences("sora", Context.MODE_PRIVATE);
        if (prefs.getBoolean("cloud_stt", false) && st.voice.cloudSttReady()) {
            try {
                st.voice.startRecording();
                st.cloudRecording = true;
                setVoiceStatus(st, "Cloud STT sun raha hai — khatam ho to Bolo dabao", 1);
                return;
            } catch (Exception e) {
                setVoiceStatus(st, "Cloud mic nahi chala, phone mic try kar raha hun", 1);
            }
        }
        if (!SpeechRecognizer.isRecognitionAvailable(a)) {
            setVoiceStatus(st, "Phone pe speech recognition nahi hai — Text Chat use karo", 0);
            return;
        }
        try {
            if (st.recognizer == null) {
                st.recognizer = SpeechRecognizer.createSpeechRecognizer(a);
                st.recognizer.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(Bundle p) {
                        setVoiceStatus(st, "Sun raha hun... bolo", 1);
                    }
                    @Override public void onBeginningOfSpeech() {}
                    @Override public void onRmsChanged(float rmsDb) {
                        float level = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
                        try { st.orb.setLevel(level); } catch (Exception ignored) {}
                    }
                    @Override public void onBufferReceived(byte[] b) {}
                    @Override public void onEndOfSpeech() {
                        st.listening = false;
                        try { st.orb.setLevel(0f); } catch (Exception ignored) {}
                    }
                    @Override public void onError(int error) {
                        st.listening = false;
                        if (st.closed || st.muted || st.speaking) return;
                        if (error == SpeechRecognizer.ERROR_NO_MATCH
                                || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            setVoiceStatus(st, "Kuch suna nahi — dobara bolo", 1);
                            new Handler(Looper.getMainLooper()).postDelayed(
                                    () -> startVoiceListen(a, st), 700);
                        } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            setVoiceStatus(st, "Mic permission nahi mili — Text Chat use karo", 0);
                        } else {
                            setVoiceStatus(st, "Mic error — Bolo dabake dobara try karo", 0);
                        }
                    }
                    @Override public void onResults(Bundle results) {
                        st.listening = false;
                        ArrayList<String> heard = results.getStringArrayList(
                                SpeechRecognizer.RESULTS_RECOGNITION);
                        if (heard == null || heard.isEmpty() || heard.get(0).trim().isEmpty()) {
                            setVoiceStatus(st, "Kuch suna nahi — dobara bolo", 1);
                            new Handler(Looper.getMainLooper()).postDelayed(
                                    () -> startVoiceListen(a, st), 700);
                            return;
                        }
                        askVoice(a, st, heard.get(0).trim());
                    }
                    @Override public void onPartialResults(Bundle partial) {
                        ArrayList<String> heard = partial.getStringArrayList(
                                SpeechRecognizer.RESULTS_RECOGNITION);
                        if (heard != null && !heard.isEmpty())
                            st.subtitle.setText(heard.get(0));
                    }
                    @Override public void onEvent(int type, Bundle p) {}
                });
            }
            android.content.Intent intent = new android.content.Intent(
                    RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            st.listening = true;
            setVoiceStatus(st, "Sun raha hun... bolo", 1);
            st.recognizer.startListening(intent);
        } catch (Exception e) {
            st.listening = false;
            setVoiceStatus(st, "Mic start nahi hua — Text Chat use karo", 0);
        }
    }

    private static void finishCloudListen(Activity a, VoiceState st) {
        st.cloudRecording = false;
        setVoiceStatus(st, "Cloud STT samajh raha hai...", 2);
        st.voice.stopAndTranscribe((text, error) -> {
            if (st.closed) return;
            if (error != null || text == null || text.trim().isEmpty()) {
                setVoiceStatus(st, error != null ? error : "Kuch suna nahi", 0);
                return;
            }
            askVoice(a, st, text.trim());
        });
    }

    private static void askVoice(Activity a, VoiceState st, String heard) {
        st.subtitle.setText("Tum: " + heard);
        setVoiceStatus(st, "Soch raha hun...", 2);
        SoraAi ai = new SoraAi(a);
        if (!ai.hasKey()) {
            st.subtitle.setText("AI key nahi dali hai. Settings > API Hub me key dalo, phir voice chalega.");
            setVoiceStatus(st, "Key chahiye", 0);
            return;
        }
        StringBuilder prompt = new StringBuilder(
            "Tum Sora voice assistant ho. Jawab 2-4 chhote natural sentences me do, "
            + "bolne layak style me, bina bullet/markdown ke. User ki language me jawab do "
            + "(Hinglish/Hindi/Odia/English jo user bole).\n\nUser: ").append(heard);
        if (st.usePage && st.pageText != null && !st.pageText.trim().isEmpty()) {
            String ctx = st.pageText.length() > 3500
                    ? st.pageText.substring(0, 3500) : st.pageText;
            prompt.append("\n\nCurrent page context:\n").append(ctx);
        }
        ai.askWithProvider(prompt.toString(), (answer, provider, error) -> {
            if (st.closed) return;
            if (error != null) {
                st.subtitle.setText(error);
                setVoiceStatus(st, "Error — dobara bolo", 0);
                return;
            }
            st.subtitle.setText(answer);
            setVoiceStatus(st, provider != null ? "Bol raha hun • " + provider : "Bol raha hun", 3);
            st.speaking = true;
            st.voice.speak(answer, (info, err) -> {
                // speak callback start pe aata hai; bolne ka time andaaz se, phir sunna resume
                int words = answer.split("\\s+").length;
                long ms = Math.max(1800, Math.min(30000, words * 420L));
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    st.speaking = false;
                    if (!st.closed && !st.muted) startVoiceListen(a, st);
                }, ms);
            });
        });
    }

    // ---------- Health & storage ----------
    public static long ramUsedMb() {
        Runtime r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory()) / (1024 * 1024);
    }
    public static String healthSummary(Context c, int liveWebViews) {
        String cold = coldStartMs >= 0 ? coldStartMs + " ms" : "measure ho raha hai";
        int rules = 0;
        try { rules = SoraAdBlocker.get(c).listSize(); } catch (Exception ignored) {}
        return "Cold start: " + cold
                + "\nApp RAM use: " + ramUsedMb() + " MB"
                + "\nLive WebViews: " + liveWebViews
                + "\nAd-blocker rules loaded: " + rules
                + "\nHeavy modules (Pulse/Studio/PDF/Wi-Fi/DevTools) lazy load hote hain — "
                + "sirf khulne pe RAM lete hain.";
    }
}
