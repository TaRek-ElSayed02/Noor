package com.nexacode.noor;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import java.util.Calendar;

public class PrayerAlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String title = intent.getStringExtra("title");
        String body = intent.getStringExtra("body");
        boolean silent = intent.getBooleanExtra("silent", false);
        int prayer = intent.getIntExtra("prayer", -1);
        String kind = intent.getStringExtra("kind");
        boolean adhkar = intent.getBooleanExtra("adhkar", false);
        if (adhkar) silent = false;
        // Prayer time with the adhan switched on: play the chosen sound in a foreground service.
        if ("time".equals(kind) && prayer >= 0) {
            String uri = AdhanService.soundFor(context, prayer);
            // Respect the phone's silent/vibrate mode unless the user turned that off.
            if (uri != null && uri.length() > 0) {
                SharedPreferences p0 = context.getSharedPreferences("noor", Context.MODE_PRIVATE);
                if (p0.getBoolean("adhan_respect_silent", true)) {
                    android.media.AudioManager am0 =
                            (android.media.AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                    if (am0 != null && am0.getRingerMode() != android.media.AudioManager.RINGER_MODE_NORMAL) {
                        uri = null;
                    }
                }
            }
            if (uri != null && uri.length() > 0) {
                try {
                    Intent play = new Intent(context, AdhanService.class);
                    play.putExtra("uri", uri);
                    play.putExtra("title", title);
                    if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(play);
                    else context.startService(play);
                } catch (Throwable ignored) { }
            }
        }
        if (title == null) title = "حان وقت الصلاة";
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        SharedPreferences prefs = context.getSharedPreferences("noor", Context.MODE_PRIVATE);
        String choice = prefs.getString("adhkar_sound", "chime");
        boolean softChime = !"default".equals(choice);
        String channelId = adhkar ? ("adhkar_" + choice) : (silent ? "prayer_silent" : "prayer");
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channelId,
                    adhkar ? ("تذكير الأذكار (" + PrayerScheduler.adhkarToneName(choice) + ")")
                            : (silent ? "مواقيت الصلاة (صامت)" : "مواقيت الصلاة"),
                    silent ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_HIGH);
            if (!silent) {
                Uri sound = adhkar && softChime
                        ? Uri.parse("android.resource://" + context.getPackageName() + "/" + PrayerScheduler.adhkarToneRes(choice))
                        : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(adhkar ? AudioAttributes.USAGE_NOTIFICATION_EVENT : AudioAttributes.USAGE_NOTIFICATION)
                        .build();
                ch.setSound(sound, attrs);
                if (adhkar) ch.setVibrationPattern(new long[]{0, 180, 120, 180});
            } else ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (adhkar) {
            // Each reminder carries its own section, so the tap lands on the right page.
            String section = "أذكار الصباح";
            if (title != null && title.contains("المساء")) section = "أذكار المساء";
            else if (title != null && title.contains("النوم")) section = "أذكار النوم";
            open.putExtra("open_adhkar", section);
        }
        int reqCode = adhkar ? ("adhkar_" + title).hashCode() : 0;
        PendingIntent pi = PendingIntent.getActivity(context, reqCode, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        android.app.Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new android.app.Notification.Builder(context, channelId)
                : new android.app.Notification.Builder(context);
        android.app.Notification n = builder
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(body == null ? "حي على الصلاة، حي على الفلاح" : body)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try { nm.notify((int) (System.currentTimeMillis() % 100000), n); } catch (SecurityException ignored) {}
        PrayerScheduler.scheduleAll(context);
    }
}

class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        PrayerScheduler.scheduleAll(context);
    }
}

class PrayerScheduler {
    static int adhkarToneRes(String choice) {
        if ("chime2".equals(choice)) return R.raw.adhkar_chime_2;
        if ("chime3".equals(choice)) return R.raw.adhkar_chime_3;
        if ("chime4".equals(choice)) return R.raw.adhkar_chime_4;
        return R.raw.adhkar_chime;
    }

    static String adhkarToneName(String choice) {
        if ("chime2".equals(choice)) return "نغمة الجرس الهادئ";
        if ("chime3".equals(choice)) return "نغمة الصعود";
        if ("chime4".equals(choice)) return "نغمة الطرق المزدوج";
        if ("default".equals(choice)) return "نغمة إشعارات الموبايل";
        return "نغمة نور الهادئة";
    }

    static void scheduleAll(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("noor", Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        for (int code = 100; code < 240; code++) {
            Intent intent = new Intent(context, PrayerAlarmReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(context, code, intent,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (pi != null) { am.cancel(pi); pi.cancel(); }
        }
        double lat = prefs.getFloat("lat", 30.0444f);
        double lng = prefs.getFloat("lng", 31.2357f);
        PrayerTimes.Method method = PrayerTimes.METHODS[prefs.getInt("method", 0)];
        int asr = prefs.getInt("asr", 1);
        int before = prefs.getInt("notify_before", 0);
        int after = prefs.getInt("notify_after", 0);
        boolean silent = true; // written notifications only, no sound (owner request)
        Calendar now = Calendar.getInstance();
        int[] tracked = {0, 2, 3, 4, 5};
        for (int day = 0; day < 3; day++) {
            Calendar date = (Calendar) now.clone();
            date.add(Calendar.DAY_OF_MONTH, day);
            double[] times = PrayerTimes.compute(date, lat, lng, method, asr);
            for (int i : tracked) {
                if (!prefs.getBoolean("notify_" + i, prefs.getBoolean("notify", true))) continue;
                double t = times[i] + prefs.getInt("adj_" + i, 0);
                scheduleOne(context, am, date, t, now, 100 + day * 10 + i, silent,
                        "حان الآن وقت صلاة " + PrayerTimes.NAMES_AR[i], "حي على الصلاة، حي على الفلاح",
                        i, "time", false);
                if (before > 0) scheduleOne(context, am, date, t - before, now, 100 + day * 10 + i + 30, silent,
                        "اقترب وقت صلاة " + PrayerTimes.NAMES_AR[i], "بعد " + before + " دقيقة بإذن الله",
                        i, "before", false);
                if (after > 0) scheduleOne(context, am, date, t + after, now, 100 + day * 10 + i + 60, silent,
                        "هل صليت " + PrayerTimes.NAMES_AR[i] + "؟", "سجّل صلاتك في نور واطمئن",
                        i, "after", false);
            }
        }
        scheduleAdhkar(context, am, prefs, now);
    }

    /** Morning, evening and sleep reminders, each at the minute the user set, with a sound. */
    private static void scheduleAdhkar(Context context, AlarmManager am, SharedPreferences prefs, Calendar now) {
        if (!prefs.getBoolean("adhkar_remind", true)) return;
        String[][] defs = {
                {"adhkar_t_morning", "5:00", "أذكار الصباح", "ابدأ يومك بذكر الله — افتح نور"},
                {"adhkar_t_evening", "17:00", "أذكار المساء", "حان وقت أذكار المساء"},
                {"adhkar_t_sleep", "21:00", "أذكار النوم", "أذكار النوم قبل أن تنام"},
        };
        for (int k = 0; k < defs.length; k++) {
            int mins = parseTime(prefs.getString(defs[k][0], defs[k][1]), 300 + k * 360);
            for (int day = 0; day < 3; day++) {
                Calendar date = (Calendar) now.clone();
                date.add(Calendar.DAY_OF_MONTH, day);
                scheduleOne(context, am, date, mins, now, 200 + day * 10 + k, false,
                        defs[k][2], defs[k][3], -1, "adhkar", true);
            }
        }
    }

    static int parseTime(String hhmm, int def) {
        try {
            String[] p = hhmm.split(":");
            int h = Integer.parseInt(p[0].trim()), m = Integer.parseInt(p[1].trim());
            return Math.max(0, Math.min(1439, h * 60 + m));
        } catch (Exception e) { return def; }
    }

    private static void scheduleOne(Context context, AlarmManager am, Calendar date, double minutes,
                                    Calendar now, int code, boolean silent, String title, String body) {
        scheduleOne(context, am, date, minutes, now, code, silent, title, body, -1, "time", false);
    }

    private static void scheduleOne(Context context, AlarmManager am, Calendar date, double minutes,
                                    Calendar now, int code, boolean silent, String title, String body,
                                    int prayer, String kind, boolean adhkar) {
        Calendar at = (Calendar) date.clone();
        at.set(Calendar.HOUR_OF_DAY, 0); at.set(Calendar.MINUTE, 0); at.set(Calendar.SECOND, 0);
        at.add(Calendar.MINUTE, (int) Math.round(minutes));
        if (at.getTimeInMillis() <= now.getTimeInMillis()) return;
        Intent intent = new Intent(context, PrayerAlarmReceiver.class);
        intent.putExtra("title", title);
        intent.putExtra("body", body);
        intent.putExtra("silent", silent);
        intent.putExtra("prayer", prayer);
        intent.putExtra("kind", kind);
        intent.putExtra("adhkar", adhkar);
        PendingIntent pi = PendingIntent.getBroadcast(context, code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (Build.VERSION.SDK_INT >= 31 && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi);
            }
        } catch (Exception ignored) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi); }
            catch (Exception ignored2) {}
        }
    }
}
