package com.nexacode.noor;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

import java.util.Calendar;

public class NoorWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        SharedPreferences prefs = context.getSharedPreferences("noor", Context.MODE_PRIVATE);
        double lat = prefs.getFloat("lat", 30.0444f);
        double lng = prefs.getFloat("lng", 31.2357f);
        PrayerTimes.Method method = PrayerTimes.METHODS[prefs.getInt("method", 0)];
        Calendar now = Calendar.getInstance();
        double[] times = PrayerTimes.compute(now, lat, lng, method, prefs.getInt("asr", 1));
        for (int i = 0; i < 6; i++) times[i] += prefs.getInt("adj_" + i, 0);
        double nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int next = 0;
        for (int i = 0; i < 6; i++) if (times[i] > nowMin) { next = i; break; }
        Db db = new Db(context);
        int points = db.pointsOn(Db.today());
        int prayers = db.countLogs(Db.today(), "prayer");
        for (int id : ids) {
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_noor);
            views.setTextViewText(R.id.widget_next,
                    PrayerTimes.NAMES_AR[next] + "  " + PrayerTimes.format(times[next]));
            views.setTextViewText(R.id.widget_points,
                    "نقاط اليوم: " + points + "  •  الصلوات: " + prayers + " من 5");
            Intent open = new Intent(context, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.widget_root, pi);
            manager.updateAppWidget(id, views);
        }
    }
}
