package com.sora.browser;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Foreground service keeping background audio/video alive, with media controls. */
public class SoraMediaService extends Service {
    public static final String ACTION_PLAY = "com.sora.browser.MEDIA_PLAY";
    public static final String ACTION_PAUSE = "com.sora.browser.MEDIA_PAUSE";
    public static final String ACTION_STOP = "com.sora.browser.MEDIA_STOP";
    public static final String ACTION_SLEEP = "com.sora.browser.MEDIA_SLEEP";
    private final android.os.Handler sleepHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final String CHANNEL = "sora_media";
    private static volatile boolean running;
    public static boolean isRunning() { return running; }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        running = true;
        if (ACTION_STOP.equals(action)) { running = false;
            sendBroadcast(new Intent(ACTION_PAUSE).setPackage(getPackageName()));
            stopForeground(true); stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SLEEP.equals(action)) {
            // Notification se 30 minute sleep timer — aakhri 5s fade ke liye pehle volume kam ka signal
            sleepHandler.removeCallbacksAndMessages(null);
            sleepHandler.postDelayed(() -> {
                sendBroadcast(new Intent(ACTION_PAUSE).setPackage(getPackageName()));
                stopForeground(true); stopSelf();
            }, 30 * 60 * 1000L);
        }
        if (ACTION_PLAY.equals(action) || ACTION_PAUSE.equals(action)) {
            sendBroadcast(new Intent(action).setPackage(getPackageName()));
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Sora Background Play",
                    NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_sparkle)
                .setContentTitle("Sora Background Play Active")
                .setContentText("Audio/video background me chal raha hai")
                .setContentIntent(open).setOngoing(true)
                .addAction(actionButton("Play", ACTION_PLAY, 1))
                .addAction(actionButton("Pause", ACTION_PAUSE, 2))
                .addAction(actionButton("Sleep 30m", ACTION_SLEEP, 4))
                .addAction(actionButton("Stop", ACTION_STOP, 3));
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(77, b.build(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(77, b.build());
        }
        return START_STICKY;
    }

    @Override public void onDestroy() { running = false; sleepHandler.removeCallbacksAndMessages(null); super.onDestroy(); }

    private Notification.Action actionButton(String label, String action, int code) {
        Intent i = new Intent(this, SoraMediaService.class).setAction(action);
        PendingIntent pi = PendingIntent.getService(this, code, i, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, label, pi).build();
    }
}
