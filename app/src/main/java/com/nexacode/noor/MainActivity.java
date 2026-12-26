package com.nexacode.noor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.icu.util.IslamicCalendar;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Vibrator;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * نور — رفيق عبادة يومي: مواقيت، متابعة عبادات، نوافل، نقاط وإنجازات،
 * قرآن وأذكار، إحصائيات وحصاد يوم. أوفلاين بالكامل، بلا إنترنت وبلا حسابات.
 */
public class MainActivity extends Activity {
    int GREEN, GREEN2, GOLD, BG, CARD, INK, MUTED;
    SharedPreferences prefs;
    Db db;
    FrameLayout content;
    LinearLayout nav;
    Handler handler = new Handler();
    Runnable ticker;
    SensorManager sensorManager;
    SensorEventListener compassListener;
    final Map<String, int[]> adhkarProgress = new HashMap<>();
    List<List<String>> quran; // surah -> ayahs
    int currentTab = 0;

    static final String[] PRAYER_KEYS = {"fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"};
    static final int[] TRACKED = {0, 2, 3, 4, 5};

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("noor", MODE_PRIVATE);
        db = new Db(this);
        applyPalette();
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(GREEN);
        root.addView(nav, new LinearLayout.LayoutParams(-1, dp(72)));
        setContentView(root);
        String[] tabs = {"🕌\nالرئيسية", "✅\nعباداتي", "🌙\nنوافلي", "📖\nالقرآن", "✨\nالمزيد"};
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(tabs[i]); b.setTextSize(13);
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setOnClickListener(v -> showTab(idx));
            nav.addView(b, new LinearLayout.LayoutParams(0, -1, 1));
        }
        showTab(0);
        PrayerScheduler.scheduleAll(this);
        checkAchievements(false);
    }

    void applyPalette() {
        boolean dark = prefs.getBoolean("dark", true);
        GREEN = Color.parseColor(dark ? "#042019" : "#07332A");
        GREEN2 = Color.parseColor(dark ? "#2E9E74" : "#0E5C46");
        GOLD = Color.parseColor("#D4AF37");
        BG = Color.parseColor(dark ? "#06231B" : "#F7F2E7");
        CARD = Color.parseColor(dark ? "#0C3B2E" : "#FFFFFF");
        INK = Color.parseColor(dark ? "#F6F0E2" : "#1C2A24");
        MUTED = Color.parseColor(dark ? "#A8BEB2" : "#6B7A70");
    }

    @Override protected void onDestroy() { super.onDestroy(); stopTicker(); stopCompass(); }
    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    double lat() { return prefs.getFloat("lat", 30.0444f); }
    double lng() { return prefs.getFloat("lng", 31.2357f); }
    String city() { return prefs.getString("city", "القاهرة"); }
    PrayerTimes.Method method() { return PrayerTimes.METHODS[prefs.getInt("method", 0)]; }
    int asrFactor() { return prefs.getInt("asr", 1); }
    int pts(String key, int def) { return prefs.getInt("pts_" + key, def); }

    double[] timesFor(Calendar date) {
        double[] t = PrayerTimes.compute(date, lat(), lng(), method(), asrFactor());
        for (int i = 0; i < 6; i++) t[i] += prefs.getInt("adj_" + i, 0);
        return t;
    }

    void stopTicker() { if (ticker != null) handler.removeCallbacks(ticker); ticker = null; }
    void stopCompass() {
        if (sensorManager != null && compassListener != null) sensorManager.unregisterListener(compassListener);
        compassListener = null;
    }
    void setPage(View v) {
        stopTicker(); stopCompass(); content.removeAllViews(); content.addView(v);
        v.setAlpha(0f); v.setTranslationY(dp(14));
        v.animate().alpha(1f).translationY(0f).setDuration(220).start();
    }
    String wirdUnit() {
        String[] units = {"صفحة", "آية", "جزء", "دقيقة"};
        return units[Math.max(0, Math.min(3, prefs.getInt("quran_unit", 0)))];
    }

    void showTab(int idx) {
        currentTab = idx;
        for (int i = 0; i < nav.getChildCount(); i++) {
            Button b = (Button) nav.getChildAt(i);
            b.setTextColor(i == idx ? GOLD : Color.WHITE);
            b.setTypeface(null, i == idx ? Typeface.BOLD : Typeface.NORMAL);
        }
        switch (idx) {
            case 0: setPage(homeView()); break;
            case 1: setPage(trackerView()); break;
            case 2: setPage(nawafilView()); break;
            case 3: setPage(quranHomeView()); break;
            default: setPage(moreView()); break;
        }
    }
    void refresh() { showTab(currentTab); }

    // ---------- UI helpers ----------
    TextView tv(String text, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        t.setLineSpacing(0, 1.3f);
        return t;
    }
    GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius));
        return d;
    }
    GradientDrawable gradient(int from, int to, int radius) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        d.setCornerRadius(dp(radius));
        return d;
    }
    LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = rounded(CARD, 24);
        cardBg.setStroke(dp(1), Color.argb(90, 212, 175, 55));
        c.setBackground(cardBg);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(16), dp(8), dp(16), dp(8));
        c.setLayoutParams(lp);
        c.setElevation(dp(4));
        return c;
    }
    ScrollView scroll(LinearLayout inner) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.addView(inner);
        return s;
    }
    LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, dp(8), 0, dp(16));
        return l;
    }
    LinearLayout header(String title, String subtitle) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable hg = gradient(GREEN, GREEN2, 0);
        hg.setCornerRadii(new float[]{0,0,0,0,dp(28),dp(28),dp(28),dp(28)});
        h.setBackground(hg);
        h.setPadding(dp(20), dp(22), dp(20), dp(24));
        h.addView(tv(title, 27, Color.WHITE, true));
        if (subtitle != null) h.addView(tv(subtitle, 13, Color.parseColor("#D8E6DC"), false));
        return h;
    }
    LinearLayout pageWithHeader(String title, String subtitle) {
        LinearLayout page = column();
        page.setPadding(0, 0, 0, dp(16));
        page.addView(header(title, subtitle));
        return page;
    }
    Button primaryBtn(String text) {
        Button b = new Button(this);
        b.setText(text); b.setTextColor(Color.parseColor("#042019"));
        b.setTypeface(null, Typeface.BOLD);
        b.setBackground(gradient(Color.parseColor("#E8C766"), GOLD, 16));
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        return b;
    }
    Button ghostBtn(String text) {
        Button b = new Button(this);
        b.setText(text); b.setTextColor(prefs.getBoolean("dark", true) ? Color.parseColor("#F0D68C") : GREEN2);
        b.setBackground(rounded(Color.parseColor(prefs.getBoolean("dark", true) ? "#124534" : "#EAF1E2"), 16));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        return b;
    }
    void vibrate(long ms) {
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null) v.vibrate(ms);
    }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    String hijriDate() {
        try {
            IslamicCalendar ic = new IslamicCalendar();
            String[] months = {"محرم","صفر","ربيع الأول","ربيع الآخر","جمادى الأولى","جمادى الآخرة","رجب","شعبان","رمضان","شوال","ذو القعدة","ذو الحجة"};
            return ic.get(Calendar.DAY_OF_MONTH) + " " + months[ic.get(Calendar.MONTH)] + " " + ic.get(Calendar.YEAR) + " هـ";
        } catch (Exception e) { return ""; }
    }
    String gregDate() {
        String[] days = {"الأحد","الاثنين","الثلاثاء","الأربعاء","الخميس","الجمعة","السبت"};
        Calendar c = Calendar.getInstance();
        return days[c.get(Calendar.DAY_OF_WEEK) - 1] + " " + c.get(Calendar.DAY_OF_MONTH) + "/" + (c.get(Calendar.MONTH) + 1) + "/" + c.get(Calendar.YEAR);
    }

    // ---------- points & achievements ----------
    String levelName() {
        int total = db.totalPoints();
        String name = (String) Content.LEVELS[0][1];
        for (Object[] l : Content.LEVELS) if (total >= (Integer) l[0]) name = (String) l[1];
        return name;
    }
    void checkAchievements(boolean announce) {
        String today = Db.today();
        Map<String, Boolean> cond = new HashMap<>();
        cond.put("first_step", db.totalPoints() > 0);
        cond.put("full_day", db.countLogs(today, "prayer") >= 5);
        cond.put("prayer_keeper", db.daysWithPrayers(5) >= 7);
        cond.put("quran_reader", db.totalLogCount("quran_pages") >= 100);
        cond.put("adhkar_keeper", countAdhkarDays() >= 7);
        cond.put("wird_owner", countWirdDays() >= 7);
        cond.put("nafl_lover", db.totalLogCount("nafl") >= 100);
        cond.put("week_commit", countActiveDays() >= 7);
        cond.put("points_1000", db.totalPoints() >= 1000);
        for (String[] a : Content.ACHIEVEMENTS) {
            if (Boolean.TRUE.equals(cond.get(a[0])) && db.unlock(a[0]) && announce) {
                toast("🏆 إنجاز جديد: " + a[1]);
                vibrate(150);
            }
        }
    }
    int countAdhkarDays() {
        Cursor c = db.getReadableDatabase().rawQuery(
            "SELECT COUNT(*) FROM (SELECT date FROM logs WHERE type='adhkar' AND count>0 GROUP BY date HAVING COUNT(*)>=2)", null);
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }
    int countWirdDays() {
        Cursor c = db.getReadableDatabase().rawQuery(
            "SELECT COUNT(DISTINCT date) FROM points_tx WHERE activity='quran_goal'", null);
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }
    int countActiveDays() {
        Cursor c = db.getReadableDatabase().rawQuery("SELECT COUNT(DISTINCT date) FROM points_tx", null);
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }
    void afterWorship(String msg) {
        vibrate(40);
        if (msg != null) toast(msg);
        checkAchievements(true);
    }

    // ---------- home dashboard ----------
    View homeView() {
        LinearLayout page = pageWithHeader("نُور", gregDate() + "  •  " + hijriDate() + "  •  " + city());
        LinearLayout body = column(); page.addView(body);
        String today = Db.today();

        LinearLayout welcome = card();
        welcome.addView(tv("السلام عليكم ورحمة الله", 17, GREEN2, true));
        welcome.addView(tv("«وَقُل رَّبِّ زِدْنِي عِلْمًا» — يوم جديد وفرصة جديدة للقرب من الله.", 13, MUTED, false));
        body.addView(welcome);

        LinearLayout nextCard = card();
        GradientDrawable heroBg = gradient(Color.parseColor("#10694E"), Color.parseColor("#07332A"), 24);
        heroBg.setCornerRadii(new float[]{dp(120),dp(120),dp(120),dp(120),dp(24),dp(24),dp(24),dp(24)});
        heroBg.setStroke(dp(1), GOLD);
        nextCard.setBackground(heroBg);
        nextCard.setPadding(dp(24), dp(34), dp(24), dp(24));
        nextCard.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView nextName = tv("", 28, Color.WHITE, true);
        TextView nextIn = tv("", 15, GOLD, true);
        nextCard.addView(tv("الصلاة القادمة", 12, Color.parseColor("#D8E6DC"), false));
        nextCard.addView(nextName); nextCard.addView(nextIn);
        body.addView(nextCard);

        // progress + points + level
        LinearLayout prog = card();
        prog.setOrientation(LinearLayout.HORIZONTAL);
        prog.setGravity(Gravity.CENTER_VERTICAL);
        float ratio = dayProgressRatio(today);
        RingView ring = new RingView(this, ratio, Math.round(ratio * 100) + "%");
        prog.addView(ring, new LinearLayout.LayoutParams(dp(96), dp(96)));
        LinearLayout progText = new LinearLayout(this);
        progText.setOrientation(LinearLayout.VERTICAL);
        progText.setPadding(dp(14), 0, 0, 0);
        progText.addView(tv("إنجاز اليوم", 14, MUTED, false));
        progText.addView(tv(db.pointsOn(today) + " نقطة اليوم", 20, GREEN2, true));
        progText.addView(tv("المستوى: " + levelName() + "  •  الإجمالي: " + db.totalPoints(), 13, MUTED, false));
        String lastAch = db.lastAchievement();
        if (lastAch != null) {
            for (String[] a : Content.ACHIEVEMENTS)
                if (a[0].equals(lastAch)) progText.addView(tv("آخر إنجاز: 🏆 " + a[1], 13, GOLD, true));
        }
        prog.addView(progText, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(prog);

        // prayers today
        LinearLayout timesCard = card();
        timesCard.addView(tv("صلوات اليوم", 15, GREEN2, true));
        double[] times = timesFor(Calendar.getInstance());
        for (int i : TRACKED) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(5), 0, dp(5));
            boolean done = db.getLog(today, "prayer", PRAYER_KEYS[i]) > 0;
            TextView name = tv((done ? "✓ " : "○ ") + PrayerTimes.NAMES_AR[i], 16, done ? GREEN2 : INK, done);
            TextView time = tv(PrayerTimes.format(times[i]), 14, MUTED, false);
            time.setGravity(Gravity.END);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(time, new LinearLayout.LayoutParams(0, -2, 1));
            final int idx = i;
            row.setOnClickListener(v -> { togglePrayer(idx); refresh(); });
            timesCard.addView(row);
        }
        timesCard.addView(tv("الشروق " + PrayerTimes.format(times[1]) + "  •  اضغط على الصلاة لتسجيلها  •  " + method().nameAr, 11, MUTED, false));
        body.addView(timesCard);

        // summary chips card
        LinearLayout summary = card();
        summary.addView(tv("ملخص عباداتك اليوم", 15, GREEN2, true));
        int goal = prefs.getInt("quran_goal", 10);
        int pages = db.getLog(today, "quran_pages", "pages");
        summary.addView(tv("📖 الورد القرآني: " + pages + " / " + goal + " " + wirdUnit() + "" + (pages >= goal ? " ✓" : ""), 14, INK, false));
        summary.addView(tv("🌅 أذكار الصباح: " + (db.getLog(today, "adhkar", "morning") > 0 ? "مكتملة ✓" : "لم تكتمل بعد"), 14, INK, false));
        summary.addView(tv("🌇 أذكار المساء: " + (db.getLog(today, "adhkar", "evening") > 0 ? "مكتملة ✓" : "لم تكتمل بعد"), 14, INK, false));
        summary.addView(tv("🕌 ركعات النوافل: " + db.sumLogs(today, "nafl") + " ركعة", 14, INK, false));
        body.addView(summary);

        // quick actions
        LinearLayout quick = card();
        quick.addView(tv("إجراءات سريعة", 15, GREEN2, true));
        LinearLayout qrow1 = new LinearLayout(this); qrow1.setOrientation(LinearLayout.HORIZONTAL);
        Button b1 = ghostBtn("عباداتي"); b1.setOnClickListener(v -> showTab(1));
        Button b2 = ghostBtn("الأذكار"); b2.setOnClickListener(v -> setPage(adhkarListView()));
        Button b3 = ghostBtn("المسبحة"); b3.setOnClickListener(v -> setPage(tasbihView()));
        qrow1.addView(b1, new LinearLayout.LayoutParams(0, -2, 1));
        qrow1.addView(b2, new LinearLayout.LayoutParams(0, -2, 1));
        qrow1.addView(b3, new LinearLayout.LayoutParams(0, -2, 1));
        quick.addView(qrow1);
        LinearLayout qrow2 = new LinearLayout(this); qrow2.setOrientation(LinearLayout.HORIZONTAL);
        Button b4 = ghostBtn("القبلة"); b4.setOnClickListener(v -> setPage(qiblaView()));
        Button b5 = ghostBtn("حصاد يومك"); b5.setOnClickListener(v -> setPage(reviewView(Db.dayKeyOffset(-1))));
        Button b6 = ghostBtn("الإحصائيات"); b6.setOnClickListener(v -> setPage(statsView()));
        qrow2.addView(b4, new LinearLayout.LayoutParams(0, -2, 1));
        qrow2.addView(b5, new LinearLayout.LayoutParams(0, -2, 1));
        qrow2.addView(b6, new LinearLayout.LayoutParams(0, -2, 1));
        quick.addView(qrow2);
        body.addView(quick);

        int dayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        LinearLayout daily = card();
        daily.addView(tv("حديث اليوم", 14, GREEN2, true));
        daily.addView(tv(Content.DAILY[dayOfYear % Content.DAILY.length], 15, INK, false));
        daily.addView(tv("دعاء اليوم: " + Content.DUAS[dayOfYear % Content.DUAS.length], 14, MUTED, false));
        body.addView(daily);

        Runnable update = new Runnable() {
            @Override public void run() {
                Calendar now = Calendar.getInstance();
                double[] t = timesFor(now);
                double nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60.0;
                int nextIdx = -1;
                for (int i = 0; i < 6; i++) if (t[i] > nowMin) { nextIdx = i; break; }
                double remain;
                if (nextIdx == -1) {
                    Calendar tomorrow = (Calendar) now.clone(); tomorrow.add(Calendar.DAY_OF_MONTH, 1);
                    remain = (24 * 60 - nowMin) + timesFor(tomorrow)[0];
                    nextIdx = 0;
                } else remain = t[nextIdx] - nowMin;
                nextName.setText(PrayerTimes.NAMES_AR[nextIdx] + "  " + PrayerTimes.format(t[nextIdx]));
                long totalSec = Math.round(remain * 60);
                nextIn.setText(String.format(Locale.US, "متبقي %d:%02d:%02d", totalSec / 3600, (totalSec % 3600) / 60, totalSec % 60));
                handler.postDelayed(this, 1000);
            }
        };
        ticker = update;
        handler.post(update);
        return scroll(page);
    }

    float dayProgressRatio(String date) {
        int done = 0, total = 0;
        total += 5; done += db.countLogs(date, "prayer");
        total += 2; done += db.countLogs(date, "adhkar");
        total += 1;
        if (db.getLog(date, "quran_pages", "pages") >= prefs.getInt("quran_goal", 10)) done += 1;
        return total == 0 ? 0 : (float) done / total;
    }

    void togglePrayer(int idx) {
        String today = Db.today();
        String key = PRAYER_KEYS[idx];
        if (db.getLog(today, "prayer", key) > 0) {
            db.deleteLog(today, "prayer", key);
            db.deleteLog(today, "prayer_jamaah", key);
            db.revoke(today, "prayer", key);
            db.revoke(today, "prayer_jamaah", key);
            toast("أُلغي تسجيل " + PrayerTimes.NAMES_AR[idx]);
        } else {
            db.setLog(today, "prayer", key, 1);
            boolean fresh = db.award(today, "prayer", key, pts("prayer", 20));
            afterWorship(fresh ? "تقبل الله ✓ +" + pts("prayer", 20) + " نقطة" : "تقبل الله ✓");
        }
    }

    class RingView extends View {
        final float ratio; final String label;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        RingView(Context ctx, float ratio, String label) { super(ctx); this.ratio = ratio; this.label = label; }
        @Override protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - dp(8);
            RectF rect = new RectF(cx - r, cy - r, cx + r, cy + r);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(dp(11));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Color.parseColor(prefs.getBoolean("dark", false) ? "#24402F" : "#E4EBDD"));
            canvas.drawArc(rect, 0, 360, false, paint);
            paint.setColor(GOLD);
            canvas.drawArc(rect, -90, 360 * Math.max(0, Math.min(1, ratio)), false, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(GREEN2);
            paint.setTextSize(dp(19)); paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText(label, cx, cy + dp(7), paint);
        }
    }

    // ---------- daily tracker ----------
    View trackerView() {
        LinearLayout page = pageWithHeader("عباداتي اليوم", "سجّل عبادتك بضغطة واحدة — النقاط تحفيز على العادة، والقبول عند الله");
        LinearLayout body = column(); page.addView(body);
        String today = Db.today();
        double[] times = timesFor(Calendar.getInstance());

        LinearLayout head = card();
        head.addView(tv("نقاط اليوم: " + db.pointsOn(today) + "  •  إنجاز اليوم " + Math.round(dayProgressRatio(today) * 100) + "%", 16, GREEN2, true));
        body.addView(head);

        for (int i : TRACKED) {
            final int idx = i;
            boolean done = db.getLog(today, "prayer", PRAYER_KEYS[i]) > 0;
            boolean jamaah = db.getLog(today, "prayer_jamaah", PRAYER_KEYS[i]) > 0;
            LinearLayout c = card();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(tv(PrayerTimes.NAMES_AR[i] + "  •  " + PrayerTimes.format(times[i]), 17, INK, true));
            if (done) {
                long ts = db.getLogTs(today, "prayer", PRAYER_KEYS[i]);
                String at = new SimpleDateFormat("h:mm a", Locale.US).format(new java.util.Date(ts));
                texts.addView(tv("تمّت ✓ سُجلت " + at + (jamaah ? " • في جماعة" : ""), 12, MUTED, false));
            } else texts.addView(tv("لم تُسجل بعد • +" + pts("prayer", 20) + " نقطة", 12, MUTED, false));
            row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            Button btn = done ? ghostBtn("إلغاء") : primaryBtn("تمّت الصلاة");
            btn.setOnClickListener(v -> { togglePrayer(idx); refresh(); });
            row.addView(btn);
            c.addView(row);
            if (done) {
                CheckBox cb = new CheckBox(this);
                cb.setText("صليتها في جماعة (+" + pts("jamaah", 5) + " نقطة إضافية)");
                cb.setTextColor(INK);
                cb.setChecked(jamaah);
                cb.setOnCheckedChangeListener((button, checked) -> {
                    if (checked) {
                        db.setLog(today, "prayer_jamaah", PRAYER_KEYS[idx], 1);
                        db.award(today, "prayer_jamaah", PRAYER_KEYS[idx], pts("jamaah", 5));
                    } else {
                        db.deleteLog(today, "prayer_jamaah", PRAYER_KEYS[idx]);
                        db.revoke(today, "prayer_jamaah", PRAYER_KEYS[idx]);
                    }
                    afterWorship(null); refresh();
                });
                c.addView(cb);
            }
            body.addView(c);
        }

        // adhkar cards
        for (int s = 0; s < 2; s++) {
            final boolean morning = s == 0;
            String key = morning ? "morning" : "evening";
            boolean done = db.getLog(today, "adhkar", key) > 0;
            LinearLayout c = card();
            c.addView(tv(morning ? "🌅 أذكار الصباح" : "🌇 أذكار المساء", 17, INK, true));
            c.addView(tv(done ? "مكتملة ✓ تقبل الله" : "افتح الأذكار ثم أكّد إتمامها (+" + pts("adhkar", 10) + " نقاط)", 12, MUTED, false));
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            Button open = ghostBtn("فتح الأذكار");
            open.setOnClickListener(v -> setPage(adhkarDetailView(Content.ADHKAR[morning ? 0 : 1], key)));
            row.addView(open, new LinearLayout.LayoutParams(0, -2, 1));
            if (!done) {
                Button confirm = primaryBtn("أتممتها ✓");
                confirm.setOnClickListener(v -> {
                    db.setLog(today, "adhkar", key, 1);
                    db.award(today, "adhkar", key, pts("adhkar", 10));
                    afterWorship("تقبل الله ✓ +" + pts("adhkar", 10) + " نقاط");
                    refresh();
                });
                row.addView(confirm, new LinearLayout.LayoutParams(0, -2, 1));
            } else {
                Button undo = ghostBtn("إلغاء الإتمام");
                undo.setOnClickListener(v -> {
                    db.deleteLog(today, "adhkar", key);
                    db.revoke(today, "adhkar", key);
                    refresh();
                });
                row.addView(undo, new LinearLayout.LayoutParams(0, -2, 1));
            }
            c.addView(row);
            body.addView(c);
        }

        // quran wird
        LinearLayout wird = card();
        int goal = prefs.getInt("quran_goal", 10);
        int pages = db.getLog(today, "quran_pages", "pages");
        wird.addView(tv("📖 الورد القرآني", 17, INK, true));
        wird.addView(tv("أنجزت " + pages + " من هدف " + goal + " " + wirdUnit() + "" + (pages >= goal ? " — حققت الهدف ✓ +" + pts("quran", 15) : ""), 13, MUTED, false));
        LinearLayout wrow = new LinearLayout(this); wrow.setOrientation(LinearLayout.HORIZONTAL);
        Button minus = ghostBtn("−1");
        minus.setOnClickListener(v -> { setQuranPages(Math.max(0, pages - 1)); refresh(); });
        Button plus = primaryBtn("+1 " + wirdUnit());
        plus.setOnClickListener(v -> { setQuranPages(pages + 1); refresh(); });
        Button plus5 = ghostBtn("+5");
        plus5.setOnClickListener(v -> { setQuranPages(pages + 5); refresh(); });
        wrow.addView(minus, new LinearLayout.LayoutParams(0, -2, 1));
        wrow.addView(plus, new LinearLayout.LayoutParams(0, -2, 1));
        wrow.addView(plus5, new LinearLayout.LayoutParams(0, -2, 1));
        wird.addView(wrow);
        LinearLayout grow = new LinearLayout(this); grow.setOrientation(LinearLayout.HORIZONTAL);
        grow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout unitRow = new LinearLayout(this); unitRow.setOrientation(LinearLayout.HORIZONTAL);
        unitRow.setGravity(Gravity.CENTER_VERTICAL);
        unitRow.addView(tv("وحدة الهدف:", 13, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        Spinner unitSpinner = new Spinner(this);
        unitSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"صفحات", "آيات", "أجزاء", "دقائق"}));
        unitSpinner.setSelection(prefs.getInt("quran_unit", 0));
        unitSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                if (pos != prefs.getInt("quran_unit", 0)) {
                    prefs.edit().putInt("quran_unit", pos).apply();
                    refresh();
                }
            }
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        unitRow.addView(unitSpinner);
        wird.addView(unitRow);
        grow.addView(tv("هدفي اليومي (" + wirdUnit() + "):", 13, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        EditText goalInput = new EditText(this);
        goalInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        goalInput.setText(String.valueOf(goal));
        goalInput.setTextColor(INK);
        grow.addView(goalInput, new LinearLayout.LayoutParams(dp(70), -2));
        Button saveGoal = ghostBtn("حفظ");
        saveGoal.setOnClickListener(v -> {
            try {
                int g = Math.max(1, Integer.parseInt(goalInput.getText().toString().trim()));
                prefs.edit().putInt("quran_goal", g).apply();
                setQuranPages(db.getLog(today, "quran_pages", "pages"));
                toast("حُفظ الهدف"); refresh();
            } catch (Exception e) { toast("أدخل رقماً صحيحاً"); }
        });
        grow.addView(saveGoal);
        wird.addView(grow);
        body.addView(wird);

        // extra dhikr goals
        LinearLayout extra = card();
        extra.addView(tv("أذكار إضافية — هدف " + prefs.getInt("dhikr_goal", 100) + " لكل ذكر (+" + pts("dhikr", 5) + " نقاط)", 15, GREEN2, true));
        for (int i = 0; i < Content.EXTRA_DHIKR.length; i++) {
            final int idx = i;
            int count = db.getLog(today, "dhikr", Content.EXTRA_DHIKR[i]);
            int dgoal = prefs.getInt("dhikr_goal", 100);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));
            row.addView(tv(Content.EXTRA_DHIKR[i] + ": " + count + "/" + dgoal + (count >= dgoal ? " ✓" : ""), 14, INK, count >= dgoal),
                    new LinearLayout.LayoutParams(0, -2, 1));
            Button tap = ghostBtn("+10");
            tap.setOnClickListener(v -> { addDhikr(idx, 10); refresh(); });
            Button tap1 = primaryBtn("اذكر");
            tap1.setOnClickListener(v -> { addDhikr(idx, 1); refresh(); });
            row.addView(tap); row.addView(tap1);
            extra.addView(row);
        }
        body.addView(extra);
        return scroll(page);
    }

    void setQuranPages(int pages) {
        String today = Db.today();
        db.setLog(today, "quran_pages", "pages", pages);
        if (pages >= prefs.getInt("quran_goal", 10)) {
            if (db.award(today, "quran_goal", "", pts("quran", 15)))
                afterWorship("حققت وردك ✓ +" + pts("quran", 15) + " نقطة");
        } else db.revoke(today, "quran_goal", "");
        checkAchievements(true);
    }
    void addDhikr(int idx, int by) {
        String today = Db.today();
        int count = db.getLog(today, "dhikr", Content.EXTRA_DHIKR[idx]) + by;
        db.setLog(today, "dhikr", Content.EXTRA_DHIKR[idx], count);
        vibrate(15);
        if (count >= prefs.getInt("dhikr_goal", 100)) {
            if (db.award(today, "dhikr_goal", Content.EXTRA_DHIKR[idx], pts("dhikr", 5)))
                afterWorship("أتممت هدف " + Content.EXTRA_DHIKR[idx] + " ✓ +" + pts("dhikr", 5));
        }
        checkAchievements(true);
    }

    // ---------- nawafil ----------
    View nawafilView() {
        LinearLayout page = pageWithHeader("نوافلي", "سجّل ركعات النوافل — كل ركعة +" + pts("nafl_rakah", 2) + " نقطة بونص");
        LinearLayout body = column(); page.addView(body);
        String today = Db.today();
        LinearLayout head = card();
        head.addView(tv("مجموع اليوم: " + db.sumLogs(today, "nafl") + " ركعة  •  الإجمالي التاريخي: " + db.totalLogCount("nafl") + " ركعة", 15, GREEN2, true));
        head.addView(tv("النقاط تحفيزية فقط وليست تقييماً شرعياً، وأحكام النوافل وعدد ركعاتها تختلف بحسب النوع والمذهب.", 11, MUTED, false));
        body.addView(head);

        List<String> all = new ArrayList<>();
        for (String n : Content.NAWAFIL) all.add(n);
        all.addAll(db.customNawafil());
        for (String name : all) {
            int rakahs = db.getLog(today, "nafl", name);
            LinearLayout c = card();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(tv(name, 16, INK, true));
            texts.addView(tv(rakahs > 0 ? rakahs + " ركعة • +" + (rakahs * pts("nafl_rakah", 2)) + " نقطة" : "لم تُسجل اليوم", 12, MUTED, false));
            row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            Button minus = ghostBtn("−2");
            minus.setOnClickListener(v -> { setNafl(name, Math.max(0, rakahs - 2)); refresh(); });
            Button plus = primaryBtn("+2 ركعة");
            plus.setOnClickListener(v -> { setNafl(name, rakahs + 2); refresh(); });
            row.addView(minus); row.addView(plus);
            c.addView(row);
            body.addView(c);
        }

        LinearLayout add = card();
        add.addView(tv("إضافة نافلة مخصصة", 15, GREEN2, true));
        EditText input = new EditText(this);
        input.setHint("اسم النافلة");
        input.setTextColor(INK);
        add.addView(input);
        Button addBtn = primaryBtn("إضافة");
        addBtn.setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) { toast("اكتب اسم النافلة"); return; }
            db.addCustomNafl(name);
            toast("أُضيفت ✓"); refresh();
        });
        add.addView(addBtn);
        body.addView(add);
        return scroll(page);
    }
    void setNafl(String name, int rakahs) {
        String today = Db.today();
        if (rakahs <= 0) db.deleteLog(today, "nafl", name);
        else db.setLog(today, "nafl", name, rakahs);
        db.setPoints(today, "nafl", name, rakahs * pts("nafl_rakah", 2));
        afterWorship(rakahs > 0 ? "تقبل الله ✓" : null);
    }

    // ---------- adhkar ----------
    View adhkarListView() {
        LinearLayout page = pageWithHeader("الأذكار", "اضغط على الذكر للعدّ — من حصن المسلم");
        LinearLayout body = column(); page.addView(body);
        for (Content.Section section : Content.ADHKAR) {
            LinearLayout c = card();
            c.addView(tv(section.title, 18, GREEN2, true));
            c.addView(tv(section.items.length + " ذكر", 12, MUTED, false));
            c.setOnClickListener(v -> setPage(adhkarDetailView(section, null)));
            body.addView(c);
        }
        return scroll(page);
    }

    View adhkarDetailView(Content.Section section, String confirmKey) {
        LinearLayout page = pageWithHeader(section.title, "اضغط على البطاقة بعد كل مرة • المصدر: حصن المسلم");
        LinearLayout body = column(); page.addView(body);
        Button back = ghostBtn("رجوع لقائمة الأذكار");
        back.setOnClickListener(v -> setPage(adhkarListView()));
        LinearLayout backWrap = card(); backWrap.addView(back); body.addView(backWrap);

        int[] remaining = adhkarProgress.get(section.title);
        if (remaining == null) {
            remaining = new int[section.items.length];
            for (int i = 0; i < remaining.length; i++) remaining[i] = section.items[i].count;
            adhkarProgress.put(section.title, remaining);
        }
        final int[] rem = remaining;
        for (int i = 0; i < section.items.length; i++) {
            final int idx = i;
            Content.Dhikr d = section.items[i];
            LinearLayout c = card();
            c.addView(tv(d.text, 17, INK, false));
            if (!d.virtue.isEmpty()) c.addView(tv(d.virtue, 12, MUTED, false));
            TextView counter = tv("", 15, GREEN2, true);
            Runnable refreshCard = () -> {
                counter.setText(rem[idx] > 0 ? "المتبقي: " + rem[idx] + " من " + d.count : "✓ تم بحمد الله");
                c.setAlpha(rem[idx] > 0 ? 1f : 0.55f);
            };
            refreshCard.run();
            c.addView(counter);
            c.setOnClickListener(v -> {
                if (rem[idx] > 0) {
                    rem[idx]--;
                    vibrate(rem[idx] == 0 ? 80 : 15);
                    refreshCard.run();
                }
            });
            body.addView(c);
        }
        if (confirmKey != null) {
            Button confirm = primaryBtn("أتممت الأذكار ✓ احسب النقاط");
            confirm.setOnClickListener(v -> {
                String today = Db.today();
                db.setLog(today, "adhkar", confirmKey, 1);
                db.award(today, "adhkar", confirmKey, pts("adhkar", 10));
                afterWorship("تقبل الله ✓ +" + pts("adhkar", 10) + " نقاط");
                showTab(1);
            });
            LinearLayout wrap = card(); wrap.addView(confirm); body.addView(wrap);
        }
        Button reset = ghostBtn("تصفير هذا القسم");
        reset.setOnClickListener(v -> {
            for (int i = 0; i < rem.length; i++) rem[i] = section.items[i].count;
            setPage(adhkarDetailView(section, confirmKey));
        });
        LinearLayout resetWrap = card(); resetWrap.addView(reset); body.addView(resetWrap);
        return scroll(page);
    }

    // ---------- tasbih ----------
    View tasbihView() {
        LinearLayout page = pageWithHeader("المسبحة", "سبّح واذكر الله");
        LinearLayout body = column(); page.addView(body);
        Spinner spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Content.TASBIH));
        spinner.setSelection(prefs.getInt("tasbihIdx", 0));
        LinearLayout pick = card(); pick.addView(tv("اختر الذكر", 13, GREEN2, true)); pick.addView(spinner); body.addView(pick);

        LinearLayout counterCard = card();
        counterCard.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView dhikrName = tv(Content.TASBIH[prefs.getInt("tasbihIdx", 0)], 22, GREEN2, true);
        dhikrName.setGravity(Gravity.CENTER);
        TextView count = tv(String.valueOf(prefs.getInt("tasbihCount", 0)), 64, GREEN2, true);
        count.setGravity(Gravity.CENTER);
        TextView total = tv("المجموع الكلي: " + prefs.getLong("tasbihTotal", 0), 13, MUTED, false);
        total.setGravity(Gravity.CENTER);
        Button tap = primaryBtn("سبّح");
        tap.setTextSize(20);
        tap.setPadding(dp(40), dp(18), dp(40), dp(18));
        counterCard.addView(dhikrName); counterCard.addView(count); counterCard.addView(tap); counterCard.addView(total);
        body.addView(counterCard);

        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (pos != prefs.getInt("tasbihIdx", 0)) {
                    prefs.edit().putInt("tasbihIdx", pos).putInt("tasbihCount", 0).apply();
                    dhikrName.setText(Content.TASBIH[pos]);
                    count.setText("0");
                }
            }
            public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        tap.setOnClickListener(v -> {
            int c = prefs.getInt("tasbihCount", 0) + 1;
            long t = prefs.getLong("tasbihTotal", 0) + 1;
            prefs.edit().putInt("tasbihCount", c).putLong("tasbihTotal", t).apply();
            count.setText(String.valueOf(c));
            total.setText("المجموع الكلي: " + t);
            vibrate(c % 33 == 0 ? 120 : 15);
            if (c % 100 == 0) toast("تقبل الله — " + c);
        });
        Button reset = ghostBtn("تصفير العداد الحالي");
        reset.setOnClickListener(v -> { prefs.edit().putInt("tasbihCount", 0).apply(); count.setText("0"); });
        LinearLayout resetWrap = card(); resetWrap.addView(reset); body.addView(resetWrap);
        return scroll(page);
    }

    // ---------- qibla ----------
    View qiblaView() {
        LinearLayout page = pageWithHeader("اتجاه القبلة", city() + " — أدر الهاتف حتى تشير الكعبة للأعلى");
        LinearLayout body = column(); page.addView(body);
        double bearing = PrayerTimes.qiblaBearing(lat(), lng());
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView info = tv("زاوية القبلة من الشمال: " + Math.round(bearing) + "°", 16, GREEN2, true);
        info.setGravity(Gravity.CENTER);
        CompassView compass = new CompassView(this, bearing);
        TextView hint = tv("حرّك الهاتف على شكل رقم 8 لمعايرة البوصلة إن احتجت", 12, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        c.addView(info);
        c.addView(compass, new LinearLayout.LayoutParams(dp(300), dp(300)));
        c.addView(hint);
        body.addView(c);

        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        Sensor magnet = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        if (accel == null || magnet == null) {
            hint.setText("جهازك لا يحتوي بوصلة. زاوية القبلة من الشمال هي " + Math.round(bearing) + " درجة.");
        } else {
            float[] gravity = new float[3]; float[] geomagnetic = new float[3];
            boolean[] have = {false, false};
            compassListener = new SensorEventListener() {
                public void onSensorChanged(SensorEvent e) {
                    if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) { System.arraycopy(e.values, 0, gravity, 0, 3); have[0] = true; }
                    if (e.sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) { System.arraycopy(e.values, 0, geomagnetic, 0, 3); have[1] = true; }
                    if (have[0] && have[1]) {
                        float[] r = new float[9]; float[] orientation = new float[3];
                        if (SensorManager.getRotationMatrix(r, null, gravity, geomagnetic)) {
                            SensorManager.getOrientation(r, orientation);
                            compass.setAzimuth((Math.toDegrees(orientation[0]) + 360) % 360);
                        }
                    }
                }
                public void onAccuracyChanged(Sensor s, int accuracy) {}
            };
            sensorManager.registerListener(compassListener, accel, SensorManager.SENSOR_DELAY_UI);
            sensorManager.registerListener(compassListener, magnet, SensorManager.SENSOR_DELAY_UI);
        }
        return scroll(page);
    }

    class CompassView extends View {
        final double qibla; double azimuth = 0;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        CompassView(Context ctx, double qibla) { super(ctx); this.qibla = qibla; }
        void setAzimuth(double a) { azimuth = a; invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float radius = Math.min(cx, cy) - dp(10);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(dp(3)); paint.setColor(GREEN2);
            canvas.drawCircle(cx, cy, radius, paint);
            paint.setStyle(Paint.Style.FILL); paint.setTextSize(dp(18)); paint.setTextAlign(Paint.Align.CENTER);
            String[] dirs = {"ش", "ق", "ج", "غ"};
            for (int i = 0; i < 4; i++) {
                double ang = Math.toRadians(i * 90 - azimuth);
                float x = cx + (float) (Math.sin(ang) * (radius - dp(20)));
                float y = cy - (float) (Math.cos(ang) * (radius - dp(20))) + dp(6);
                paint.setColor(i == 0 ? Color.RED : MUTED);
                canvas.drawText(dirs[i], x, y, paint);
            }
            double rel = Math.toRadians(qibla - azimuth);
            float qx = cx + (float) (Math.sin(rel) * (radius - dp(42)));
            float qy = cy - (float) (Math.cos(rel) * (radius - dp(42)));
            paint.setColor(GOLD); paint.setStrokeWidth(dp(5)); paint.setStyle(Paint.Style.STROKE);
            canvas.drawLine(cx, cy, qx, qy, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(GREEN);
            canvas.drawRect(qx - dp(13), qy - dp(13), qx + dp(13), qy + dp(13), paint);
            paint.setColor(GOLD);
            canvas.drawRect(qx - dp(13), qy - dp(5), qx + dp(13), qy + dp(1), paint);
        }
    }

    // ---------- quran ----------
    void loadQuran() {
        if (quran != null) return;
        quran = new ArrayList<>();
        for (int i = 0; i < 114; i++) quran.add(new ArrayList<>());
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                getAssets().open("quran.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#") || line.trim().isEmpty()) continue;
                String[] parts = line.split("\\|", 3);
                if (parts.length < 3) continue;
                int surah = Integer.parseInt(parts[0].trim());
                if (surah >= 1 && surah <= 114) quran.get(surah - 1).add(parts[2].trim());
            }
        } catch (Exception e) { toast("تعذر تحميل نص المصحف"); }
    }

    View quranHomeView() {
        loadQuran();
        LinearLayout page = pageWithHeader("القرآن الكريم", "النص العثماني من مشروع تنزيل — tanzil.net");
        LinearLayout body = column(); page.addView(body);

        int lastSurah = prefs.getInt("last_surah", 0);
        if (lastSurah > 0) {
            LinearLayout last = card();
            last.addView(tv("آخر موضع قراءة", 13, MUTED, false));
            last.addView(tv("سورة " + Content.SURAHS[lastSurah - 1] + " — آية " + prefs.getInt("last_ayah", 1), 17, GREEN2, true));
            last.setOnClickListener(v -> setPage(surahView(lastSurah)));
            body.addView(last);
        }

        LinearLayout tools = card();
        LinearLayout trow = new LinearLayout(this); trow.setOrientation(LinearLayout.HORIZONTAL);
        Button search = ghostBtn("بحث في القرآن");
        search.setOnClickListener(v -> setPage(quranSearchView()));
        Button marks = ghostBtn("العلامات");
        marks.setOnClickListener(v -> setPage(bookmarksView()));
        Button ajza = ghostBtn("الأجزاء");
        ajza.setOnClickListener(v -> setPage(ajzaView()));
        trow.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        trow.addView(marks, new LinearLayout.LayoutParams(0, -2, 1));
        trow.addView(ajza, new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(trow);
        LinearLayout trow2 = new LinearLayout(this); trow2.setOrientation(LinearLayout.HORIZONTAL);
        Button ahzab = ghostBtn("الأحزاب");
        ahzab.setOnClickListener(v -> setPage(ahzabView()));
        Button favs = ghostBtn("المفضلة ⭐");
        favs.setOnClickListener(v -> setPage(favoritesView()));
        trow2.addView(ahzab, new LinearLayout.LayoutParams(0, -2, 1));
        trow2.addView(favs, new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(trow2);
        body.addView(tools);

        for (int i = 0; i < 114; i++) {
            final int surah = i + 1;
            LinearLayout c = card();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(tv(surah + ". سورة " + Content.SURAHS[i], 16, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(tv(quran.get(i).size() + " آية", 12, MUTED, false));
            c.addView(row);
            c.setOnClickListener(v -> setPage(surahView(surah)));
            body.addView(c);
        }
        return scroll(page);
    }

    View surahView(int surah) {
        loadQuran();
        LinearLayout page = pageWithHeader("سورة " + Content.SURAHS[surah - 1],
                quran.get(surah - 1).size() + " آية • اضغط على الآية لحفظ موضعك، واضغط مطولاً للعلامة");
        LinearLayout body = column(); page.addView(body);
        Button back = ghostBtn("فهرس السور");
        back.setOnClickListener(v -> showTab(3));
        LinearLayout backWrap = card(); backWrap.addView(back); body.addView(backWrap);

        List<String> ayahs = quran.get(surah - 1);
        for (int i = 0; i < ayahs.size(); i++) {
            final int ayah = i + 1;
            LinearLayout c = card();
            boolean marked = db.isBookmarked(surah, ayah);
            boolean fav = db.isFavorite("ayah", surah + ":" + ayah);
            TextView ayahText = tv(ayahs.get(i) + "  ﴿" + ayah + "﴾" + (marked ? "  🔖" : "") + (fav ? "  ⭐" : ""), 21, INK, false);
            try { if (Build.VERSION.SDK_INT >= 26) ayahText.setTypeface(getResources().getFont(R.font.amiri)); } catch (Exception ignored) {}
            c.addView(ayahText);
            c.setOnClickListener(v -> {
                prefs.edit().putInt("last_surah", surah).putInt("last_ayah", ayah).apply();
                toast("حُفظ موضعك: " + Content.SURAHS[surah - 1] + " " + ayah);
            });
            c.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                    .setTitle(Content.SURAHS[surah - 1] + " — آية " + ayah)
                    .setItems(new String[]{"علامة مرجعية 🔖", "مفضلة ⭐", "حفظ كآخر موضع"}, (dialog, which) -> {
                        if (which == 0) toast(db.toggleBookmark(surah, ayah) ? "أُضيفت علامة 🔖" : "أُزيلت العلامة");
                        else if (which == 1) toast(db.toggleFavorite("ayah", surah + ":" + ayah) ? "أُضيفت للمفضلة ⭐" : "أُزيلت من المفضلة");
                        else {
                            prefs.edit().putInt("last_surah", surah).putInt("last_ayah", ayah).apply();
                            toast("حُفظ آخر موضع ✓");
                        }
                        setPage(surahView(surah));
                    }).show();
                return true;
            });
            body.addView(c);
        }
        LinearLayout navRow = card();
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        if (surah > 1) {
            Button prev = ghostBtn("السورة السابقة");
            prev.setOnClickListener(v -> setPage(surahView(surah - 1)));
            row.addView(prev, new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (surah < 114) {
            Button next = primaryBtn("السورة التالية");
            next.setOnClickListener(v -> setPage(surahView(surah + 1)));
            row.addView(next, new LinearLayout.LayoutParams(0, -2, 1));
        }
        navRow.addView(row);
        body.addView(navRow);
        return scroll(page);
    }

    String normalizeArabic(String s) {
        return s.replaceAll("[\\u064B-\\u0652\\u0670\\u0640]", "")
                .replace('ٱ', 'ا').replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ى', 'ي').replace('ة', 'ه');
    }

    View quranSearchView() {
        loadQuran();
        LinearLayout page = pageWithHeader("بحث في القرآن", "ابحث بكلمة أو جزء من آية");
        LinearLayout body = column(); page.addView(body);
        LinearLayout searchCard = card();
        EditText input = new EditText(this);
        input.setHint("اكتب كلمة البحث");
        input.setTextColor(INK);
        searchCard.addView(input);
        Button go = primaryBtn("بحث");
        searchCard.addView(go);
        body.addView(searchCard);
        LinearLayout results = column();
        body.addView(results);
        go.setOnClickListener(v -> {
            String q = normalizeArabic(input.getText().toString().trim());
            results.removeAllViews();
            if (q.length() < 2) { toast("اكتب حرفين على الأقل"); return; }
            int found = 0;
            for (int s = 0; s < 114 && found < 60; s++) {
                List<String> ayahs = quran.get(s);
                for (int a = 0; a < ayahs.size() && found < 60; a++) {
                    if (normalizeArabic(ayahs.get(a)).contains(q)) {
                        found++;
                        final int surah = s + 1;
                        LinearLayout c = card();
                        c.addView(tv("سورة " + Content.SURAHS[s] + " — آية " + (a + 1), 13, GREEN2, true));
                        c.addView(tv(ayahs.get(a), 17, INK, false));
                        c.setOnClickListener(view -> setPage(surahView(surah)));
                        results.addView(c);
                    }
                }
            }
            if (found == 0) {
                LinearLayout c = card();
                c.addView(tv("لا نتائج. جرّب كلمة أخرى بدون تشكيل.", 14, MUTED, false));
                results.addView(c);
            } else toast("وُجدت " + found + " نتيجة" + (found >= 60 ? " (أول 60)" : ""));
        });
        return scroll(page);
    }

    View bookmarksView() {
        loadQuran();
        LinearLayout page = pageWithHeader("العلامات المرجعية", "آيات حفظتها للرجوع إليها");
        LinearLayout body = column(); page.addView(body);
        List<int[]> marks = db.bookmarks();
        if (marks.isEmpty()) {
            LinearLayout c = card();
            c.addView(tv("لا علامات بعد. اضغط مطولاً على أي آية في المصحف لإضافة علامة.", 14, MUTED, false));
            body.addView(c);
        }
        for (int[] m : marks) {
            LinearLayout c = card();
            c.addView(tv("🔖 سورة " + Content.SURAHS[m[0] - 1] + " — آية " + m[1], 15, GREEN2, true));
            List<String> ayahs = quran.get(m[0] - 1);
            if (m[1] >= 1 && m[1] <= ayahs.size()) c.addView(tv(ayahs.get(m[1] - 1), 17, INK, false));
            c.setOnClickListener(v -> setPage(surahView(m[0])));
            body.addView(c);
        }
        return scroll(page);
    }

    View ajzaView() {
        LinearLayout page = pageWithHeader("أجزاء القرآن", "ثلاثون جزءاً");
        LinearLayout body = column(); page.addView(body);
        for (int j = 0; j < 30; j++) {
            int surah = Content.JUZ_STARTS[j][0];
            int ayah = Content.JUZ_STARTS[j][1];
            LinearLayout c = card();
            c.addView(tv("الجزء " + (j + 1), 16, INK, true));
            c.addView(tv("يبدأ من سورة " + Content.SURAHS[surah - 1] + " — آية " + ayah, 12, MUTED, false));
            c.setOnClickListener(v -> setPage(surahView(surah)));
            body.addView(c);
        }
        return scroll(page);
    }

    View ahzabView() {
        LinearLayout page = pageWithHeader("أحزاب القرآن", "ستون حزباً");
        LinearLayout body = column(); page.addView(body);
        for (int h = 0; h < Content.HIZB_STARTS.length; h++) {
            int surah = Content.HIZB_STARTS[h][0];
            int ayah = Content.HIZB_STARTS[h][1];
            LinearLayout c = card();
            c.addView(tv("الحزب " + (h + 1), 16, INK, true));
            c.addView(tv("يبدأ من سورة " + Content.SURAHS[surah - 1] + " — آية " + ayah, 12, MUTED, false));
            c.setOnClickListener(v -> setPage(surahView(surah)));
            body.addView(c);
        }
        return scroll(page);
    }

    View favoritesView() {
        loadQuran();
        LinearLayout page = pageWithHeader("الآيات المفضلة ⭐", "اضغط مطولاً على أي آية في المصحف لإضافتها");
        LinearLayout body = column(); page.addView(body);
        List<String> favs = db.favorites("ayah");
        if (favs.isEmpty()) {
            LinearLayout c = card();
            c.addView(tv("لا آيات مفضلة بعد.", 14, MUTED, false));
            body.addView(c);
        }
        for (String item : favs) {
            String[] parts = item.split(":");
            if (parts.length != 2) continue;
            int surah = Integer.parseInt(parts[0]);
            int ayah = Integer.parseInt(parts[1]);
            LinearLayout c = card();
            c.addView(tv("⭐ سورة " + Content.SURAHS[surah - 1] + " — آية " + ayah, 15, GREEN2, true));
            List<String> ayahs = quran.get(surah - 1);
            if (ayah >= 1 && ayah <= ayahs.size()) c.addView(tv(ayahs.get(ayah - 1), 18, INK, false));
            c.setOnClickListener(v -> setPage(surahView(surah)));
            body.addView(c);
        }
        return scroll(page);
    }

    // ---------- stats / achievements / review ----------
    View statsView() {
        LinearLayout page = pageWithHeader("الإحصائيات", "تقدّمك عبر الأيام — قارن نفسك بنفسك فقط");
        LinearLayout body = column(); page.addView(body);
        String today = Db.today();

        LinearLayout c = card();
        c.addView(tv("النقاط", 16, GREEN2, true));
        c.addView(tv("اليوم: " + db.pointsOn(today)
                + "  •  آخر 7 أيام: " + db.pointsBetween(Db.dayKeyOffset(-6), today)
                + "  •  آخر 30 يوماً: " + db.pointsBetween(Db.dayKeyOffset(-29), today)
                + "  •  الإجمالي: " + db.totalPoints(), 14, INK, false));
        c.addView(tv("المستوى: " + levelName(), 14, GOLD, true));
        body.addView(c);

        LinearLayout chart = card();
        chart.addView(tv("نقاط آخر 7 أيام", 15, GREEN2, true));
        int[] values = new int[7];
        String[] labels = new String[7];
        String[] dayNames = {"أحد","اثنين","ثلاثاء","أربعاء","خميس","جمعة","سبت"};
        for (int i = 0; i < 7; i++) {
            int offset = i - 6;
            values[i] = db.pointsOn(Db.dayKeyOffset(offset));
            Calendar cal = Calendar.getInstance(); cal.add(Calendar.DAY_OF_MONTH, offset);
            labels[i] = dayNames[cal.get(Calendar.DAY_OF_WEEK) - 1];
        }
        chart.addView(new BarChartView(this, values, labels), new LinearLayout.LayoutParams(-1, dp(170)));
        body.addView(chart);

        LinearLayout totals = card();
        totals.addView(tv("إجماليات", 16, GREEN2, true));
        int prayerDays = countActiveDays();
        totals.addView(tv("أيام أكملت فيها الصلوات الخمس: " + db.daysWithPrayers(5), 14, INK, false));
        totals.addView(tv("أيام نشطة (فيها نقاط): " + prayerDays, 14, INK, false));
        totals.addView(tv("وحدات ورد قرآني منجزة إجمالاً: " + db.totalLogCount("quran_pages"), 14, INK, false));
        totals.addView(tv("ركعات نوافل إجمالاً: " + db.totalLogCount("nafl"), 14, INK, false));
        totals.addView(tv("أيام أتممت فيها أذكار الصباح والمساء: " + countAdhkarDays(), 14, INK, false));
        totals.addView(tv("أيام حققت فيها وردك القرآني: " + countWirdDays(), 14, INK, false));
        body.addView(totals);

        LinearLayout calendarCard = card();
        Calendar nowCal = Calendar.getInstance();
        String[] monthNames = {"يناير","فبراير","مارس","أبريل","مايو","يونيو","يوليو","أغسطس","سبتمبر","أكتوبر","نوفمبر","ديسمبر"};
        calendarCard.addView(tv("تقويم " + monthNames[nowCal.get(Calendar.MONTH)] + " " + nowCal.get(Calendar.YEAR) + " — اضغط أي يوم", 15, GREEN2, true));
        int daysInMonth = nowCal.getActualMaximum(Calendar.DAY_OF_MONTH);
        LinearLayout weekRow = null;
        for (int day = 1; day <= daysInMonth; day++) {
            if ((day - 1) % 7 == 0) {
                weekRow = new LinearLayout(this);
                weekRow.setOrientation(LinearLayout.HORIZONTAL);
                calendarCard.addView(weekRow);
            }
            Calendar dc = (Calendar) nowCal.clone();
            dc.set(Calendar.DAY_OF_MONTH, day);
            String dateKey = Db.dayKey(dc);
            int dayPoints = db.pointsOn(dateKey);
            Button dayBtn = ghostBtn(day + (dayPoints > 0 ? "\n" + dayPoints : ""));
            dayBtn.setTextSize(11);
            if (dateKey.equals(today)) { dayBtn.setBackground(rounded(GOLD, 12)); dayBtn.setTextColor(Color.WHITE); }
            dayBtn.setOnClickListener(v -> setPage(reviewView(dateKey)));
            weekRow.addView(dayBtn, new LinearLayout.LayoutParams(0, -2, 1));
        }
        body.addView(calendarCard);

        LinearLayout history = card();
        history.addView(tv("سجل آخر 14 يوماً — اضغط لعرض حصاد اليوم", 15, GREEN2, true));
        for (int offset = 0; offset > -14; offset--) {
            String date = Db.dayKeyOffset(offset);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(6), 0, dp(6));
            row.addView(tv(date + (offset == 0 ? " (اليوم)" : offset == -1 ? " (أمس)" : ""), 14, INK, offset == 0),
                    new LinearLayout.LayoutParams(0, -2, 1));
            TextView p = tv(db.pointsOn(date) + " نقطة • " + db.countLogs(date, "prayer") + "/5 صلوات", 13, MUTED, false);
            p.setGravity(Gravity.END);
            row.addView(p, new LinearLayout.LayoutParams(0, -2, 1));
            final String d = date;
            row.setOnClickListener(v -> setPage(reviewView(d)));
            history.addView(row);
        }
        body.addView(history);
        return scroll(page);
    }

    class BarChartView extends View {
        final int[] values; final String[] labels;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        BarChartView(Context ctx, int[] values, String[] labels) { super(ctx); this.values = values; this.labels = labels; }
        @Override protected void onDraw(Canvas canvas) {
            int max = 1;
            for (int v : values) max = Math.max(max, v);
            float w = getWidth(), h = getHeight();
            float slot = w / values.length;
            float barW = slot * 0.55f;
            float base = h - dp(24);
            for (int i = 0; i < values.length; i++) {
                float barH = (base - dp(26)) * values[i] / max;
                float left = slot * i + (slot - barW) / 2;
                paint.setColor(i == values.length - 1 ? GOLD : GREEN2);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(new RectF(left, base - barH, left + barW, base), dp(6), dp(6), paint);
                paint.setColor(INK); paint.setTextSize(dp(12)); paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(String.valueOf(values[i]), left + barW / 2, base - barH - dp(5), paint);
                paint.setColor(MUTED); paint.setTextSize(dp(11));
                canvas.drawText(labels[i], left + barW / 2, h - dp(6), paint);
            }
        }
    }

    View achievementsView() {
        LinearLayout page = pageWithHeader("المستويات والإنجازات", "تشجيع شخصي على الاستمرار — لا منافسة مع أحد");
        LinearLayout body = column(); page.addView(body);
        LinearLayout level = card();
        level.addView(tv("مستواك الحالي: " + levelName(), 18, GREEN2, true));
        level.addView(tv("إجمالي نقاطك: " + db.totalPoints(), 14, MUTED, false));
        for (Object[] l : Content.LEVELS) {
            boolean reached = db.totalPoints() >= (Integer) l[0];
            level.addView(tv((reached ? "✓ " : "○ ") + l[1] + " — من " + l[0] + " نقطة", 13, reached ? GREEN2 : MUTED, reached));
        }
        body.addView(level);
        for (String[] a : Content.ACHIEVEMENTS) {
            long ts = db.achievementTs(a[0]);
            LinearLayout c = card();
            c.setAlpha(ts > 0 ? 1f : 0.55f);
            c.addView(tv((ts > 0 ? "🏆 " : "🔒 ") + a[1], 16, INK, true));
            c.addView(tv(a[2] + (ts > 0 ? " • حصلت عليه " + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date(ts)) : ""), 12, MUTED, false));
            body.addView(c);
        }
        return scroll(page);
    }

    View reviewView(String date) {
        LinearLayout page = pageWithHeader("حصاد يومك", date);
        LinearLayout body = column(); page.addView(body);
        LinearLayout c = card();
        int prayers = db.countLogs(date, "prayer");
        c.addView(tv("🕌 الصلوات: " + prayers + "/5", 16, INK, false));
        c.addView(tv("🌅 أذكار الصباح: " + (db.getLog(date, "adhkar", "morning") > 0 ? "مكتملة ✓" : "غير مسجلة"), 15, INK, false));
        c.addView(tv("🌇 أذكار المساء: " + (db.getLog(date, "adhkar", "evening") > 0 ? "مكتملة ✓" : "غير مسجلة"), 15, INK, false));
        int pages = db.getLog(date, "quran_pages", "pages");
        c.addView(tv("📖 الورد القرآني: " + pages + " " + wirdUnit() + "" + (pages >= prefs.getInt("quran_goal", 10) ? " — مكتمل ✓" : ""), 15, INK, false));
        c.addView(tv("🤲 ركعات النوافل: " + db.sumLogs(date, "nafl"), 15, INK, false));
        c.addView(tv("⭐ نقاط اليوم: " + db.pointsOn(date), 17, GREEN2, true));
        body.addView(c);
        LinearLayout msg = card();
        String text = prayers >= 5
                ? "ما شاء الله، يوم محافظ على الصلوات. تقبل الله منك وثبّتك."
                : prayers >= 3
                ? "خطوات طيبة اليوم. غداً فرصة جديدة، وأحب الأعمال إلى الله أدومها وإن قلّ."
                : "كل يوم بداية جديدة، ولا يكلف الله نفساً إلا وسعها. ابدأ بصلاة واحدة وذكر قصير.";
        msg.addView(tv(text, 15, INK, false));
        body.addView(msg);
        Button back = ghostBtn("رجوع للإحصائيات");
        back.setOnClickListener(v -> setPage(statsView()));
        LinearLayout wrap = card(); wrap.addView(back); body.addView(wrap);
        return scroll(page);
    }

    // ---------- more menu ----------
    View moreView() {
        LinearLayout page = pageWithHeader("المزيد", "الأذكار والمسبحة والقبلة والإحصائيات والإعدادات");
        LinearLayout body = column(); page.addView(body);
        String[][] items = {
            {"الأذكار", "صباح ومساء ونوم واستيقاظ وطعام وسفر وبعد الصلاة"},
            {"المسبحة", "عداد تسبيح بمجموع كلي محفوظ"},
            {"اتجاه القبلة", "بوصلة القبلة لمدينتك"},
            {"أسماء الله الحسنى", "التسعة والتسعون"},
            {"أدعية مختارة", "أدعية من القرآن والسنة"},
            {"الإحصائيات", "نقاطك وتقدمك وسجل أيامك"},
            {"المستويات والإنجازات", "مستواك الحالي وإنجازاتك"},
            {"حصاد أمس", "ملخص عباداتك أمس"},
            {"الإعدادات", "المدينة والمواقيت والإشعارات والنقاط والنسخ الاحتياطي"},
        };
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            LinearLayout c = card();
            c.addView(tv(items[i][0], 17, GREEN2, true));
            c.addView(tv(items[i][1], 12, MUTED, false));
            c.setOnClickListener(v -> {
                switch (idx) {
                    case 0: setPage(adhkarListView()); break;
                    case 1: setPage(tasbihView()); break;
                    case 2: setPage(qiblaView()); break;
                    case 3: setPage(namesView()); break;
                    case 4: setPage(duasView()); break;
                    case 5: setPage(statsView()); break;
                    case 6: setPage(achievementsView()); break;
                    case 7: setPage(reviewView(Db.dayKeyOffset(-1))); break;
                    default: setPage(settingsView()); break;
                }
            });
            body.addView(c);
        }
        LinearLayout about = card();
        about.addView(tv("عن التطبيق", 15, GREEN2, true));
        about.addView(tv("نُور — تطبيق إسلامي مجاني بالكامل وبدون إعلانات، يعمل بدون إنترنت ولا يجمع أي بيانات عنك. صُنع صدقة جارية، فانشره ولك أجر كل من انتفع به بإذن الله.\n\nنص القرآن الكريم: مشروع تنزيل (Tanzil Project) — tanzil.net، برخصة المشاع الإبداعي. الأذكار مختارة من حصن المسلم. مواقيت الصلاة تُحسب فلكياً داخل جهازك وقد تختلف دقيقة أو دقيقتين عن التقويم الرسمي، والتاريخ الهجري حسابي وقد يختلف يوماً عن الرؤية المحلية.", 12, MUTED, false));
        body.addView(about);
        return scroll(page);
    }

    View namesView() {
        LinearLayout page = pageWithHeader("أسماء الله الحسنى", "«ولله الأسماء الحسنى فادعوه بها» — الأعراف 180");
        LinearLayout body = column(); page.addView(body);
        LinearLayout c = card();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Content.NAMES_OF_ALLAH.length; i++) {
            sb.append(i + 1).append(". ").append(Content.NAMES_OF_ALLAH[i]).append("    ");
            if ((i + 1) % 3 == 0) sb.append("\n");
        }
        c.addView(tv(sb.toString(), 16, INK, false));
        body.addView(c);
        return scroll(page);
    }

    View duasView() {
        LinearLayout page = pageWithHeader("أدعية مختارة", "ادعُ الله وأنت موقن بالإجابة");
        LinearLayout body = column(); page.addView(body);
        for (String dua : Content.DUAS) {
            LinearLayout c = card();
            c.addView(tv(dua, 16, INK, false));
            body.addView(c);
        }
        return scroll(page);
    }

    // ---------- settings ----------
    EditText numInput(String value) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setText(value);
        e.setTextColor(INK);
        return e;
    }
    int parseIntSafe(EditText e, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (Exception ex) { return def; }
    }

    View settingsView() {
        LinearLayout page = pageWithHeader("الإعدادات", "كل شيء محلي على جهازك");
        LinearLayout body = column(); page.addView(body);

        LinearLayout appearance = card();
        appearance.addView(tv("المظهر", 16, GREEN2, true));
        Switch dark = new Switch(this);
        dark.setText("الوضع الليلي");
        dark.setTextColor(INK);
        dark.setChecked(prefs.getBoolean("dark", false));
        dark.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean("dark", checked).apply();
            recreate();
        });
        appearance.addView(dark);
        body.addView(appearance);

        LinearLayout location = card();
        location.addView(tv("المدينة ومواقيت الصلاة", 16, GREEN2, true));
        location.addView(tv("المدينة", 12, MUTED, false));
        String[] cityNames = new String[Content.CITIES.length];
        int cityIdx = 0;
        for (int i = 0; i < cityNames.length; i++) {
            cityNames[i] = (String) Content.CITIES[i][0];
            if (cityNames[i].equals(city())) cityIdx = i;
        }
        Spinner citySpinner = new Spinner(this);
        citySpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, cityNames));
        citySpinner.setSelection(cityIdx);
        location.addView(citySpinner);
        Button gps = ghostBtn("استخدام موقعي الحالي (GPS) مرة واحدة");
        gps.setOnClickListener(v -> useGps());
        location.addView(gps);
        location.addView(tv("أو أدخل الإحداثيات يدوياً:", 12, MUTED, false));
        LinearLayout coordRow = new LinearLayout(this); coordRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText latInput = numInput(String.valueOf(lat()));
        latInput.setHint("خط العرض");
        EditText lngInput = numInput(String.valueOf(lng()));
        lngInput.setHint("خط الطول");
        coordRow.addView(latInput, new LinearLayout.LayoutParams(0, -2, 1));
        coordRow.addView(lngInput, new LinearLayout.LayoutParams(0, -2, 1));
        location.addView(coordRow);
        location.addView(tv("طريقة الحساب", 12, MUTED, false));
        String[] methodNames = new String[PrayerTimes.METHODS.length];
        for (int i = 0; i < methodNames.length; i++) methodNames[i] = PrayerTimes.METHODS[i].nameAr;
        Spinner methodSpinner = new Spinner(this);
        methodSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, methodNames));
        methodSpinner.setSelection(prefs.getInt("method", 0));
        location.addView(methodSpinner);
        location.addView(tv("مذهب العصر", 12, MUTED, false));
        Spinner asrSpinner = new Spinner(this);
        asrSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"الجمهور (الشافعي والمالكي والحنبلي)", "الحنفي"}));
        asrSpinner.setSelection(prefs.getInt("asr", 1) == 2 ? 1 : 0);
        location.addView(asrSpinner);
        location.addView(tv("تعديل الدقائق يدوياً (+/- لكل صلاة)", 12, MUTED, false));
        EditText[] adjInputs = new EditText[6];
        for (int i = 0; i < 6; i++) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(tv(PrayerTimes.NAMES_AR[i], 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
            adjInputs[i] = numInput(String.valueOf(prefs.getInt("adj_" + i, 0)));
            row.addView(adjInputs[i], new LinearLayout.LayoutParams(dp(80), -2));
            location.addView(row);
        }
        body.addView(location);

        LinearLayout notif = card();
        notif.addView(tv("إشعارات الصلاة", 16, GREEN2, true));
        notif.addView(tv("تنبيهات محلية بدون إنترنت. قد تؤخرها إعدادات البطارية في بعض الأجهزة؛ اسمح للتطبيق بالعمل في الخلفية من إعدادات البطارية إن تأخر التنبيه.", 11, MUTED, false));
        Switch[] notifySwitches = new Switch[6];
        for (int i : TRACKED) {
            notifySwitches[i] = new Switch(this);
            notifySwitches[i].setText("تنبيه " + PrayerTimes.NAMES_AR[i]);
            notifySwitches[i].setTextColor(INK);
            notifySwitches[i].setChecked(prefs.getBoolean("notify_" + i, prefs.getBoolean("notify", true)));
            notif.addView(notifySwitches[i]);
        }
        LinearLayout beforeRow = new LinearLayout(this); beforeRow.setOrientation(LinearLayout.HORIZONTAL);
        beforeRow.setGravity(Gravity.CENTER_VERTICAL);
        beforeRow.addView(tv("تنبيه قبل الصلاة (دقائق، 0 للإيقاف)", 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        EditText beforeInput = numInput(String.valueOf(prefs.getInt("notify_before", 0)));
        beforeRow.addView(beforeInput, new LinearLayout.LayoutParams(dp(80), -2));
        notif.addView(beforeRow);
        LinearLayout afterRow = new LinearLayout(this); afterRow.setOrientation(LinearLayout.HORIZONTAL);
        afterRow.setGravity(Gravity.CENTER_VERTICAL);
        afterRow.addView(tv("تذكير بعد الصلاة (دقائق، 0 للإيقاف)", 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        EditText afterInput = numInput(String.valueOf(prefs.getInt("notify_after", 0)));
        afterRow.addView(afterInput, new LinearLayout.LayoutParams(dp(80), -2));
        notif.addView(afterRow);
        notif.addView(tv("الإشعارات مكتوبة فقط بدون صوت، كما طلبت.", 13, GREEN2, true));
        if (Build.VERSION.SDK_INT >= 31) {
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null && !am.canScheduleExactAlarms()) {
                Button exactBtn = ghostBtn("السماح بالمنبهات الدقيقة لمواقيت الصلاة");
                exactBtn.setOnClickListener(v -> {
                    try {
                        Intent intent = new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                        intent.setData(Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    } catch (Exception e) { toast("افتح إعدادات التطبيق واسمح بالمنبهات الدقيقة"); }
                });
                notif.addView(exactBtn);
            }
        }
        body.addView(notif);

        LinearLayout pointsCard = card();
        pointsCard.addView(tv("قيم النقاط (قابلة للتعديل)", 16, GREEN2, true));
        String[][] pointDefs = {
            {"prayer", "الصلاة المفروضة", "20"}, {"jamaah", "إضافة الجماعة", "5"},
            {"adhkar", "أذكار الصباح/المساء", "10"}, {"quran", "تحقيق الورد القرآني", "15"},
            {"dhikr", "تحقيق هدف ذكر إضافي", "5"}, {"nafl_rakah", "كل ركعة نافلة", "2"},
        };
        EditText[] pointInputs = new EditText[pointDefs.length];
        for (int i = 0; i < pointDefs.length; i++) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(tv(pointDefs[i][1], 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
            pointInputs[i] = numInput(String.valueOf(pts(pointDefs[i][0], Integer.parseInt(pointDefs[i][2]))));
            row.addView(pointInputs[i], new LinearLayout.LayoutParams(dp(80), -2));
            pointsCard.addView(row);
        }
        LinearLayout dhikrGoalRow = new LinearLayout(this); dhikrGoalRow.setOrientation(LinearLayout.HORIZONTAL);
        dhikrGoalRow.setGravity(Gravity.CENTER_VERTICAL);
        dhikrGoalRow.addView(tv("هدف الذكر الإضافي اليومي", 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        EditText dhikrGoalInput = numInput(String.valueOf(prefs.getInt("dhikr_goal", 100)));
        dhikrGoalRow.addView(dhikrGoalInput, new LinearLayout.LayoutParams(dp(80), -2));
        pointsCard.addView(dhikrGoalRow);
        body.addView(pointsCard);

        Button save = primaryBtn("حفظ الإعدادات");
        save.setOnClickListener(v -> {
            SharedPreferences.Editor e = prefs.edit();
            // manual coordinates win if changed from stored
            try {
                double la = Double.parseDouble(latInput.getText().toString().trim());
                double ln = Double.parseDouble(lngInput.getText().toString().trim());
                if (Math.abs(la - lat()) > 0.0001 || Math.abs(ln - lng()) > 0.0001) {
                    e.putString("city", "موقع مخصص").putFloat("lat", (float) la).putFloat("lng", (float) ln);
                } else {
                    Object[] c = Content.CITIES[citySpinner.getSelectedItemPosition()];
                    e.putString("city", (String) c[0])
                     .putFloat("lat", ((Number) c[1]).floatValue())
                     .putFloat("lng", ((Number) c[2]).floatValue());
                }
            } catch (Exception ex) {
                Object[] c = Content.CITIES[citySpinner.getSelectedItemPosition()];
                e.putString("city", (String) c[0])
                 .putFloat("lat", ((Number) c[1]).floatValue())
                 .putFloat("lng", ((Number) c[2]).floatValue());
            }
            e.putInt("method", methodSpinner.getSelectedItemPosition());
            e.putInt("asr", asrSpinner.getSelectedItemPosition() == 1 ? 2 : 1);
            for (int i = 0; i < 6; i++) e.putInt("adj_" + i, parseIntSafe(adjInputs[i], 0));
            for (int i : TRACKED) e.putBoolean("notify_" + i, notifySwitches[i].isChecked());
            e.putInt("notify_before", Math.max(0, parseIntSafe(beforeInput, 0)));
            e.putInt("notify_after", Math.max(0, parseIntSafe(afterInput, 0)));
            e.putBoolean("notify_sound", false);
            for (int i = 0; i < pointDefs.length; i++)
                e.putInt("pts_" + pointDefs[i][0], Math.max(0, parseIntSafe(pointInputs[i], Integer.parseInt(pointDefs[i][2]))));
            e.putInt("dhikr_goal", Math.max(1, parseIntSafe(dhikrGoalInput, 100)));
            e.apply();
            PrayerScheduler.scheduleAll(this);
            toast("تم الحفظ ✓");
            showTab(0);
        });
        LinearLayout saveWrap = card(); saveWrap.addView(save); body.addView(saveWrap);

        LinearLayout backup = card();
        backup.addView(tv("النسخ الاحتياطي والخصوصية", 16, GREEN2, true));
        backup.addView(tv("بياناتك على جهازك فقط. صدّر نسخة JSON للاحتفاظ بها أو نقلها لجهاز آخر.", 12, MUTED, false));
        Button exportBtn = ghostBtn("تصدير نسخة احتياطية JSON");
        exportBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "noor-backup.json");
            startActivityForResult(intent, 41);
        });
        backup.addView(exportBtn);
        Button importBtn = ghostBtn("استعادة نسخة احتياطية");
        importBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.setType("application/json");
            startActivityForResult(intent, 42);
        });
        backup.addView(importBtn);
        Button wipe = ghostBtn("مسح كل بيانات التطبيق");
        wipe.setTextColor(Color.RED);
        wipe.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("مسح البيانات")
                .setMessage("سيتم حذف كل سجلات عباداتك ونقاطك وإنجازاتك نهائياً. هل أنت متأكد؟")
                .setPositiveButton("نعم، امسح", (d, w) -> { db.wipeAll(); toast("مُسحت البيانات"); showTab(0); })
                .setNegativeButton("إلغاء", null)
                .show());
        backup.addView(wipe);
        body.addView(backup);
        return scroll(page);
    }

    void useGps() {
        if (checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") != 0
                && checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION") != 0) {
            requestPermissions(new String[]{"android.permission.ACCESS_COARSE_LOCATION"}, 7);
            toast("اسمح بالموقع ثم اضغط الزر مرة أخرى");
            return;
        }
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            Location loc = null;
            for (String provider : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (loc == null || l.getTime() > loc.getTime())) loc = l;
            }
            if (loc == null) { toast("تعذر تحديد الموقع الآن، جرّب تفعيل GPS"); return; }
            prefs.edit().putString("city", "موقعي الحالي")
                    .putFloat("lat", (float) loc.getLatitude())
                    .putFloat("lng", (float) loc.getLongitude()).apply();
            PrayerScheduler.scheduleAll(this);
            toast("حُدّد موقعك ✓");
            showTab(0);
        } catch (Exception e) { toast("تعذر تحديد الموقع"); }
    }

    // ---------- backup export/import ----------
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (requestCode == 41) {
                JSONObject root = new JSONObject();
                root.put("app", "noor"); root.put("version", 2);
                root.put("logs", tableToJson("logs"));
                root.put("points_tx", tableToJson("points_tx"));
                root.put("achievements", tableToJson("achievements"));
                root.put("bookmarks", tableToJson("bookmarks"));
                root.put("favorites", tableToJson("favorites"));
                root.put("custom_nawafil", tableToJson("custom_nawafil"));
                JSONObject settings = new JSONObject();
                for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) settings.put(e.getKey(), e.getValue());
                root.put("settings", settings);
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    out.write(root.toString().getBytes(StandardCharsets.UTF_8));
                }
                toast("صُدّرت النسخة الاحتياطية ✓");
            } else if (requestCode == 42) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        getContentResolver().openInputStream(uri), StandardCharsets.UTF_8))) {
                    String line; while ((line = reader.readLine()) != null) sb.append(line);
                }
                JSONObject root = new JSONObject(sb.toString());
                if (!"noor".equals(root.optString("app"))) { toast("ملف غير صالح"); return; }
                db.wipeAll();
                jsonToTable(root.optJSONArray("logs"), "logs");
                jsonToTable(root.optJSONArray("points_tx"), "points_tx");
                jsonToTable(root.optJSONArray("achievements"), "achievements");
                jsonToTable(root.optJSONArray("bookmarks"), "bookmarks");
                jsonToTable(root.optJSONArray("favorites"), "favorites");
                jsonToTable(root.optJSONArray("custom_nawafil"), "custom_nawafil");
                JSONObject settings = root.optJSONObject("settings");
                if (settings != null) {
                    SharedPreferences.Editor e = prefs.edit();
                    java.util.Iterator<String> keys = settings.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        Object v = settings.get(k);
                        if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                        else if (v instanceof Integer) e.putInt(k, (Integer) v);
                        else if (v instanceof Long) e.putLong(k, (Long) v);
                        else if (v instanceof Double) e.putFloat(k, ((Double) v).floatValue());
                        else if (v instanceof String) e.putString(k, (String) v);
                    }
                    e.apply();
                }
                PrayerScheduler.scheduleAll(this);
                toast("استُعيدت النسخة الاحتياطية ✓");
                showTab(0);
            }
        } catch (Exception e) { toast("حدث خطأ: " + e.getMessage()); }
    }

    JSONArray tableToJson(String table) throws Exception {
        JSONArray arr = new JSONArray();
        Cursor c = db.getReadableDatabase().query(table, null, null, null, null, null, null);
        while (c.moveToNext()) {
            JSONObject row = new JSONObject();
            for (int i = 0; i < c.getColumnCount(); i++) {
                String name = c.getColumnName(i);
                if (c.getType(i) == Cursor.FIELD_TYPE_INTEGER) row.put(name, c.getLong(i));
                else if (c.getType(i) == Cursor.FIELD_TYPE_FLOAT) row.put(name, c.getDouble(i));
                else row.put(name, c.getString(i));
            }
            arr.put(row);
        }
        c.close();
        return arr;
    }
    void jsonToTable(JSONArray arr, String table) throws Exception {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject row = arr.getJSONObject(i);
            android.content.ContentValues v = new android.content.ContentValues();
            java.util.Iterator<String> keys = row.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (k.equals("id")) continue;
                Object val = row.get(k);
                if (val instanceof Number) v.put(k, ((Number) val).longValue());
                else v.put(k, String.valueOf(val));
            }
            db.getWritableDatabase().insertWithOnConflict(table, null, v,
                    android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE);
        }
    }
}
