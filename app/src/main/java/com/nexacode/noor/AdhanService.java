package com.nexacode.noor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Plays the adhan the user chose, in the background, with a notification that can stop it.
 * Everything is local: a bundled sound, a system sound, or a file he picked from the phone.
 * No network, no server.
 */
public class AdhanService extends Service {
    static final String CHANNEL = "adhan_play";
    static final int NOTIF_ID = 7711;
    static final String ACTION_STOP = "com.nexacode.noor.STOP_ADHAN";

    MediaPlayer player;
    PowerManager.WakeLock wake;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopEverything();
            return START_NOT_STICKY;
        }
        String uriStr = intent == null ? null : intent.getStringExtra("uri");
        String title = intent == null ? null : intent.getStringExtra("title");
        if (title == null) title = "الأذان";
        startForeground(NOTIF_ID, buildNotification(title));
        if (uriStr == null || uriStr.length() == 0) {
            // No sound configured: the notification stays, nothing is played.
            return START_NOT_STICKY;
        }
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            if (uriStr.startsWith("asset:")) {
                android.content.res.AssetFileDescriptor afd =
                        getAssets().openFd(uriStr.substring("asset:".length()));
                player.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                afd.close();
            } else {
                player.setDataSource(this, Uri.parse(uriStr));
            }
            player.setOnCompletionListener(mp -> stopEverything());
            player.setOnErrorListener((mp, what, extra) -> { stopEverything(); return true; });
            player.prepare();
            player.start();
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "noor:adhan");
                wake.setReferenceCounted(false);
                wake.acquire(15 * 60 * 1000L);
            }
        } catch (Throwable t) {
            stopEverything();
        }
        return START_NOT_STICKY;
    }

    private Notification buildNotification(String title) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "الأذان", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null);           // the sound is the adhan itself, not the channel
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, AdhanService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText("حي على الصلاة، حي على الفلاح")
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(null, "إيقاف الأذان", stopPi).build())
                .setOngoing(true)
                .build();
    }

    void stopEverything() {
        try { if (player != null) { player.stop(); player.release(); } } catch (Throwable ignored) { }
        player = null;
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Throwable ignored) { }
        wake = null;
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (Throwable ignored) { }
        stopSelf();
    }

    @Override public void onDestroy() {
        try { if (player != null) { player.release(); player = null; } } catch (Throwable ignored) { }
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Throwable ignored) { }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    /** The sound to play for one prayer index (0 Fajr .. 5 Isha), or null when sound is off. */
    static String soundFor(Context ctx, int prayerIndex) {
        SharedPreferences p = ctx.getSharedPreferences("noor", Context.MODE_PRIVATE);
        if (!p.getBoolean("adhan_on", false)) return null;
        if (prayerIndex < 0 || prayerIndex > 5) return null;
        if (!p.getBoolean("adhan_prayer_" + prayerIndex, true)) return null;
        String key = prayerIndex == 0 ? "adhan_uri_fajr" : "adhan_uri";
        return p.getString(key, null);
    }
}
