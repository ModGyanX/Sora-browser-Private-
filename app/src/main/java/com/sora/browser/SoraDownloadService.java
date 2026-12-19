package com.sora.browser;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Downloads foreground service (dataSync).
 *  Android 16+ (SDK 36): Notification.ProgressStyle live progress (reflection-guarded,
 *  crimson segment + speed/ETA text). Purane versions: standard setProgress fallback. */
public class SoraDownloadService extends Service {
    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm != null)
                nm.createNotificationChannel(new NotificationChannel("sora_dl", "Sora Downloads",
                        NotificationManager.IMPORTANCE_LOW));
            SoraDownloadEngine engine = SoraDownloadEngine.get(this);
            int active = engine.activeCount();
            int waiting = engine.waitingCount();
            SoraDownloadEngine.Item cur = null;
            for (SoraDownloadEngine.Item it : engine.items())
                if (it.status == SoraDownloadEngine.ST_ACTIVE) { cur = it; break; }

            Intent open = new Intent(this, MainActivity.class);
            open.putExtra("open_downloads", true);
            open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, 9, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "sora_dl") : new Notification.Builder(this);
            b.setSmallIcon(R.drawable.ic_download).setContentIntent(pi)
                    .setOngoing(active > 0).setOnlyAlertOnce(true);

            if (cur != null) {
                long total = cur.hls && cur.segTotal > 0 ? cur.segTotal : cur.total;
                long done = cur.hls && cur.segTotal > 0 ? cur.segDone : cur.done;
                int pct = total > 0 ? (int) Math.min(100, done * 100 / total) : -1;
                String speed = cur.speed > 0 ? fmtBytes(cur.speed) + "/s" : "";
                String eta = "";
                if (!cur.hls && cur.speed > 0 && cur.total > cur.done) {
                    long sec = (cur.total - cur.done) / Math.max(1, cur.speed);
                    eta = sec >= 60 ? (sec / 60) + " min bacha" : sec + " sec bacha";
                }
                StringBuilder text = new StringBuilder();
                if (pct >= 0) text.append(pct).append("%");
                if (!cur.hls && cur.total > 0)
                    text.append(text.length() > 0 ? " • " : "")
                            .append(fmtBytes(cur.done)).append(" / ").append(fmtBytes(cur.total));
                if (cur.hls && cur.segTotal > 0)
                    text.append(text.length() > 0 ? " • " : "")
                            .append("Segment ").append(cur.segDone).append("/").append(cur.segTotal);
                if (!speed.isEmpty()) text.append(" • ").append(speed);
                if (!eta.isEmpty()) text.append(" • ").append(eta);
                if (!cur.hls && cur.chunks > 1) text.append(" • ").append(cur.chunks).append(" chunks");
                if (active > 1) text.append(" • ").append(active).append(" downloads");
                if (waiting > 0) text.append(" • ").append(waiting).append(" Wi-Fi wait");
                b.setContentTitle(cur.name != null && !cur.name.isEmpty() ? cur.name : "Sora Download");
                b.setContentText(text.toString());
                if (!speed.isEmpty()) b.setSubText(speed + (eta.isEmpty() ? "" : " • " + eta));
                if (!applyProgressStyle(b, pct))
                    b.setProgress(100, Math.max(0, pct), pct < 0);
            } else {
                b.setContentTitle("Sora Downloads");
                b.setContentText(waiting > 0 ? waiting + " download Wi-Fi ka wait kar raha hai"
                        : active > 0 ? active + " download chal raha hai" : "Download taiyaar hai");
            }
            Notification n = b.build();
            if (Build.VERSION.SDK_INT >= 34)
                startForeground(21, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(21, n);
            if (active == 0) stopSelf();
        } catch (Exception ignored) { try { stopSelf(); } catch (Exception ignored2) {} }
        return START_NOT_STICKY;
    }

    /** Android 16 ProgressStyle — reflection se, purane device pe crash nahi.
     *  True = style lag gaya, false = caller setProgress fallback use kare. */
    private boolean applyProgressStyle(Notification.Builder b, int pct) {
        if (Build.VERSION.SDK_INT < 36) return false;
        try {
            Class<?> styleCls = Class.forName("android.app.Notification$ProgressStyle");
            Object style = styleCls.getDeclaredConstructor().newInstance();
            Class<?> segCls = Class.forName("android.app.Notification$ProgressStyle$Segment");
            Object seg = segCls.getDeclaredConstructor(int.class).newInstance(100);
            try { segCls.getMethod("setColor", int.class).invoke(seg, 0xFFF43F5E); }
            catch (Throwable ignored) {}
            List<Object> segs = new ArrayList<>();
            segs.add(seg);
            styleCls.getMethod("setProgressSegments", List.class).invoke(style, segs);
            if (pct >= 0) styleCls.getMethod("setProgress", int.class).invoke(style, pct);
            else {
                try { styleCls.getMethod("setProgressIndeterminate", boolean.class).invoke(style, true); }
                catch (Throwable ignored) {}
            }
            try { styleCls.getMethod("setStyledByProgress", boolean.class).invoke(style, true); }
            catch (Throwable ignored) {}
            Method setStyle = Notification.Builder.class.getMethod("setStyle", Notification.Style.class);
            setStyle.invoke(b, style);
            return true;
        } catch (Throwable t) { return false; }
    }

    static String fmtBytes(long v) {
        if (v < 1024) return v + " B";
        if (v < 1024 * 1024) return String.format(Locale.US, "%.0f KB", v / 1024.0);
        if (v < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", v / (1024.0 * 1024));
        return String.format(Locale.US, "%.2f GB", v / (1024.0 * 1024 * 1024));
    }
}
