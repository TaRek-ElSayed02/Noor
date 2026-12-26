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
        if (title == null) title = "حان وقت الصلاة";
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        String channelId = silent ? "prayer_silent" : "prayer";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channelId,
                    silent ? "مواقيت الصلاة (صامت)" : "مواقيت الصلاة",
                    silent ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_HIGH);
            if (!silent) {
                Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                ch.setSound(sound, new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
            } else ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(context, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE);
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
    static void scheduleAll(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("noor", Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        for (int code = 100; code < 140; code++) {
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
                        "حان الآن وقت صلاة " + PrayerTimes.NAMES_AR[i], "حي على الصلاة، حي على الفلاح");
                if (before > 0) scheduleOne(context, am, date, t - before, now, 100 + day * 10 + i + 30, silent,
                        "اقترب وقت صلاة " + PrayerTimes.NAMES_AR[i], "بعد " + before + " دقيقة بإذن الله");
                if (after > 0) scheduleOne(context, am, date, t + after, now, 100 + day * 10 + i + 60, silent,
                        "هل صليت " + PrayerTimes.NAMES_AR[i] + "؟", "سجّل صلاتك في نور واطمئن");
            }
        }
    }

    private static void scheduleOne(Context context, AlarmManager am, Calendar date, double minutes,
                                    Calendar now, int code, boolean silent, String title, String body) {
        Calendar at = (Calendar) date.clone();
        at.set(Calendar.HOUR_OF_DAY, 0); at.set(Calendar.MINUTE, 0); at.set(Calendar.SECOND, 0);
        at.add(Calendar.MINUTE, (int) Math.round(minutes));
        if (at.getTimeInMillis() <= now.getTimeInMillis()) return;
        Intent intent = new Intent(context, PrayerAlarmReceiver.class);
        intent.putExtra("title", title);
        intent.putExtra("body", body);
        intent.putExtra("silent", silent);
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
