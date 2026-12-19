package com.sora.browser;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.text.InputType;
import android.view.*;
import android.view.animation.OvershootInterpolator;
import android.widget.*;

import java.util.List;

/** Settings -> API Hub. iOS Liquid Glass, collapsible sections, spring entrance,
 *  haptics har tap/toggle pe. Keys masked, eye toggle, Save & Test real feedback.
 *  Defensive: har action try/catch — hub kabhi crash nahi karega. */
public class SoraApiHub {
    private final Activity act;
    private final SharedPreferences prefs;
    private final SoraApiVault vault;
    private TextView summary;

    public SoraApiHub(Activity a) {
        act = a;
        prefs = a.getSharedPreferences("sora", Context.MODE_PRIVATE);
        vault = new SoraApiVault(a);
    }
    private int dp(int v) { return Math.round(v * act.getResources().getDisplayMetrics().density); }
    private void haptic(View v) {
        try { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
    }
    private void press(View v) {
        v.setOnTouchListener((view, e) -> {
            try {
                if (e.getAction() == MotionEvent.ACTION_DOWN)
                    view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start();
                else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                    view.animate().scaleX(1f).scaleY(1f).setDuration(220)
                            .setInterpolator(new OvershootInterpolator(2.4f)).start();
            } catch (Exception ignored) {}
            return false;
        });
    }

    public void show() {
        try { showInternal(); }
        catch (Exception e) { toast("API Hub khul nahi paya — dobara try karo"); }
    }

    private void showInternal() {
        Dialog d = new Dialog(act);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_ai_sheet);
        root.setPadding(dp(18), dp(16), dp(18), dp(20));

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("API Hub", 21, 0xFFFFFFFF, true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView close = new ImageView(act);
        close.setImageResource(R.drawable.ic_close);
        close.setBackgroundResource(R.drawable.bg_glass_circle);
        close.setPadding(dp(9), dp(9), dp(9), dp(9));
        close.setOnClickListener(v -> { haptic(v); d.dismiss(); });
        press(close);
        head.addView(close, new LinearLayout.LayoutParams(dp(38), dp(38)));
        root.addView(head);

        TextView sub = text("Keys sirf is phone me AES-256 encrypted rahti hain. Chat me kabhi mat bhejo. "
                + "Jo provider fail hoga, agla apne aap chalega (fallback).", 12.5f, 0xB3FFFFFF, false);
        sub.setPadding(0, dp(6), 0, dp(12));
        root.addView(sub);

        summary = text("", 13, 0xFFFFFFFF, true);
        summary.setGravity(Gravity.CENTER);
        summary.setBackgroundResource(R.drawable.bg_privacy_pill);
        summary.setPadding(dp(14), dp(11), dp(14), dp(11)); summary.setLineSpacing(0, 1.25f);
        root.addView(summary);
        refreshSummary();

        // Global toggles
        root.addView(toggleRow("Default Search: Sora Engine",
                "Off = Classic Google", prefs.getBoolean("sora_engine", true),
                on -> { prefs.edit().putBoolean("sora_engine", on).apply(); refreshSummary(); }));
        root.addView(toggleRow("Cloud Voice Search (STT)",
                "Off = phone voice (fast). On = Deepgram/AssemblyAI/... endpoint chahiye",
                prefs.getBoolean("cloud_stt", false),
                on -> prefs.edit().putBoolean("cloud_stt", on).apply()));
        root.addView(toggleRow("Smart History & Bookmark Search (Experimental)",
                "Voyage embeddings — default OFF, zero extra load",
                prefs.getBoolean("smart_history", false),
                on -> prefs.edit().putBoolean("smart_history", on).apply()));

        TextView reset = pill("Reset All Cooldowns");
        reset.setOnClickListener(v -> {
            haptic(v); SoraApiVault.resetAllCooldowns();
            toast("Cooldowns reset ho gaye"); d.dismiss(); show();
        });
        root.addView(reset);

        addSection(root, "AI Providers (12)", SoraApiVault.CAT_AI, true);
        addSection(root, "Web Search (4) + Zero-Key Fallbacks", SoraApiVault.CAT_SEARCH, true);
        TextView fb = text("Zero-key fallback hamesha ON: DuckDuckGo results, phir Open in Google. "
                + "AI answer na ho to web results phir bhi aayenge.", 12, 0x99FFFFFF, false);
        fb.setPadding(dp(4), dp(8), dp(4), 0);
        root.addView(fb);
        addSection(root, "Voice / Translate / Embeddings (9)", SoraApiVault.CAT_VOICE, false);
        addSection(root, "Stored Studio Keys (11) — Ready for Future Tools", SoraApiVault.CAT_STUDIO, false);

        ScrollView scroll = new ScrollView(act);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scroll.addView(root);
        d.setContentView(scroll);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            d.getWindow().setGravity(Gravity.BOTTOM);
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            d.getWindow().setDimAmount(0.68f);
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        // iOS spring entrance
        root.setTranslationY(dp(90)); root.setAlpha(0f);
        d.show();
        root.animate().translationY(0f).alpha(1f).setDuration(460)
                .setInterpolator(new OvershootInterpolator(1.15f)).start();
    }

    private void refreshSummary() {
        try {
            int ai = vault.readyCount(SoraApiVault.CAT_AI);
            int search = vault.readyCount(SoraApiVault.CAT_SEARCH);
            int voice = vault.savedCount(SoraApiVault.CAT_VOICE);
            int studio = vault.savedCount(SoraApiVault.CAT_STUDIO);
            summary.setText("AI: " + ai + " ready  •  Search: " + search + " ready  •  Voice/Tools: "
                    + (voice + studio) + " saved  •  Fallback: ON");
        } catch (Exception ignored) {}
    }

    private interface ToggleCb { void on(boolean on); }
    private View toggleRow(String label, String sub, boolean initial, ToggleCb cb) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_search_card);
        row.setPadding(dp(16), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10); row.setLayoutParams(lp);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(label, 14.5f, 0xFFFFFFFF, true));
        col.addView(text(sub, 11.5f, 0x99FFFFFF, false));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(act);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, on) -> { haptic(b); try { cb.on(on); } catch (Exception ignored) {} });
        row.addView(sw);
        return row;
    }

    private void addSection(LinearLayout root, String name, int cat, boolean expanded) {
        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(20), dp(4), dp(6));
        TextView t = text(name, 16, 0xFFFFFFFF, true);
        header.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView chev = text(expanded ? "▾" : "▸", 16, 0xB3FFFFFF, true);
        header.addView(chev);
        root.addView(header);

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(expanded ? View.VISIBLE : View.GONE);
        List<SoraApiVault.Provider> list = SoraApiVault.byCat(cat);
        for (int i = 0; i < list.size(); i++) {
            View card = providerCard(list.get(i));
            body.addView(card);
            if (expanded) { // stagger spring entrance
                card.setAlpha(0f); card.setTranslationY(dp(26));
                card.animate().alpha(1f).translationY(0f).setStartDelay(60L + i * 45L)
                        .setDuration(380).setInterpolator(new OvershootInterpolator(1.2f)).start();
            }
        }
        root.addView(body);
        header.setOnClickListener(v -> {
            haptic(v);
            boolean open = body.getVisibility() != View.VISIBLE;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            chev.setText(open ? "▾" : "▸");
            if (open) {
                body.setAlpha(0f); body.setTranslationY(dp(14));
                body.animate().alpha(1f).translationY(0f).setDuration(320)
                        .setInterpolator(new OvershootInterpolator(1.1f)).start();
            }
        });
        press(header);
    }

    private View providerCard(SoraApiVault.Provider p) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_search_card);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10); card.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = text("●", 13, dotColor(p.id), true);
        head.addView(dot);
        TextView name = text(p.name, 15.5f, 0xFFFFFFFF, true);
        name.setPadding(dp(8), 0, dp(8), 0);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView status = text(vault.statusOf(p.id), 10.5f, 0xD9FFFFFF, true);
        status.setSingleLine(true);
        status.setBackgroundResource(R.drawable.bg_privacy_pill);
        status.setPadding(dp(9), dp(4), dp(9), dp(4));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-2, -2);
        stLp.rightMargin = dp(4); status.setLayoutParams(stLp);
        head.addView(status);
        Switch sw = new Switch(act);
        sw.setChecked(vault.isEnabled(p.id));
        sw.setOnCheckedChangeListener((b, on) -> {
            haptic(b);
            try { vault.setEnabled(p.id, on); status.setText(vault.statusOf(p.id)); dot.setTextColor(dotColor(p.id)); refreshSummary(); }
            catch (Exception ignored) {}
        });
        head.addView(sw);
        card.addView(head);

        TextView idTv = text(p.id + (p.hint.isEmpty() ? "" : "  •  " + p.hint), 11, 0x80FFFFFF, false);
        idTv.setPadding(0, dp(5), 0, dp(10)); idTv.setLineSpacing(0, 1.15f);
        card.addView(idTv);

        card.addView(fieldLabel("API KEY"));
        // Key field + eye
        LinearLayout keyRow = new LinearLayout(act);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText keyIn = input(vault.hasKey(p.id) ? "Saved hai — badalne ke liye nayi key dalo" : "API key paste karo");
        keyIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyRow.addView(keyIn, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView eye = pill("Show");
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(-2, dp(48));
        eyeLp.leftMargin = dp(8); eye.setLayoutParams(eyeLp);
        eye.setOnClickListener(v -> {
            haptic(v);
            boolean showing = (keyIn.getInputType() & InputType.TYPE_TEXT_VARIATION_PASSWORD) == 0;
            if (showing) {
                keyIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                eye.setText("Show");
            } else {
                if (keyIn.getText().toString().isEmpty() && vault.hasKey(p.id)) {
                    String k = vault.readKey(p.id);
                    if (k != null) keyIn.setText(k);
                }
                keyIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                eye.setText("Hide");
            }
            keyIn.setSelection(keyIn.getText().length());
        });
        keyRow.addView(eye);
        card.addView(keyRow);

        EditText modelIn = null, epIn = null;
        if (p.cat != SoraApiVault.CAT_STUDIO && !"CLOUDFLARE_ACCOUNT_ID".equals(p.id)) {
            if (p.cat == SoraApiVault.CAT_AI || "VOYAGE_AI_KEY".equals(p.id) || "ELEVENLABS_API_KEY".equals(p.id)) {
                card.addView(fieldLabel("MODEL"));
                modelIn = input("Model naam");
                modelIn.setText(vault.model(p.id));
                modelIn.setSelection(0);
                card.addView(modelIn);
            }
            card.addView(fieldLabel("ENDPOINT"));
            epIn = input("Endpoint URL (blank = skip)");
            epIn.setText(vault.endpoint(p.id));
            epIn.setSelection(0);
            // Lamba URL cut na ho — 2 line me wrap, chhota saaf font
            epIn.setSingleLine(false);
            epIn.setMaxLines(2);
            epIn.setTextSize(12f);
            epIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            card.addView(epIn);
        }
        final EditText fModel = modelIn, fEp = epIn;

        TextView feedback = text("", 12.5f, 0xFF9FE8B0, true);
        feedback.setPadding(dp(2), dp(10), dp(2), 0); feedback.setLineSpacing(0, 1.2f);
        feedback.setVisibility(View.GONE);
        card.addView(feedback);

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(-1, -2);
        brLp.topMargin = dp(4); btnRow.setLayoutParams(brLp);
        TextView saveTest = pill(p.cat == SoraApiVault.CAT_STUDIO ? "Save" : "Save & Test");
        saveTest.setOnClickListener(v -> {
            haptic(v);
            try {
                String k = keyIn.getText().toString().trim();
                if (!k.isEmpty() && k.length() < 6 && !"CLOUDFLARE_ACCOUNT_ID".equals(p.id)) {
                    showFeedback(feedback, "Key chhoti lag rahi hai", false); return;
                }
                if (!k.isEmpty()) vault.saveKey(p.id, k);
                if (fModel != null) vault.setModel(p.id, fModel.getText().toString());
                if (fEp != null) vault.setEndpoint(p.id, fEp.getText().toString());
                status.setText(vault.statusOf(p.id)); dot.setTextColor(dotColor(p.id));
                refreshSummary();
                if (p.cat == SoraApiVault.CAT_STUDIO || "CLOUDFLARE_ACCOUNT_ID".equals(p.id)) {
                    showFeedback(feedback, vault.hasKey(p.id) ? "Saved" : "Empty", vault.hasKey(p.id));
                    return;
                }
                showFeedback(feedback, "Testing...", true);
                testProvider(p, fb -> {
                    showFeedback(feedback, fb, fb.startsWith("OK"));
                    status.setText(vault.statusOf(p.id)); dot.setTextColor(dotColor(p.id));
                    refreshSummary();
                });
            } catch (Exception e) { showFeedback(feedback, "Save fail — dobara try karo", false); }
        });
        btnRow.addView(saveTest);
        if (vault.hasKey(p.id)) {
            TextView clear = pill("Clear");
            clear.setOnClickListener(v -> {
                haptic(v);
                try {
                    vault.clearKey(p.id); keyIn.setText("");
                    status.setText(vault.statusOf(p.id)); dot.setTextColor(dotColor(p.id));
                    showFeedback(feedback, "Key hata di", true); refreshSummary();
                } catch (Exception ignored) {}
            });
            btnRow.addView(clear);
        }
        card.addView(btnRow);
        return card;
    }

    private interface Fb { void on(String s); }
    private void testProvider(SoraApiVault.Provider p, Fb fb) {
        try {
            if (p.cat == SoraApiVault.CAT_AI) new SoraAiRouter(act).test(p.id, fb::on);
            else if (p.cat == SoraApiVault.CAT_SEARCH) new SoraSearchRouter(act).test(p.id, fb::on);
            else if ("DEEPL_API_KEY".equals(p.id))
                new SoraVoice(act).translate("Hello", "Hindi",
                        (t, e) -> fb.on(e != null ? e : "OK • DeepL chal raha hai"));
            else if ("VOYAGE_AI_KEY".equals(p.id))
                new SoraVoice(act).embed(java.util.Collections.singletonList("test"),
                        (vec, e) -> fb.on(e != null ? e : "OK • Embeddings chal rahe hain"));
            else if (!vault.hasKey(p.id)) fb.on("No Key");
            else if (vault.endpoint(p.id).isEmpty()) fb.on("Endpoint Needed");
            else fb.on("Saved • endpoint set hai, asal use pe test hoga");
        } catch (Exception e) { fb.on("Test fail — dobara try karo"); }
    }

    private int dotColor(String id) {
        String s = vault.statusOf(id);
        if (s.startsWith("Active")) return 0xFF34D399;
        if (s.startsWith("Cooldown")) return 0xFFFBBF24;
        if (s.startsWith("Error")) return 0xFFFF5A5A;
        if (s.startsWith("Saved")) return 0xFF60A5FA;
        return 0xFF8A8A93;
    }
    private void showFeedback(TextView tv, String msg, boolean ok) {
        tv.setText(msg);
        tv.setTextColor(ok ? 0xFF9FE8B0 : 0xFFFF9D9D);
        tv.setVisibility(View.VISIBLE);
        tv.setAlpha(0f); tv.animate().alpha(1f).setDuration(220).start();
    }
    private TextView text(String s, float size, int color, boolean bold) {
        TextView tv = new TextView(act);
        tv.setText(s); tv.setTextSize(size); tv.setTextColor(color);
        if (bold) tv.setTypeface(null, Typeface.BOLD);
        return tv;
    }
    private EditText input(String hint) {
        EditText e = new EditText(act);
        e.setHint(hint); e.setTextColor(0xFFFFFFFF); e.setHintTextColor(0x80FFFFFF);
        e.setBackgroundResource(R.drawable.bg_input);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setTextSize(13.5f); e.setSingleLine(true);
        e.setMinHeight(dp(48));
        e.setGravity(Gravity.CENTER_VERTICAL);
        return e;
    }
    private TextView fieldLabel(String s) {
        TextView tv = text(s, 10, 0x8CFFFFFF, true);
        tv.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12); lp.bottomMargin = dp(6); lp.leftMargin = dp(2);
        tv.setLayoutParams(lp);
        return tv;
    }
    private TextView pill(String s) {
        TextView tv = text(s, 13, 0xFFFFFFFF, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundResource(R.drawable.bg_glass_pill_button);
        tv.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(8); lp.topMargin = dp(10);
        tv.setLayoutParams(lp);
        press(tv);
        return tv;
    }
    private void toast(String m) { try { Toast.makeText(act, m, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {} }
}
