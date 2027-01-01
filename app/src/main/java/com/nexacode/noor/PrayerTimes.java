package com.nexacode.noor;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Offline prayer-time calculation (solar position, PrayTimes-style).
 * No network, no API key: pure astronomy on the device.
 */
public class PrayerTimes {
    public static class Method {
        public final String nameAr;
        public final double fajrAngle;
        public final double ishaAngle;      // degrees, or minutes after Maghrib when ishaMinutes > 0
        public final int ishaMinutes;
        public Method(String nameAr, double fajrAngle, double ishaAngle, int ishaMinutes) {
            this.nameAr = nameAr; this.fajrAngle = fajrAngle; this.ishaAngle = ishaAngle; this.ishaMinutes = ishaMinutes;
        }
    }

    public static final Method[] METHODS = {
        new Method("الهيئة المصرية العامة للمساحة", 19.5, 17.5, 0),
        new Method("رابطة العالم الإسلامي", 18.0, 17.0, 0),
        new Method("أم القرى (مكة المكرمة)", 18.5, 0, 90),
        new Method("جامعة كراتشي", 18.0, 18.0, 0),
        new Method("أمريكا الشمالية ISNA", 15.0, 15.0, 0),
        new Method("الشؤون الدينية التركية", 18.0, 17.0, 0),
    };

    public static final String[] NAMES_AR = {"الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء"};

    /** Returns 6 times as minutes from midnight: Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha. */
    public static double[] compute(Calendar date, double lat, double lng, Method method, int asrFactor) {
        double tz = TimeZone.getDefault().getOffset(date.getTimeInMillis()) / 3600000.0;
        double jd = julian(date.get(Calendar.YEAR), date.get(Calendar.MONTH) + 1, date.get(Calendar.DAY_OF_MONTH))
                - lng / (15.0 * 24.0);
        double[] times = new double[6];
        // initial guesses (hours)
        double[] guess = {5, 6, 12, 15, 18, 19};
        for (int i = 0; i < 6; i++) times[i] = guess[i];
        for (int iter = 0; iter < 2; iter++) {
            times[0] = sunAngleTime(jd, -method.fajrAngle, times[0], lat, false);
            times[1] = sunAngleTime(jd, -0.833, times[1], lat, false);
            times[2] = midDay(jd, times[2]);
            times[3] = asrTime(jd, asrFactor, times[3], lat);
            times[4] = sunAngleTime(jd, -0.833, times[4], lat, true);
            times[5] = method.ishaMinutes > 0
                    ? times[4] + method.ishaMinutes / 60.0
                    : sunAngleTime(jd, -method.ishaAngle, times[5], lat, true);
        }
        for (int i = 0; i < 6; i++) {
            times[i] = fixHour(times[i] + tz - lng / 15.0);
        }
        if (method.ishaMinutes > 0) times[5] = fixHour(times[4] + method.ishaMinutes / 60.0);
        double[] minutes = new double[6];
        for (int i = 0; i < 6; i++) minutes[i] = times[i] * 60.0;
        return minutes;
    }

    public static String format(double minutes) {
        long total = Math.round(minutes);
        long h = ((total / 60) % 24 + 24) % 24;
        long m = ((total % 60) + 60) % 60;
        String suffix = h < 12 ? "ص" : "م";
        long h12 = h % 12; if (h12 == 0) h12 = 12;
        // LRI…PDI keeps "12:50" from being reordered by the Arabic right-to-left context.
        return "\u2066" + h12 + ":" + String.format("%02d", m) + "\u2069 " + suffix;
    }

    /** Qibla bearing in degrees from true north. */
    public static double qiblaBearing(double lat, double lng) {
        double kaabaLat = Math.toRadians(21.4225);
        double kaabaLng = Math.toRadians(39.8262);
        double phi = Math.toRadians(lat);
        double dLng = kaabaLng - Math.toRadians(lng);
        double y = Math.sin(dLng);
        double x = Math.cos(phi) * Math.tan(kaabaLat) - Math.sin(phi) * Math.cos(dLng);
        double bearing = Math.toDegrees(Math.atan2(y, x));
        return (bearing + 360) % 360;
    }

    // --- solar math ---
    private static double julian(int y, int m, int d) {
        if (m <= 2) { y -= 1; m += 12; }
        int a = y / 100;
        int b = 2 - a + a / 4;
        return Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + d + b - 1524.5;
    }
    private static double fixAngle(double a) { a = a % 360; return a < 0 ? a + 360 : a; }
    private static double fixHour(double h) { h = h % 24; return h < 0 ? h + 24 : h; }
    private static double dtr(double d) { return Math.toRadians(d); }
    private static double rtd(double r) { return Math.toDegrees(r); }

    /** returns {declination degrees, equation of time hours} */
    private static double[] sunPosition(double jd) {
        double d = jd - 2451545.0;
        double g = fixAngle(357.529 + 0.98560028 * d);
        double q = fixAngle(280.459 + 0.98564736 * d);
        double l = fixAngle(q + 1.915 * Math.sin(dtr(g)) + 0.020 * Math.sin(dtr(2 * g)));
        double e = 23.439 - 0.00000036 * d;
        double ra = fixHour(rtd(Math.atan2(Math.cos(dtr(e)) * Math.sin(dtr(l)), Math.cos(dtr(l)))) / 15.0);
        double decl = rtd(Math.asin(Math.sin(dtr(e)) * Math.sin(dtr(l))));
        double eqt = q / 15.0 - ra;
        return new double[]{decl, eqt};
    }
    private static double midDay(double jd, double t) {
        return fixHour(12 - sunPosition(jd + t / 24.0)[1]);
    }
    private static double sunAngleTime(double jd, double angle, double t, double lat, boolean evening) {
        double[] sp = sunPosition(jd + t / 24.0);
        double decl = sp[0];
        double noon = midDay(jd, t);
        double cosH = (Math.sin(dtr(angle)) - Math.sin(dtr(decl)) * Math.sin(dtr(lat)))
                / (Math.cos(dtr(decl)) * Math.cos(dtr(lat)));
        cosH = Math.max(-1, Math.min(1, cosH));
        double h = rtd(Math.acos(cosH)) / 15.0;
        return noon + (evening ? h : -h);
    }
    private static double asrTime(double jd, int factor, double t, double lat) {
        double decl = sunPosition(jd + t / 24.0)[0];
        double angle = rtd(Math.atan(1.0 / (factor + Math.tan(dtr(Math.abs(lat - decl))))));
        return sunAngleTime(jd, angle, t, lat, true);
    }
}
