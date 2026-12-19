package com.sora.browser;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.Locale;

/** Real network-level ad/tracker blocker. HashSet O(1) host lookup, parent-domain match. */
public final class SoraAdBlocker {
    private static SoraAdBlocker instance;
    private final SharedPreferences prefs;
    private final HashSet<String> blocklist = new HashSet<>();
    private final Context appCtx;
    private volatile boolean loaded;
    // Cached state: shouldBlock() har request pe chalta hai — wahan prefs read,
    // getStringSet copy ya disk write bilkul nahi hona chahiye.
    private volatile boolean enabled;
    private volatile HashSet<String> whitelist = new HashSet<>();
    private volatile HashSet<String> customBlock = new HashSet<>(); // DevTools se user-blocked domains
    private long memBlockedCount; // guarded by this
    private long memSavedBytes;   // guarded by this
    private int unflushedBlocks;  // guarded by this

    private static final String[] DOMAINS = {
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "taboola.com",
        "outbrain.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "adnxs.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "criteo.com",
        "facebook.net",
        "analytics.google.com",
        "scorecardresearch.com",
        "mgid.com",
        "revcontent.com",
        "amazon-adsystem.com",
        "adsrvr.org",
        "adform.net",
        "smartadserver.com",
        "yieldmo.com",
        "sharethrough.com",
        "triplelift.com",
        "indexexchange.com",
        "casalemedia.com",
        "33across.com",
        "gumgum.com",
        "teads.tv",
        "spotxchange.com",
        "lkqd.net",
        "springserve.com",
        "cedato.com",
        "connatix.com",
        "primis.tech",
        "anyclip.com",
        "exco.com",
        "videoplayerhub.com",
        "adsterra.com",
        "hilltopads.net",
        "exoclick.com",
        "juicyads.com",
        "trafficjunky.net",
        "ero-advertising.com",
        "plugrush.com",
        "clickadu.com",
        "richads.com",
        "push.house",
        "adcash.com",
        "galaksion.com",
        "evadav.com",
        "mondiad.com",
        "zeropark.com",
        "rollerads.com",
        "admaven.com",
        "adskeeper.com",
        "contentabc.com",
        "zergnet.com",
        "disqusads.com",
        "lijit.com",
        "sovrn.com",
        "mediavine.com",
        "adthrive.com",
        "ezoic.net",
        "nitrocdn.com",
        "freestar.io",
        "publift.com",
        "newor.com",
        "setupad.com",
        "venatus.com",
        "assertiveyield.com",
        "optidigital.com",
        "snigel.com",
        "marfeel.com",
        "adpushup.com",
        "pubguru.com",
        "monetizemore.com",
        "adnimation.com",
        "headerlift.com",
        "insticator.com",
        "playwire.com",
        "venatusmedia.com",
        "playstream.media",
        "vi.ai",
        "unrulymedia.com",
        "brightcove.com",
        "jwplayer.com",
        "imasdk.googleapis.com",
        "fundingchoicesmessages.google.com",
        "adtrafficquality.google",
        "pagead.l.google.com",
        "partner.googleadservices.com",
        "tpc.googlesyndication.com",
        "ad.doubleclick.net",
        "static.doubleclick.net",
        "cm.g.doubleclick.net",
        "securepubads.g.doubleclick.net",
        "pubads.g.doubleclick.net",
        "googleads.g.doubleclick.net",
        "ads.google.com",
        "adwords.google.com",
        "analytics.twitter.com",
        "ads.twitter.com",
        "ads-api.twitter.com",
        "ads.linkedin.com",
        "snap.licdn.com",
        "ads.pinterest.com",
        "analytics.pinterest.com",
        "ads.reddit.com",
        "events.redditmedia.com",
        "ads.tiktok.com",
        "analytics.tiktok.com",
        "business-api.tiktok.com",
        "ads.snapchat.com",
        "tr.snapchat.com",
        "bat.bing.com",
        "ads.microsoft.com",
        "clarity.ms",
        "hotjar.com",
        "fullstory.com",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "amplitude.com",
        "heap.io",
        "loggly.com",
        "sentry.io",
        "bugsnag.com",
        "newrelic.com",
        "nr-data.net",
        "datadoghq.com",
        "mouseflow.com",
        "luckyorange.com",
        "crazyegg.com",
        "inspectlet.com",
        "smartlook.com",
        "sessioncam.com",
        "quantummetric.com",
        "contentsquare.net",
        "glassboxdigital.io",
        "decibelinsight.net",
        "medallia.com",
        "qualtrics.com",
        "surveymonkey.com",
        "typeform.com",
        "intercom.io",
        "drift.com",
        "crisp.chat",
        "tawk.to",
        "zendesk.com",
        "olark.com",
        "livechatinc.com",
        "smartsupp.com",
        "tidio.com",
        "adroll.com",
        "outbrainimg.com",
        "taboolasyndication.com",
        "trc.taboola.com",
        "cdn.taboola.com",
        "widgets.outbrain.com",
        "images.outbrain.com",
        "ampproject.org",
        "cdn.ampproject.org",
        "onesignal.com",
        "pushwoosh.com",
        "clevertap.com",
        "moengage.com",
        "webengage.com",
        "branch.io",
        "app.link",
        "adjust.com",
        "appsflyer.com",
        "kochava.com",
        "singular.net",
        "tenjin.io",
        "chartbeat.com",
        "parsely.com",
        "viafoura.com",
        "spot.im",
        "openweb.com",
        "disqus.com",
        "addthis.com",
        "sharethis.com",
        "sumo.com",
        "optinmonster.com",
        "privy.com",
        "justuno.com",
        "wisepops.com",
        "exitintent.com",
        "hellobar.com",
        "leadpages.com",
        "unbounce.com",
        "instapage.com",
        "clickfunnels.com",
        "convertkit.com",
        "mailchimp.com",
        "sendinblue.com",
        "hubspot.com",
        "marketo.com",
        "pardot.com",
        "eloqua.com",
        "salesforce.com",
        "adobedtm.com",
        "demdex.net",
        "everesttech.net",
        "omtrdc.net",
        "2o7.net",
        "hitbox.com",
        "webtrends.com",
        "coremetrics.com",
        "clicktale.net",
        "monetate.net",
        "optimizely.com",
        "vwo.com",
        "abtasty.com",
        "convert.com",
        "omniconvert.com",
        "freshmarketer.com",
        "zoho.com",
        "piwik.pro",
        "matomo.cloud",
        "plausible.io",
        "simpleanalytics.com",
        "goatcounter.com",
        "statcounter.com",
        "histats.com",
        "yandex.ru",
        "mc.yandex.ru",
        "metrika.yandex.ru",
        "top-fwz1.mail.ru",
        "counter.yadro.ru",
        "rambler.ru",
        "redtram.com",
        "directadvert.ru",
        "adriver.ru",
        "adfox.ru",
        "buzzoola.com",
        "relap.io",
        "mirtesen.ru",
        "smi2.ru",
        "mediametrics.ru",
        "news2.ru",
        "lentainform.com"
    };

    /** Main sites kabhi block nahi — shortcut/search ka main page hamesha khulega. */
    private static final String[] NEVER_BLOCK = {
        "google.com", "youtube.com", "facebook.com", "cricbuzz.com", "wikipedia.org"
    };

    private SoraAdBlocker(Context ctx) {
        appCtx = ctx.getApplicationContext();
        prefs = appCtx.getSharedPreferences("sora", Context.MODE_PRIVATE);
        // 246 entries hi hain — synchronous load instant hai. Background thread pe
        // HashSet bharte hue concurrent read undefined behaviour de sakta tha.
        for (String d : DOMAINS) {
            if (d == null) continue;
            String host = d.trim().toLowerCase(Locale.US);
            if (!host.isEmpty()) blocklist.add(host);
        }
        loadCustomHostsLocked();
        loaded = true;
        enabled = prefs.getBoolean("adblock_enabled", true);
        whitelist = new HashSet<>(prefs.getStringSet("adblock_whitelist", new HashSet<>()));
        customBlock = new HashSet<>(prefs.getStringSet("adblock_custom_block", new HashSet<>()));
        memBlockedCount = prefs.getLong("blocked_count", 0);
        memSavedBytes = prefs.getLong("saved_bytes", 0);
    }

    /** host pehle se lowercase-normalized hona chahiye (shouldBlock karta hai). */
    static boolean isNeverBlocked(String h) {
        if (h == null || h.isEmpty()) return false;
        for (String d : NEVER_BLOCK) {
            if (h.equals(d) || h.equals("www." + d)) return true;
            // google.com ke subdomains (analytics/adservice) blocklist me rehne do;
            // baaki main sites ke subdomains (m./en./music.) bhi safe hain.
            if (!d.equals("google.com") && h.endsWith("." + d)) return true;
        }
        return false;
    }

    public static synchronized SoraAdBlocker get(Context ctx) {
        if (instance == null) instance = new SoraAdBlocker(ctx);
        return instance;
    }

    /** V8 custom filter lists: filesDir/custom_hosts.txt ke hosts blocklist me merge. */
    private void loadCustomHostsLocked() {
        try {
            java.io.File f = new java.io.File(appCtx.getFilesDir(), "custom_hosts.txt");
            if (!f.exists()) return;
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
            String line; int n = 0;
            while ((line = r.readLine()) != null && n < 200000) {
                String h = line.trim().toLowerCase(Locale.US);
                if (!h.isEmpty() && !h.startsWith("#")) { blocklist.add(h); n++; }
            }
            r.close();
        } catch (Exception ignored) {}
    }
    public synchronized void reloadCustomHosts() { loadCustomHostsLocked(); }
    public int listSize() { return blocklist.size(); }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean on) {
        enabled = on;
        prefs.edit().putBoolean("adblock_enabled", on).apply();
    }

    public void refreshManualLists() {
        try {
            whitelist = new HashSet<>(prefs.getStringSet("adblock_whitelist", new HashSet<>()));
            customBlock = new HashSet<>(prefs.getStringSet("adblock_custom_block", new HashSet<>()));
        } catch (Exception ignored) {}
    }
    public boolean isWhitelisted(String host) {
        if (host == null) return false;
        return whitelist.contains(host.toLowerCase(Locale.US));
    }
    public void setWhitelisted(String host, boolean allow) {
        if (host == null) return;
        HashSet<String> s = new HashSet<>(whitelist);
        if (allow) s.add(host.toLowerCase(Locale.US)); else s.remove(host.toLowerCase(Locale.US));
        whitelist = s;
        prefs.edit().putStringSet("adblock_whitelist", s).apply();
    }

    public boolean isCustomBlocked(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);
        while (!h.isEmpty()) {
            if (customBlock.contains(h)) return true;
            int dot = h.indexOf('.'); if (dot < 0) return false;
            h = h.substring(dot + 1);
        }
        return false;
    }
    public void setCustomBlocked(String host, boolean block) {
        if (host == null) return;
        HashSet<String> s = new HashSet<>(customBlock);
        if (block) s.add(host.toLowerCase(Locale.US)); else s.remove(host.toLowerCase(Locale.US));
        customBlock = s;
        prefs.edit().putStringSet("adblock_custom_block", s).apply();
    }

    /** Strict exact-host ya ".domain" suffix match — loose contains() kabhi nahi.
     *  O(labels) HashSet lookups, koi regex/IO nahi. h lowercase-normalized hai. */
    private boolean hostMatches(String h) {
        while (!h.isEmpty()) {
            if (blocklist.contains(h)) return true;
            int dot = h.indexOf('.');
            if (dot < 0) return false;
            h = h.substring(dot + 1);
        }
        return false;
    }
    private static String normalizeHost(String host) {
        // Uri.getHost() aam taur pe lowercase deta hai — uppercase ho tabhi allocate karo
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c >= 'A' && c <= 'Z') return host.toLowerCase(Locale.US);
        }
        return host;
    }

    /** True if request host is ad/tracker and page not whitelisted. First-party never blocked. */
    public boolean shouldBlock(String requestHost, String pageHost) {
        if (!loaded || !enabled || requestHost == null || requestHost.isEmpty()) return false;
        String rh = normalizeHost(requestHost);
        if (whitelist.contains(rh)) return false; // DevTools whitelist (request domain)
        if (isCustomBlocked(rh)) return true;     // DevTools user-blocked domain
        if (isNeverBlocked(rh)) return false;
        if (pageHost != null && !pageHost.isEmpty()) {
            String ph = normalizeHost(pageHost);
            if (rh.equals(ph) || rh.endsWith("." + ph) || ph.endsWith("." + rh)) return false;
            if (whitelist.contains(ph)) return false;
        }
        return hostMatches(rh);
    }

    /** In-memory counter; prefs write har 25 blocks pe batch hota hai
     *  (pehle har blocked request pe editor+apply chalta tha). */
    public synchronized void recordBlocked() {
        memBlockedCount++;
        memSavedBytes += 35L * 1024L;
        if (++unflushedBlocks >= 25) flushStatsLocked();
    }
    public synchronized void flushStats() { if (unflushedBlocks > 0) flushStatsLocked(); }
    private void flushStatsLocked() {
        unflushedBlocks = 0;
        prefs.edit().putLong("blocked_count", memBlockedCount)
                .putLong("saved_bytes", memSavedBytes).apply();
    }
    public synchronized long blockedCount() { return memBlockedCount; }
    public synchronized long savedBytes() { return memSavedBytes; }
}
