package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Chrome-style profiles. Har profile ke shortcuts/bookmarks/history alag.
 *  Active profile ka data purani prefs keys (shortcuts/bookmarks/history) me rehta hai
 *  taaki baaki app bina badle chale; switch pe purana profile me save, naya load. */
public class SoraProfileManager {
    public static class Profile {
        public String id, name, avatarUri = "";
        public int style; // 0-5 vector avatar style
        public int accent;
    }
    public static final int[] ACCENTS = {0xFF22D3EE, 0xFFF43F5E, 0xFFA855F7, 0xFF22C55E, 0xFFF59E0B, 0xFF3B82F6};
    public static final String[] STYLE_NAMES = {"Cyan", "Crimson", "Violet", "Emerald", "Amber", "Blue"};

    private final SharedPreferences prefs;
    private SoraProfileManager(Context c) { prefs = c.getSharedPreferences("sora", Context.MODE_PRIVATE); }
    private static SoraProfileManager inst;
    public static synchronized SoraProfileManager get(Context c) {
        if (inst == null) inst = new SoraProfileManager(c.getApplicationContext());
        inst.ensureInit();
        return inst;
    }

    private void ensureInit() {
        if (prefs.contains("profiles_json")) return;
        try {
            JSONObject p = new JSONObject();
            p.put("id", "p1"); p.put("name", "Profile 1"); p.put("style", 0);
            p.put("avatarUri", ""); p.put("accent", ACCENTS[0]);
            // Existing data Profile 1 ka hai — kuch khoya nahi
            p.put("shortcuts", prefs.getString("shortcuts", "[]"));
            p.put("bookmarks", prefs.getString("bookmarks", "[]"));
            p.put("history", prefs.getString("history", "[]"));
            JSONArray a = new JSONArray(); a.put(p);
            prefs.edit().putString("profiles_json", a.toString()).putString("active_profile", "p1").apply();
        } catch (Exception ignored) {}
    }

    private JSONArray raw() {
        try { return new JSONArray(prefs.getString("profiles_json", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }
    private void saveRaw(JSONArray a) { prefs.edit().putString("profiles_json", a.toString()).apply(); }

    public List<Profile> list() {
        List<Profile> out = new ArrayList<>();
        JSONArray a = raw();
        for (int i = 0; i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i); Profile p = new Profile();
                p.id = o.optString("id"); p.name = o.optString("name", "Profile");
                p.style = o.optInt("style", 0) % 6; p.avatarUri = o.optString("avatarUri", "");
                p.accent = o.optInt("accent", ACCENTS[p.style]);
                out.add(p);
            } catch (Exception ignored) {}
        }
        if (out.isEmpty()) { Profile p = new Profile(); p.id = "p1"; p.name = "Profile 1"; p.accent = ACCENTS[0]; out.add(p); }
        return out;
    }
    public String activeId() { return prefs.getString("active_profile", "p1"); }
    public Profile active() {
        for (Profile p : list()) if (p.id.equals(activeId())) return p;
        return list().get(0);
    }

    /** Current prefs lists ko active profile object me band karo. */
    private void snapshotActive(JSONArray a) {
        for (int i = 0; i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i);
                if (o.optString("id").equals(activeId())) {
                    o.put("shortcuts", prefs.getString("shortcuts", "[]"));
                    o.put("bookmarks", prefs.getString("bookmarks", "[]"));
                    o.put("history", prefs.getString("history", "[]"));
                }
            } catch (Exception ignored) {}
        }
    }

    public Profile addProfile() {
        JSONArray a = raw(); snapshotActive(a);
        Profile p = new Profile();
        p.id = "p" + System.currentTimeMillis();
        p.name = "Profile " + (a.length() + 1);
        p.style = a.length() % 6; p.accent = ACCENTS[p.style];
        try {
            JSONObject o = new JSONObject();
            o.put("id", p.id); o.put("name", p.name); o.put("style", p.style);
            o.put("avatarUri", ""); o.put("accent", p.accent);
            o.put("shortcuts", "[]"); o.put("bookmarks", "[]"); o.put("history", "[]");
            a.put(o);
        } catch (Exception ignored) {}
        saveRaw(a);
        return p;
    }

    public void updateProfile(String id, String name, int style, String avatarUri) {
        JSONArray a = raw();
        for (int i = 0; i < a.length(); i++) try {
            JSONObject o = a.getJSONObject(i);
            if (o.optString("id").equals(id)) {
                if (name != null && !name.trim().isEmpty()) o.put("name", name.trim());
                o.put("style", ((style % 6) + 6) % 6);
                o.put("accent", ACCENTS[((style % 6) + 6) % 6]);
                if (avatarUri != null) o.put("avatarUri", avatarUri);
            }
        } catch (Exception ignored) {}
        saveRaw(a);
    }

    /** Switch: purana snapshot, naye ki lists prefs me. false = same profile. */
    public boolean switchTo(String id) {
        if (id == null || id.equals(activeId())) return false;
        JSONArray a = raw(); snapshotActive(a);
        for (int i = 0; i < a.length(); i++) try {
            JSONObject o = a.getJSONObject(i);
            if (o.optString("id").equals(id)) {
                prefs.edit()
                    .putString("shortcuts", o.optString("shortcuts", "[]"))
                    .putString("bookmarks", o.optString("bookmarks", "[]"))
                    .putString("history", o.optString("history", "[]"))
                    .putString("active_profile", id).apply();
                saveRaw(a);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** Delete (active ho to pehle dusre pe switch). Last profile delete nahi hota. */
    public boolean deleteProfile(String id) {
        JSONArray a = raw();
        if (a.length() <= 1) return false;
        if (id.equals(activeId())) {
            for (Profile p : list()) if (!p.id.equals(id)) { switchTo(p.id); break; }
            a = raw();
        }
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) try {
            JSONObject o = a.getJSONObject(i);
            if (!o.optString("id").equals(id)) out.put(o);
        } catch (Exception ignored) {}
        saveRaw(out);
        return true;
    }
}
