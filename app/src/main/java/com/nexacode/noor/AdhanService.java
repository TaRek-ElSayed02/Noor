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
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Plays the adhan the user chose, in the background, with a notification that can stop it.
 * Everything is local: a bundled sound, a system sound, or a file he picked from the phone.
 * No network, no server.
 *
 * This class is also the single place that decides whether an adhan can sound at all, so the
 * alarm receiver, the in-app test button and the permissions screen all agree and all say the
 * same reason when the answer is no.
 */
public class AdhanService extends Service {
    static final String CHANNEL = "adhan_play";
    static final String CHANNEL_PROBLEM = "adhan_problem";
    static final int NOTIF_ID = 7711;
    static final int NOTIF_PROBLEM = 7712;
    static final String ACTION_STOP = "com.nexacode.noor.STOP_ADHAN";
    /** The recording bundled in the app, used until the user picks something else. */
    static final String DEFAULT_ASSET = "asset:adhan/azan_full.mp3";
    /** Last attempt line shown on the adhan and permissions screens. */
    static final String LAST_KEY = "adhan_last";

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
            player.setOnErrorListener((mp, what, extra) -> {
                record(this, "الملف اتوقف أثناء التشغيل");
                postProblem(this, "تعذّر إكمال صوت الأذان",
                        "الملف المختار مش مقروء للتطبيق. افتح «صوت الأذان» واختار صوت تاني أو «الأذان المدمج في التطبيق».",
                        null);
                stopEverything();
                return true;
            });
            player.prepare();
            player.start();
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "noor:adhan");
                wake.setReferenceCounted(false);
                wake.acquire(15 * 60 * 1000L);
            }
        } catch (Throwable t) {
            record(this, "الملف مش مقروء");
            postProblem(this, "تعذّر تشغيل صوت الأذان",
                    "الملف المختار مش مقروء للتطبيق. افتح «صوت الأذان» واختار صوت تاني أو «الأذان المدمج في التطبيق».",
                    null);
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

    // ---------- one source of truth for "will the adhan sound?" ----------

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("noor", Context.MODE_PRIVATE);
    }

    /** True when the adhan is switched on. On unless the user turned it off. */
    static boolean adhanOn(Context ctx) {
        return prefs(ctx).getBoolean("adhan_on", true);
    }

    /**
     * The sound that will actually play for one prayer (0 Fajr .. 5 Isha), or for all prayers
     * when prayerIndex is negative. Null means "nothing to play", either because the user chose
     * "no sound" or because the prayer's sound is switched off.
     */
    static String soundFor(Context ctx, int prayerIndex) {
        SharedPreferences p = prefs(ctx);
        if (prayerIndex >= 0 && prayerIndex <= 5) {
            if (!p.getBoolean("adhan_prayer_" + prayerIndex, true)) return null;
            String own = p.getString("adhan_uri_" + prayerIndex, null);
            if (own != null) return own.length() == 0 ? null : own;   // explicit choice wins, empty = no sound
            if (prayerIndex == 0) {
                // Fajr keeps its own voice when he set one, and otherwise follows the default.
                String f = p.getString("adhan_uri_fajr", null);
                if (f != null) return f.length() == 0 ? null : f;
            }
        }
        String v = p.getString("adhan_uri", null);
        if (v == null) return DEFAULT_ASSET;      // never chosen: the recording bundled in the app
        return v.length() == 0 ? null : v;        // explicitly "no sound"
    }

    /**
     * Why the adhan will not sound, in plain Arabic, or null when it will.
     * prayerIndex below zero checks the general settings instead of one prayer.
     */
    static String whyNoAdhan(Context ctx, int prayerIndex) {
        SharedPreferences p = prefs(ctx);
        String name = (prayerIndex >= 0 && prayerIndex <= 5) ? PrayerTimes.NAMES_AR[prayerIndex] : "";
        if (!p.getBoolean("adhan_on", true))
            return "الأذان مقفول من شاشة «صوت الأذان». اضغط «تشغيل الأذان».";
        if (prayerIndex >= 0 && !p.getBoolean("adhan_prayer_" + prayerIndex, true))
            return "صوت صلاة " + name + " مقفول من شاشة «صوت الأذان».";
        if (soundFor(ctx, prayerIndex) == null)
            return (name.length() > 0 ? "مفيش صوت متحدد لصلاة " + name : "مفيش صوت متحدد للأذان")
                    + ". افتح «صوت الأذان» واختار صوت.";
        if (p.getBoolean("adhan_respect_silent", true)) {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL)
                return "الموبايل على الوضع الصامت أو الاهتزاز، والأذان بيحترم الوضع ده فبيسكت. "
                        + "شيل «احترام الوضع الصامت» من شاشة «صوت الأذان»، أو خلّي صوت الموبايل شغال.";
        }
        AudioManager am2 = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am2 != null && am2.getStreamVolume(AudioManager.STREAM_ALARM) == 0)
            return "صوت المنبه (Alarm) في الموبايل على صفر، فالأذان مش هيتسمع. ارفع صوت المنبه من أزرار الصوت.";
        return null;
    }

    /**
     * Starts playback through the real foreground-service path.
     * Returns null when it started, or the reason it did not, in plain Arabic.
     */
    static String startFor(Context ctx, int prayerIndex, String title) {
        String why = whyNoAdhan(ctx, prayerIndex);
        if (why != null) {
            record(ctx, "مفيش صوت — " + why);
            return why;
        }
        String uri = soundFor(ctx, prayerIndex);
        try {
            Intent play = new Intent(ctx, AdhanService.class);
            play.putExtra("uri", uri);
            play.putExtra("title", title);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(play);
            else ctx.startService(play);
            record(ctx, "بدأ التشغيل");
            return null;
        } catch (Throwable t) {
            // Android 12+ blocks a foreground service start from the background unless the alarm
            // that woke us was exact. Say so instead of failing in silence.
            String m = "أندرويد منع التطبيق يشغّل الصوت وهو في الخلفية. "
                    + "اسمح بالمنبهات الدقيقة من شاشة الصلاحيات، وشيل تحسين البطارية عن نور.";
            record(ctx, "أندرويد منع التشغيل — " + t.getClass().getSimpleName());
            return m;
        }
    }

    /** Keeps the last attempt so the app can show what really happened. */
    static void record(Context ctx, String text) {
        try {
            String t = new SimpleDateFormat("d/M HH:mm", Locale.US).format(new Date());
            if (text != null && text.length() > 110) text = text.substring(0, 110) + "…";
            prefs(ctx).edit().putString(LAST_KEY, t + " — " + text).apply();
        } catch (Throwable ignored) { }
    }

    /** A notification that says why the adhan did not sound, with a one-tap play button. */
    static void postProblem(Context ctx, String title, String reason, String uri) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_PROBLEM, "مشاكل الأذان",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setShowBadge(true);
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(ctx, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            open.putExtra("open_adhan", true);
            PendingIntent pi = PendingIntent.getActivity(ctx, NOTIF_PROBLEM, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CHANNEL_PROBLEM)
                    : new Notification.Builder(ctx);
            b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle(title)
                    .setContentText(reason)
                    .setStyle(new Notification.BigTextStyle().bigText(reason))
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            if (uri != null && uri.length() > 0) {
                Intent play = new Intent(ctx, AdhanService.class);
                play.putExtra("uri", uri);
                play.putExtra("title", title);
                PendingIntent playPi = Build.VERSION.SDK_INT >= 26
                        ? PendingIntent.getForegroundService(ctx, NOTIF_PROBLEM + 1, play,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
                        : PendingIntent.getService(ctx, NOTIF_PROBLEM + 1, play,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                b.addAction(new Notification.Action.Builder(null, "شغّل الأذان دلوقتي", playPi).build());
            }
            nm.notify(NOTIF_PROBLEM, b.build());
        } catch (Throwable ignored) { }
    }
}
