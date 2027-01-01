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
import java.util.LinkedHashSet;
import java.util.Set;

public class PrayerAlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String title = intent.getStringExtra("title");
        String body = intent.getStringExtra("body");
        boolean silent = intent.getBooleanExtra("silent", false);
        int prayer = intent.getIntExtra("prayer", -1);
        String kind = intent.getStringExtra("kind");
        boolean adhkar = intent.getBooleanExtra("adhkar", false);
        if (adhkar) silent = false;
        if (title == null) title = "حان وقت الصلاة";
        // Prayer time: the adhan goes through the real service path. When it cannot start, the
        // user gets a notification that says why instead of silence.
        if ("time".equals(kind) && prayer >= 0) {
            String why = AdhanService.startFor(context, prayer, title);
            if (why != null) {
                String name = (prayer >= 0 && prayer < PrayerTimes.NAMES_AR.length)
                        ? PrayerTimes.NAMES_AR[prayer] : "الصلاة";
                AdhanService.postProblem(context, "الأذان مش هيشتغل — " + name, why,
                        AdhanService.soundFor(context, prayer));
            }
        }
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
    /** How many days of alarms are kept ready, so a phone left alone still gets its adhan. */
    static final int DAYS_AHEAD = 7;
    /** The alarm request codes currently set, so the next re-arm cancels exactly those. */
    static final String CODE_KEY = "alarm_codes";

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
        cancelPrevious(context, am, prefs);
        Set<Integer> codes = new LinkedHashSet<>();
        double lat = prefs.getFloat("lat", 30.0444f);
        double lng = prefs.getFloat("lng", 31.2357f);
        PrayerTimes.Method method = PrayerTimes.METHODS[prefs.getInt("method", 0)];
        int asr = prefs.getInt("asr", 1);
        int before = prefs.getInt("notify_before", 0);
        int after = prefs.getInt("notify_after", 0);
        boolean silent = true; // written notifications only: the adhan is the sound (owner request)
        Calendar now = Calendar.getInstance();
        int[] tracked = {0, 2, 3, 4, 5};
        for (int day = 0; day < DAYS_AHEAD; day++) {
            Calendar date = (Calendar) now.clone();
            date.add(Calendar.DAY_OF_MONTH, day);
            double[] times = PrayerTimes.compute(date, lat, lng, method, asr);
            for (int i : tracked) {
                if (!prefs.getBoolean("notify_" + i, prefs.getBoolean("notify", true))) continue;
                double t = times[i] + prefs.getInt("adj_" + i, 0);
                if (scheduleOne(context, am, date, t, now, 1000 + day * 10 + i, silent,
                        "حان الآن وقت صلاة " + PrayerTimes.NAMES_AR[i], "حي على الصلاة، حي على الفلاح",
                        i, "time", false)) codes.add(1000 + day * 10 + i);
                if (before > 0 && scheduleOne(context, am, date, t - before, now, 2000 + day * 10 + i, silent,
                        "اقترب وقت صلاة " + PrayerTimes.NAMES_AR[i], "بعد " + before + " دقيقة بإذن الله",
                        i, "before", false)) codes.add(2000 + day * 10 + i);
                if (after > 0 && scheduleOne(context, am, date, t + after, now, 3000 + day * 10 + i, silent,
                        "هل صليت " + PrayerTimes.NAMES_AR[i] + "؟", "سجّل صلاتك في نور واطمئن",
                        i, "after", false)) codes.add(3000 + day * 10 + i);
            }
        }
        scheduleAdhkar(context, am, prefs, now, codes);
        StringBuilder sb = new StringBuilder();
        for (Integer c : codes) { if (sb.length() > 0) sb.append(','); sb.append(c); }
        prefs.edit().putString(CODE_KEY, sb.toString()).apply();
    }

    /** Cancels exactly the alarms this app set last time, so nothing is left behind. */
    private static void cancelPrevious(Context context, AlarmManager am, SharedPreferences prefs) {
        String old = prefs.getString(CODE_KEY, "");
        if (old == null || old.length() == 0) {
            // Builds before 9.7 used the fixed 100..239 range; clear it once.
            for (int code = 100; code < 240; code++) cancelOne(context, am, code);
            return;
        }
        for (String s : old.split(",")) {
            try { cancelOne(context, am, Integer.parseInt(s.trim())); } catch (Exception ignored) { }
        }
    }

    private static void cancelOne(Context context, AlarmManager am, int code) {
        Intent intent = new Intent(context, PrayerAlarmReceiver.class);
        PendingIntent pi = PendingIntent.getBroadcast(context, code, intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pi != null) {
            try { am.cancel(pi); } catch (Throwable ignored) { }
            pi.cancel();
        }
    }

    /** Morning, evening and sleep reminders, each at the minute the user set, with a sound. */
    private static void scheduleAdhkar(Context context, AlarmManager am, SharedPreferences prefs,
                                       Calendar now, Set<Integer> codes) {
        if (!prefs.getBoolean("adhkar_remind", true)) return;
        String[][] defs = {
                {"adhkar_t_morning", "5:00", "أذكار الصباح", "ابدأ يومك بذكر الله — افتح نور"},
                {"adhkar_t_evening", "17:00", "أذكار المساء", "حان وقت أذكار المساء"},
                {"adhkar_t_sleep", "21:00", "أذكار النوم", "أذكار النوم قبل أن تنام"},
        };
        for (int k = 0; k < defs.length; k++) {
            int mins = parseTime(prefs.getString(defs[k][0], defs[k][1]), defs[k][1]);
            for (int day = 0; day < DAYS_AHEAD; day++) {
                Calendar date = (Calendar) now.clone();
                date.add(Calendar.DAY_OF_MONTH, day);
                int code = 4000 + day * 10 + k;
                if (scheduleOne(context, am, date, mins, now, code, false,
                        defs[k][2], defs[k][3], -1, "adhkar", true)) codes.add(code);
            }
        }
    }

    static int parseTime(String hhmm, String defHhmm) {
        return parseTime(hhmm, parseTime(defHhmm, 0));
    }

    static int parseTime(String hhmm, int def) {
        try {
            String[] p = hhmm.split(":");
            int h = Integer.parseInt(p[0].trim()), m = Integer.parseInt(p[1].trim());
            return Math.max(0, Math.min(1439, h * 60 + m));
        } catch (Exception e) { return def; }
    }

    /** True when the system will accept exact alarms from this app right now. */
    static boolean canExact(AlarmManager am) {
        if (Build.VERSION.SDK_INT >= 31) {
            try { return am.canScheduleExactAlarms(); } catch (Throwable t) { return false; }
        }
        return true;
    }

    private static boolean scheduleOne(Context context, AlarmManager am, Calendar date, double minutes,
                                       Calendar now, int code, boolean silent, String title, String body,
                                       int prayer, String kind, boolean adhkar) {
        Calendar at = (Calendar) date.clone();
        at.set(Calendar.HOUR_OF_DAY, 0); at.set(Calendar.MINUTE, 0);
        at.set(Calendar.SECOND, 0); at.set(Calendar.MILLISECOND, 0);
        at.add(Calendar.MINUTE, (int) Math.round(minutes));
        if (at.getTimeInMillis() <= now.getTimeInMillis()) return false;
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
            if (canExact(am)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi);
            } else {
                // Without the exact-alarm permission this may land up to an hour late, and the
                // adhan service cannot start from the background; the receiver says so.
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi);
            }
            return true;
        } catch (Throwable t) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi); return true; }
            catch (Throwable ignored) { return false; }
        }
    }
}
