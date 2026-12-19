package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Sora Password Vault — saari entries ek AES-256-GCM encrypted blob me
 *  (Android Keystore key, alias sora_pass_vault). Plaintext password kabhi
 *  prefs/log/backup me nahi jata. */
public class SoraPassVault {
    public static class Entry {
        public String id, domain, username, password;
        Entry(String i, String d, String u, String p) { id = i; domain = d; username = u; password = p; }
    }

    private static final String ALIAS = "sora_pass_vault";
    private final SharedPreferences prefs;

    public SoraPassVault(Context c) { prefs = c.getSharedPreferences("sora", Context.MODE_PRIVATE); }

    public synchronized List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        try {
            String json = decrypt(prefs.getString("passvault_enc", null), prefs.getString("passvault_iv", null));
            if (json == null) return out;
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Entry(o.optString("id"), o.optString("d"), o.optString("u"), o.optString("p")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private synchronized void saveAll(List<Entry> entries) {
        try {
            JSONArray a = new JSONArray();
            for (Entry e : entries) {
                JSONObject o = new JSONObject();
                o.put("id", e.id); o.put("d", e.domain); o.put("u", e.username); o.put("p", e.password);
                a.put(o);
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            byte[] enc = cipher.doFinal(a.toString().getBytes(StandardCharsets.UTF_8));
            prefs.edit()
                .putString("passvault_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
                .putString("passvault_iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .apply();
        } catch (Exception ignored) {}
    }

    /** Save ya update (same domain+username ho to password update). */
    public synchronized Entry save(String domain, String username, String password) {
        String d = norm(domain), u = username == null ? "" : username.trim();
        List<Entry> all = list();
        for (Entry e : all) {
            if (e.domain.equals(d) && e.username.equals(u)) {
                e.password = password; saveAll(all); return e;
            }
        }
        Entry e = new Entry("v" + System.currentTimeMillis(), d, u, password);
        all.add(0, e); saveAll(all); return e;
    }

    public synchronized void update(String id, String domain, String username, String password) {
        List<Entry> all = list();
        for (Entry e : all) if (e.id.equals(id)) {
            e.domain = norm(domain); e.username = username == null ? "" : username.trim();
            if (password != null && !password.isEmpty()) e.password = password;
        }
        saveAll(all);
    }

    public synchronized void delete(String id) {
        List<Entry> all = list();
        all.removeIf(e -> e.id.equals(id));
        saveAll(all);
    }

    public synchronized List<Entry> forDomain(String domain) {
        String d = norm(domain);
        List<Entry> out = new ArrayList<>();
        for (Entry e : list()) if (e.domain.equals(d) || d.endsWith("." + e.domain)) out.add(e);
        return out;
    }

    public boolean isNever(String domain) {
        return prefs.getBoolean("vault_never_" + norm(domain), false);
    }
    public void setNever(String domain) {
        prefs.edit().putBoolean("vault_never_" + norm(domain), true).apply();
    }

    public static String norm(String domain) {
        if (domain == null) return "";
        String d = domain.trim().toLowerCase(java.util.Locale.US);
        if (d.startsWith("www.")) d = d.substring(4);
        int slash = d.indexOf('/'); if (slash > 0) d = d.substring(0, slash);
        return d;
    }

    // ---- Strong password generator ----
    public static String generate(int length, boolean upper, boolean numbers, boolean symbols) {
        String lower = "abcdefghjkmnpqrstuvwxyz";
        StringBuilder pool = new StringBuilder(lower);
        List<Character> must = new ArrayList<>();
        SecureRandom rnd = new SecureRandom();
        must.add(lower.charAt(rnd.nextInt(lower.length())));
        if (upper) { String s = "ABCDEFGHJKMNPQRSTUVWXYZ"; pool.append(s); must.add(s.charAt(rnd.nextInt(s.length()))); }
        if (numbers) { String s = "23456789"; pool.append(s); must.add(s.charAt(rnd.nextInt(s.length()))); }
        if (symbols) { String s = "!@#$%^&*()-_=+[]{}"; pool.append(s); must.add(s.charAt(rnd.nextInt(s.length()))); }
        int len = Math.max(8, Math.min(64, length));
        char[] out = new char[len];
        for (int i = 0; i < len; i++) out[i] = pool.charAt(rnd.nextInt(pool.length()));
        for (int i = 0; i < must.size() && i < len; i++) out[rnd.nextInt(len)] = must.get(i);
        return new String(out);
    }

    /** 0-4 strength score. */
    public static int strength(String p) {
        if (p == null || p.isEmpty()) return 0;
        int score = 0;
        if (p.length() >= 10) score++;
        if (p.length() >= 16) score++;
        boolean lo = false, up = false, num = false, sym = false;
        for (char c : p.toCharArray()) {
            if (Character.isLowerCase(c)) lo = true;
            else if (Character.isUpperCase(c)) up = true;
            else if (Character.isDigit(c)) num = true;
            else sym = true;
        }
        int kinds = (lo ? 1 : 0) + (up ? 1 : 0) + (num ? 1 : 0) + (sym ? 1 : 0);
        if (kinds >= 3) score++;
        if (kinds >= 4 && p.length() >= 12) score++;
        return Math.min(4, score);
    }
    public static String strengthLabel(int s) {
        return new String[]{"Bahut kamzor", "Kamzor", "Theek hai", "Strong", "Bahut strong"}[Math.max(0, Math.min(4, s))];
    }

    // ---- crypto ----
    private String decrypt(String encB64, String ivB64) {
        try {
            if (encB64 == null || ivB64 == null) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(),
                    new GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(encB64, Base64.NO_WRAP)), StandardCharsets.UTF_8);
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
}
