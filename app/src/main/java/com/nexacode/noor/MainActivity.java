package com.nexacode.noor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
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
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
    int GREEN, GREEN2, GOLD, BG, CARD, INK, MUTED, HAIR, SOFT, TRACK;
    Typeface FACE, AMIRI;
    LinearLayout[] navItems = new LinearLayout[6];
    ImageView[] navIcons = new ImageView[6];
    TextView[] navLabels = new TextView[6];
    static final String[] TAB_LABELS = {"الرئيسية", "عباداتي", "إحصاءات", "نوافلي", "القرآن", "المزيد"};
    static final int[] TAB_ICONS = {R.drawable.ic_nav_home, R.drawable.ic_nav_check, R.drawable.ic_nav_stats,
            R.drawable.ic_nav_moon, R.drawable.ic_nav_book, R.drawable.ic_nav_more};
    SharedPreferences prefs;
    Db db;
    FrameLayout content;
    LinearLayout nav;
    Handler handler = new Handler();
    Runnable ticker, pendingTicker;
    SensorManager sensorManager;
    SensorEventListener compassListener;
    final Map<String, int[]> adhkarProgress = new HashMap<>();
    List<List<String>> quran; // surah -> ayahs
    int currentTab = 0;

    static final String[] PRAYER_KEYS = {"fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"};
    static final int[] TRACKED = {0, 2, 3, 4, 5};

    @Override protected void onCreate(Bundle saved) {
        prefs = getSharedPreferences("noor", MODE_PRIVATE);
        setTheme(isDark() ? R.style.AppThemeDark : R.style.AppTheme);
        super.onCreate(saved);
        db = new Db(this);
        applyPalette();
        if (Build.VERSION.SDK_INT >= 26) {
            try { FACE = getResources().getFont(R.font.plex); } catch (Exception ignored) {}
            try { AMIRI = getResources().getFont(R.font.amiri); } catch (Exception ignored) {}
        }
        applyWindowTheme();
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(BG);
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        View hairline = new View(this);
        hairline.setBackgroundColor(HAIR);
        root.addView(hairline, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(CARD);
        root.addView(nav, new LinearLayout.LayoutParams(-1, dp(62)));
        buildNav();
        setContentView(root);
        try { migrateExtraDhikr(); } catch (Throwable ignored) { }
        showTab(0);
        openAdhkarFromIntent(getIntent());
        openAdhanFromIntent(getIntent());
        PrayerScheduler.scheduleAll(this);
        checkAchievements(false);
    }

    boolean isDark() { return prefs.getBoolean("dark", false); }

    Typeface face(boolean bold) {
        if (FACE == null) return bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
        return Typeface.create(FACE, bold ? Typeface.BOLD : Typeface.NORMAL);
    }
    Typeface amiri() { return AMIRI == null ? Typeface.SERIF : AMIRI; }

    void applyWindowTheme() {
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(CARD);
        if (Build.VERSION.SDK_INT >= 23) {
            View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (isDark()) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            decor.setSystemUiVisibility(flags);
        }
    }

    void buildNav() {
        nav.removeAllViews();
        for (int i = 0; i < navItems.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, dp(8), 0, dp(6));
            ImageView ic = new ImageView(this);
            ic.setImageResource(TAB_ICONS[i]);
            ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(22), dp(22));
            ilp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(ic, ilp);
            TextView lb = new TextView(this);
            lb.setText(TAB_LABELS[i]);
            lb.setTextSize(10f);
            lb.setTypeface(face(false));
            lb.setSingleLine(true);
            lb.setGravity(Gravity.CENTER);
            lb.setIncludeFontPadding(false);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
            llp.gravity = Gravity.CENTER_HORIZONTAL;
            llp.topMargin = dp(5);
            item.addView(lb, llp);
            item.setOnClickListener(v -> showTab(idx));
            nav.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
            navItems[i] = item; navIcons[i] = ic; navLabels[i] = lb;
        }
    }
    void applyPalette() {
        boolean dark = isDark();
        GREEN = Color.parseColor(dark ? "#3FBF9B" : "#0E7C66");
        GREEN2 = GREEN;
        GOLD = GREEN;
        BG = Color.parseColor(dark ? "#0B0F0E" : "#FAFAFA");
        CARD = Color.parseColor(dark ? "#161B1A" : "#FFFFFF");
        INK = Color.parseColor(dark ? "#F2F4F3" : "#17191B");
        MUTED = Color.parseColor(dark ? "#98A29E" : "#6E7478");
        HAIR = Color.parseColor(dark ? "#242B29" : "#ECEEED");
        SOFT = Color.parseColor(dark ? "#17302A" : "#E7F2EE");
        TRACK = Color.parseColor(dark ? "#232B29" : "#E9EDEB");
    }
    @Override protected void onDestroy() { super.onDestroy(); stopTicker(); stopCompass(); }
    @Override protected void onPause() { super.onPause(); if (ticker != null) handler.removeCallbacks(ticker); }
    /** A tap on an adhkar reminder lands on that reminder's own page. */
    void openAdhkarFromIntent(Intent intent) {
        try {
            if (intent == null) return;
            final String section = intent.getStringExtra("open_adhkar");
            if (section == null || section.length() == 0) return;
            intent.removeExtra("open_adhkar");
            content.post(() -> open(() -> adhkarDetailView(sectionByTitle(section), null), "adhkar:" + section));
        } catch (Throwable ignored) { }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openAdhkarFromIntent(intent);
        openAdhanFromIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        if (ticker != null) handler.post(ticker);
        // Coming back from the exact-alarm settings page: re-arm the alarms so they are exact now.
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
                boolean exact = am != null && am.canScheduleExactAlarms();
                if (exact != lastExactGranted) {
                    lastExactGranted = exact;
                    PrayerScheduler.scheduleAll(this);
                }
            } catch (Throwable ignored) { }
        }
    }

    boolean lastExactGranted = true;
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
    interface Screen { View build(); }

    final java.util.ArrayList<Screen> history = new java.util.ArrayList<>();
    Screen currentScreen;
    boolean backVisible = false;
    CompassView currentCompass;

    String prevKey = "";
    String curKey = "", pendingKey = "";
    int curScroll = 0;

    int scrollPosOf(ViewGroup g) {
        if (g == null || g.getChildCount() == 0) return 0;
        View c0 = g.getChildAt(0);
        return c0 instanceof ScrollView ? ((ScrollView) c0).getScrollY() : 0;
    }

    void mount(View v) {
        // A refresh of the page you are already on must not move you: the old scroll is carried
        // over, and only a real move between pages gets the short fade.
        String key = pendingKey == null ? "" : pendingKey;
        pendingKey = null;
        int live = scrollPosOf(content);
        int keep = (key.length() > 0 && key.equals(curKey)) ? live : 0;
        curScroll = live;
        stopTicker(); stopCompass(); content.removeAllViews(); content.addView(v);
        curKey = key;
        if (keep > 0 && v instanceof ScrollView) {
            final int ky = keep;
            ((ScrollView) v).scrollTo(0, ky);
            v.post(() -> { if (v instanceof ScrollView) ((ScrollView) v).scrollTo(0, ky); });
        } else if (keep == 0 && !key.equals("")) {
            // same page, top of the page: nothing to restore
        }
        // No fade, no slide: a page either is already there or is swapped in fully drawn.
        v.setAlpha(1f);
        v.setTranslationY(0f);
        prevKey = key;
        if (pendingTicker != null) {
            ticker = pendingTicker;
            handler.post(pendingTicker);
            pendingTicker = null;
        }
    }

    void open(Screen s) { open(s, ""); }

    void open(Screen s, String key) {
        if (currentScreen != null) history.add(currentScreen);
        currentScreen = s;
        backVisible = !history.isEmpty();
        pendingKey = key;
        liveUpdate = null;
        View built = s.build();
        mount(built);
    }

    void openAdhanFromIntent(Intent intent) {
        try {
            if (intent == null) return;
            if (!intent.getBooleanExtra("open_adhan", false)) return;
            intent.removeExtra("open_adhan");
            content.post(() -> open(() -> adhanView(), "adhan"));
        } catch (Throwable ignored) { }
    }
    void replaceScreen(Screen s) { replaceScreen(s, ""); }

    void replaceScreen(Screen s, String key) {
        currentScreen = s;
        backVisible = !history.isEmpty();
        pendingKey = key;
        liveUpdate = null;
        View built = s.build();
        mount(built);
    }

    void goBack() {
        if (history.isEmpty()) return;
        currentScreen = history.remove(history.size() - 1);
        backVisible = !history.isEmpty();
        mount(currentScreen.build());
    }

    @Override public void onBackPressed() {
        if (!history.isEmpty()) { goBack(); return; }
        if (currentTab != 0) { showTab(0); return; }
        super.onBackPressed();
    }
    String wirdUnit() {
        String[] units = {"صفحة", "آية", "جزء", "دقيقة"};
        return units[Math.max(0, Math.min(3, prefs.getInt("quran_unit", 0)))];
    }

    void showTab(int idx) {
        currentTab = idx;
        for (int i = 0; i < navItems.length; i++) {
            if (navItems[i] == null) continue;
            int c = (i == idx) ? GREEN : MUTED;
            navIcons[i].setColorFilter(c, PorterDuff.Mode.SRC_IN);
            navLabels[i].setTextColor(c);
            navLabels[i].setTypeface(face(i == idx));
        }
        history.clear();
        backVisible = false;
        switch (idx) {
            case 0: currentScreen = this::homeView; break;
            case 1: currentScreen = this::trackerView; break;
            case 2: currentScreen = this::statsView; break;
            case 3: currentScreen = this::nawafilView; break;
            case 4:
                // The tab opens the index so he picks the surah; the reader is one tap further in.
                currentScreen = this::quranHomeView;
                break;
            default: currentScreen = this::moreView; break;
        }
        pendingKey = "tab:" + idx;
        liveUpdate = null;
        View built = currentScreen.build();
        mount(built);
    }    /** The live screen's in-place updater; a refresh runs this instead of rebuilding. */
    Runnable liveUpdate;

    // Widgets kept alive so a change repaints only what changed.
    final TextView[] homeAdhkarSubs = new TextView[3];
    final TextView[] homeAdhkarDots = new TextView[3];
    final TextView[] homeCells = new TextView[5];
    final TextView[] homeCellNames = new TextView[5];
    final TextView[] homeCellTimes = new TextView[5];
    TextView homeWirdVal, homePct;
    BarView homeBar, homeWirdBar;

    void paintDot(TextView dot, boolean done) {
        if (dot == null) return;
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(done ? GREEN : Color.TRANSPARENT);
        d.setStroke(dp(2), done ? GREEN : MUTED);
        dot.setBackground(d);
        dot.setText(done ? "✓" : "");
        dot.setTextColor(Color.WHITE);
        dot.setTextSize(12);
        dot.setGravity(Gravity.CENTER);
    }

    /** Repaints the home screen from the database, touching only the widgets that carry state. */
    void updateHome() {
        String today = Db.today();
        for (int k = 0; k < 5; k++) {
            int idx = TRACKED[k];
            boolean done = db.getLog(today, "prayer", PRAYER_KEYS[idx]) > 0;
            paintDot(homeCells[k], done);
            if (homeCellNames[k] != null) homeCellNames[k].setTextColor(done ? MUTED : INK);
        }
        for (int k = 0; k < 3; k++) {
            String key = k == 0 ? "morning" : k == 1 ? "evening" : "sleep";
            boolean done = db.getLog(today, "adhkar", key) > 0;
            if (homeAdhkarSubs[k] != null)
                homeAdhkarSubs[k].setText(done ? "مكتملة · +" + pts("adhkar", 10) + " نقطة"
                        : k == 2 ? "قبل النوم" : "لم تكتمل بعد");
            paintDot(homeAdhkarDots[k], done);
        }
        int pages = db.getLog(today, "quran_pages", "pages");
        int goal = prefs.getInt("quran_goal", 10);
        if (homeWirdVal != null) homeWirdVal.setText(pages + " / " + goal);
        if (homeWirdBar != null) homeWirdBar.setRatio(goal <= 0 ? 0 : Math.min(1f, (float) pages / goal));
        float ratio = dayProgressRatio(today);
        if (homePct != null) homePct.setText(Math.round(ratio * 100) + "%");
        if (homeBar != null) homeBar.setRatio(ratio);
    }

    void refresh() {
        if (liveUpdate != null) {
            try { liveUpdate.run(); return; } catch (Throwable ignored) { }
        }
        showTab(currentTab);
    }

    // ---------- UI helpers ----------
    TextView tv(String text, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        t.setTypeface(face(bold));
        t.setLineSpacing(0, 1.35f);
        return t;
    }    GradientDrawable rounded(int color, int radius) {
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
        c.setBackground(rounded(CARD, 18));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(16), dp(6), dp(16), dp(6));
        c.setLayoutParams(lp);
        c.setElevation(dp(2));
        return c;
    }
    LinearLayout cardFlat() {
        LinearLayout c = card();
        c.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return c;
    }    ScrollView scroll(LinearLayout inner) {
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
    TextView headerSub;

    LinearLayout header(String title, String subtitle) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(20), dp(14), dp(20), dp(4));
        if (backVisible) {
            ImageView back = new ImageView(this);
            back.setImageResource(R.drawable.ic_back);
            back.setColorFilter(INK, PorterDuff.Mode.SRC_IN);
            back.setBackground(rounded(SOFT, RADIUS));
            back.setPadding(dp(9), dp(9), dp(9), dp(9));
            back.setOnClickListener(v -> goBack());
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(38), dp(38));
            blp.setMarginEnd(dp(12));
            h.addView(back, blp);
        }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(title, 21, INK, true));
        headerSub = null;
        if (subtitle != null) {
            TextView sub = tv(subtitle, 12, MUTED, false);
            sub.setPadding(0, dp(3), 0, 0);
            col.addView(sub);
            headerSub = sub;
        }
        h.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        return h;
    }    LinearLayout pageWithHeader(String title, String subtitle) {
        LinearLayout page = column();
        page.setPadding(0, 0, 0, dp(16));
        page.addView(header(title, subtitle));
        return page;
    }
    Button primaryBtn(String text) {
        Button b = new Button(this);
        b.setText(text); b.setTextSize(13); b.setTextColor(Color.WHITE);
        b.setTypeface(face(true));
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(rounded(GREEN, RADIUS));
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        b.setMinimumHeight(dp(BTN_H));
        b.setMinimumWidth(0);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return b;
    }    Button ghostBtn(String text) {
        Button b = new Button(this);
        b.setText(text); b.setTextSize(13); b.setTextColor(GREEN);
        b.setTypeface(face(true));
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(rounded(SOFT, RADIUS));
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        b.setMinimumHeight(dp(BTN_H));
        b.setMinimumWidth(0);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return b;
    }

    static final int CHIP_H = 36, BTN_H = 42, RADIUS = 12;

    TextView pill(String text, boolean solid) {
        TextView t = tv(text, 12, solid ? Color.WHITE : GREEN, true);
        t.setBackground(rounded(solid ? GREEN : SOFT, RADIUS));
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(CHIP_H)));
        return t;
    }

    View hair() {
        View v = new View(this);
        v.setBackgroundColor(HAIR);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        return v;
    }

    TextView checkDot(boolean done) {
        TextView t = new TextView(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(done ? GREEN : Color.TRANSPARENT);
        d.setStroke(dp(2), done ? GREEN : MUTED);
        t.setBackground(d);
        t.setText(done ? "✓" : "");
        t.setTextColor(Color.WHITE);
        t.setTextSize(12);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    LinearLayout tile(String label, View.OnClickListener l) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = rounded(CARD, RADIUS);
        bg.setStroke(dp(1), HAIR);
        t.setBackground(bg);
        TextView lbl = tv(label, 12.5f, INK, false);
        lbl.setGravity(Gravity.CENTER);
        lbl.setSingleLine(true);
        lbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(lbl);
        t.setOnClickListener(l);
        return t;
    }

    LinearLayout rowWrap() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    class BarView extends View {
        float frac;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        BarView(Context ctx, float frac) { super(ctx); this.frac = frac; }
        void setRatio(float f) {
            if (Math.abs(f - frac) < 0.001f) return;
            frac = f;
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setColor(TRACK);
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2f, h / 2f, paint);
            float fw = Math.max(0f, Math.min(1f, frac)) * w;
            if (fw > 0) {
                paint.setColor(GREEN);
                canvas.drawRoundRect(new RectF(0, 0, Math.max(fw, h), h), h / 2f, h / 2f, paint);
            }
        }
    }    /** Wraps a clock, date or number run so the Arabic RTL context cannot reorder it. */
    static String ltr(String s) { return "\u2066" + s + "\u2069"; }

    void vibrate(long ms) {
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null) v.vibrate(ms);
    }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    String hijriDate() {
        try {
            IslamicCalendar ic = new IslamicCalendar();
            ic.setCalculationType(IslamicCalendar.CalculationType.ISLAMIC_UMALQURA);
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
        LinearLayout page = column();
        page.addView(header("السلام عليكم", gregDate() + "  •  " + hijriDate()));
        LinearLayout body = column();
        body.setPadding(0, dp(2), 0, dp(10));
        page.addView(body);
        final String today = Db.today();
        final double[] times = timesFor(Calendar.getInstance());
        int nextIdx = nextPrayerIndex(times);

        // ---- next prayer ----
        LinearLayout next = card();
        next.setPadding(dp(18), dp(15), dp(18), dp(15));
        LinearLayout top = rowWrap();
        top.addView(tv("الصلاة القادمة", 12, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(tv("📍 " + city(), 12, MUTED, false));
        next.addView(top);

        final TextView nextName = tv("", 18, INK, true);
        final TextView nextTime = tv("", 29, INK, true);
        LinearLayout nameRow = rowWrap();
        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        nameCol.addView(nextName);
        nameCol.addView(tv("مواقيت " + method().nameAr, 11, MUTED, false));
        nameRow.addView(nameCol, new LinearLayout.LayoutParams(0, -2, 1));
        nameRow.addView(nextTime);
        next.addView(nameRow);

        final TextView nextIn = pill("", true);
        LinearLayout bot = rowWrap();
        bot.setPadding(0, dp(10), 0, 0);
        bot.addView(nextIn, new LinearLayout.LayoutParams(-2, dp(CHIP_H)));
        TextView sunrise = tv("الشروق " + PrayerTimes.format(times[1]), 12, MUTED, false);
        sunrise.setGravity(Gravity.END);
        bot.addView(sunrise, new LinearLayout.LayoutParams(0, -2, 1));
        next.addView(bot);
        body.addView(next);

        // ---- five prayers in one row ----
        LinearLayout strip = card();
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(dp(6), dp(6), dp(6), dp(6));
        int k0 = 0;
        for (int i : TRACKED) {
            final int idx = i;
            boolean done = db.getLog(today, "prayer", PRAYER_KEYS[i]) > 0;
            boolean active = i == nextIdx;
            final int slotIdx = k0;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, dp(9), 0, dp(9));
            if (active) cell.setBackground(rounded(SOFT, 13));
            cell.addView(tv(PrayerTimes.NAMES_AR[i], 12, active ? GREEN : INK, active));
            TextView tm = tv(PrayerTimes.format(times[i]), 12.5f, active ? GREEN : MUTED, active);
            tm.setPadding(0, dp(3), 0, dp(4));
            cell.addView(tm);
            TextView mark = checkDot(done);
            if (active && !done) {
                GradientDrawable ring = new GradientDrawable();
                ring.setShape(GradientDrawable.OVAL);
                ring.setColor(Color.TRANSPARENT);
                ring.setStroke(dp(2), GREEN);
                mark.setBackground(ring);
            }
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(18), dp(18));
            mlp.gravity = Gravity.CENTER_HORIZONTAL;
            cell.addView(mark, mlp);
            cell.setOnClickListener(v -> { togglePrayer(idx); refresh(); });
            int slot = k0;
            homeCells[slotIdx] = mark;
            homeCellNames[slotIdx] = (TextView) cell.getChildAt(0);
            homeCellTimes[slotIdx] = tm;
            strip.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            k0++;
        }
        body.addView(strip);

        // ---- two progress cards ----
        LinearLayout duo = new LinearLayout(this);
        duo.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams duoLp = new LinearLayout.LayoutParams(-1, -2);
        duoLp.setMargins(dp(12), dp(4), dp(12), dp(4));
        duo.setLayoutParams(duoLp);

        float ratio = dayProgressRatio(today);
        LinearLayout c1 = cardFlat();
        c1.addView(tv("إنجاز اليوم", 12, MUTED, false));
        homePct = tv(Math.round(ratio * 100) + "%", 22, INK, true);
        c1.addView(homePct);
        BarView b1 = new BarView(this, ratio);
        homeBar = b1;
        LinearLayout.LayoutParams blp1 = new LinearLayout.LayoutParams(-1, dp(6));
        blp1.topMargin = dp(10);
        c1.addView(b1, blp1);

        int goal = prefs.getInt("quran_goal", 10);
        int pages = db.getLog(today, "quran_pages", "pages");
        float wratio = goal <= 0 ? 0 : Math.min(1f, (float) pages / goal);
        LinearLayout c2 = cardFlat();
        c2.addView(tv("الورد القرآني", 12, MUTED, false));
        TextView pair2 = tv(pages + " / " + goal, 22, INK, true);
        pair2.setTextDirection(View.TEXT_DIRECTION_LTR);
        c2.addView(pair2);
        BarView b2 = new BarView(this, wratio);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, dp(6));
        blp2.topMargin = dp(10);
        c2.addView(b2, blp2);

        LinearLayout.LayoutParams half1 = new LinearLayout.LayoutParams(0, -2, 1);
        half1.setMargins(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, -2, 1);
        half2.setMargins(dp(4), 0, dp(4), 0);
        duo.addView(c1, half1);
        duo.addView(c2, half2);
        c1.setOnClickListener(v -> showTab(1));
        c2.setOnClickListener(v -> showTab(4));
        body.addView(duo);

        // ---- hadith of the day ----
        int dayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        LinearLayout hadith = card();
        hadith.addView(tv("حديث اليوم", 12, MUTED, false));
        TextView quote = new TextView(this);
        quote.setText("«" + Content.DAILY[dayOfYear % Content.DAILY.length] + "»");
        quote.setTextSize(15);
        quote.setTextColor(INK);
        quote.setTypeface(amiri());
        quote.setLineSpacing(dp(3), 1.5f);
        quote.setGravity(Gravity.CENTER);
        quote.setPadding(0, dp(8), 0, dp(8));
        hadith.addView(quote);
        hadith.addView(tv(Content.DUAS[dayOfYear % Content.DUAS.length], 12, MUTED, false));
        body.addView(hadith);

        // ---- adhkar ----
        LinearLayout adhkar = card();
        adhkar.setPadding(dp(16), dp(2), dp(16), dp(2));
        adhkar.addView(adhkarRow(true, today));
        adhkar.addView(hair());
        adhkar.addView(adhkarRow(false, today));
        adhkar.addView(hair());
        adhkar.addView(sleepRow(today));
        body.addView(adhkar);

        // ---- quick tools ----
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, -2);
        qlp.setMargins(dp(12), dp(6), dp(12), dp(6));
        quick.setLayoutParams(qlp);
        String[] quickLabels = {"المسبحة", "القبلة", "الأذكار"};
        View.OnClickListener[] quickClicks = {
                v -> open(() -> tasbihView()), v -> open(() -> qiblaView()), v -> open(() -> adhkarListView())};
        for (int i = 0; i < 3; i++) {
            LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(0, dp(48), 1);
            qp.setMargins(dp(4), 0, dp(4), 0);
            quick.addView(tile(quickLabels[i], quickClicks[i]), qp);
        }
        body.addView(quick);

        TextView foot = tv("نُور · صدقة جارية — بلا إعلانات وبلا إنترنت", 11, MUTED, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(16), 0, dp(4));
        body.addView(foot);

        Runnable update = new Runnable() {
            @Override public void run() {
                fillNextPrayer(nextName, nextTime, nextIn);
                handler.postDelayed(this, 20000);
            }
        };
        fillNextPrayer(nextName, nextTime, nextIn);
        pendingTicker = update;
        liveUpdate = this::updateHome;
        return scroll(page);
    }

    void fillNextPrayer(TextView name, TextView time, TextView in) {
        Calendar now = Calendar.getInstance();
        double[] today = timesFor(now);
        double nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60.0;
        int idx = -1;
        for (int i = 0; i < 6; i++) { if (i == 1) continue; if (today[i] > nowMin) { idx = i; break; } }
        double[] src = today;
        boolean tomorrow = false;
        double remain;
        if (idx == -1) {
            Calendar tm = (Calendar) now.clone();
            tm.add(Calendar.DAY_OF_MONTH, 1);
            src = timesFor(tm);
            idx = 0;
            tomorrow = true;
            remain = (24 * 60 - nowMin) + src[0];
        } else {
            remain = today[idx] - nowMin;
        }
        name.setText(PrayerTimes.NAMES_AR[idx]);
        time.setText(PrayerTimes.format(src[idx]));
        long mins = Math.max(0, Math.round(remain));
        String span = mins >= 60 ? (mins / 60) + " س " + (mins % 60) + " د" : mins + " دقيقة";
        in.setText(tomorrow ? "غداً · بعد " + span : "بعد " + span);
    }

    int nextPrayerIndex(double[] times) {
        Calendar now = Calendar.getInstance();
        double nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        for (int i = 0; i < 6; i++) { if (i == 1) continue; if (times[i] > nowMin) return i; }
        return 0;
    }

    View adhkarRow(boolean morning, final String today) {
        final String key = morning ? "morning" : "evening";
        boolean done = db.getLog(today, "adhkar", key) > 0;
        LinearLayout row = rowWrap();
        row.setPadding(0, dp(12), 0, dp(12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(morning ? "أذكار الصباح" : "أذكار المساء", 15, INK, true));
        col.addView(tv(done ? "مكتملة · +" + pts("adhkar", 10) + " نقطة" : "لم تكتمل بعد", 12, MUTED, false));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView dot = checkDot(done);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(26), dp(26));
        dlp.setMarginStart(dp(10));
        row.addView(dot, dlp);
        homeAdhkarSubs[morning ? 0 : 1] = (TextView) col.getChildAt(1);
        homeAdhkarDots[morning ? 0 : 1] = dot;
        dot.setOnClickListener(v -> {
            if (db.getLog(today, "adhkar", key) > 0) {
                db.deleteLog(today, "adhkar", key);
                db.revoke(today, "adhkar", key);
            } else {
                db.setLog(today, "adhkar", key, 1);
                db.award(today, "adhkar", key, pts("adhkar", 10));
                afterWorship("تقبل الله ✓ +" + pts("adhkar", 10) + " نقطة");
            }
            refresh();
        });
        row.setOnClickListener(v -> open(() -> adhkarDetailView(Content.ADHKAR[morning ? 0 : 1], key)));
        return row;
    }

    /** أذكار النوم straight from the home card, so he never has to hunt for it. */
    View sleepRow(final String today) {
        boolean done = db.getLog(today, "adhkar", "sleep") > 0;
        LinearLayout row = rowWrap();
        row.setPadding(0, dp(12), 0, dp(12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv("أذكار النوم", 15, INK, true));
        col.addView(tv(done ? "مكتملة · +" + pts("adhkar", 10) + " نقطة" : "قبل النوم", 12, MUTED, false));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView sub = (TextView) col.getChildAt(1);
        final TextView dot = checkDot(done);
        row.addView(dot, new LinearLayout.LayoutParams(dp(26), dp(26)));
        dot.setOnClickListener(v -> {
            if (db.getLog(today, "adhkar", "sleep") > 0) {
                db.deleteLog(today, "adhkar", "sleep");
                db.revoke(today, "adhkar", "sleep");
            } else {
                db.setLog(today, "adhkar", "sleep", 1);
                db.award(today, "adhkar", "sleep", pts("adhkar", 10));
                afterWorship("تقبل الله ✓ +" + pts("adhkar", 10) + " نقطة");
            }
            refresh();
        });
        homeAdhkarSubs[2] = sub;
        homeAdhkarDots[2] = dot;
        row.setOnClickListener(v -> open(() -> adhkarDetailView(sectionByTitle("أذكار النوم"), "sleep"), "adhkar:أذكار النوم"));
        return row;
    }

    Content.Section sectionByTitle(String title) {
        for (Content.Section s : Content.ADHKAR) if (s.title.equals(title)) return s;
        return Content.ADHKAR[0];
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
            paint.setColor(TRACK);
            canvas.drawArc(rect, 0, 360, false, paint);
            paint.setColor(GREEN);
            canvas.drawArc(rect, -90, 360 * Math.max(0, Math.min(1, ratio)), false, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(GREEN2);
            paint.setTextSize(dp(19)); paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText(label, cx, cy + dp(7), paint);
        }
    }

    // ---------- daily tracker ----------
    View trackerView() {
        LinearLayout page = column();
        page.addView(header("عباداتي", gregDate() + "  •  " + levelName()));
        LinearLayout body = column();
        body.setPadding(0, dp(2), 0, dp(10));
        page.addView(body);
        final String today = Db.today();
        final double[] times = timesFor(Calendar.getInstance());

        LinearLayout prog = card();
        LinearLayout prow = rowWrap();
        prow.addView(tv("إنجاز اليوم", 13, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        prow.addView(pill(db.pointsOn(today) + " نقطة", false));
        prog.addView(prow);
        TextView pct = tv(Math.round(dayProgressRatio(today) * 100) + "%", 20, INK, true);
        pct.setPadding(0, dp(4), 0, dp(0));
        prog.addView(pct);
        BarView pb = new BarView(this, dayProgressRatio(today));
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(-1, dp(6));
        pblp.topMargin = dp(10);
        prog.addView(pb, pblp);
        body.addView(prog);

        LinearLayout prayers = card();
        prayers.setPadding(dp(16), dp(2), dp(16), dp(2));
        for (int k = 0; k < TRACKED.length; k++) {
            if (k > 0) prayers.addView(hair());
            prayers.addView(prayerRow(TRACKED[k], today, times));
        }
        body.addView(prayers);

        LinearLayout adhkar = card();
        adhkar.setPadding(dp(16), dp(2), dp(16), dp(2));
        adhkar.addView(adhkarRow(true, today));
        adhkar.addView(hair());
        adhkar.addView(adhkarRow(false, today));
        adhkar.addView(hair());
        adhkar.addView(sleepRow(today));
        body.addView(adhkar);

        // ---- quran wird ----
        final int goal = prefs.getInt("quran_goal", 10);
        final int pages = db.getLog(today, "quran_pages", "pages");
        LinearLayout wird = card();
        wird.addView(tv("الورد القرآني", 15, INK, true));
        wird.addView(tv("الهدف اليومي " + goal + " " + wirdUnit() + (pages >= goal ? " · حققت الهدف ✓" : ""), 12, MUTED, false));
        LinearLayout wrow = rowWrap();
        wrow.setPadding(0, dp(10), 0, 0);
        TextView wval = tv(pages + " / " + goal, 20, INK, true);
        homeWirdVal = wval;
        wval.setTextDirection(View.TEXT_DIRECTION_LTR);
        wrow.addView(wval, new LinearLayout.LayoutParams(0, -2, 1));
        wird.addView(wrow);
        BarView wb = new BarView(this, goal <= 0 ? 0 : Math.min(1f, (float) pages / goal));
        homeWirdBar = wb;
        LinearLayout.LayoutParams wblp = new LinearLayout.LayoutParams(-1, dp(6));
        wblp.topMargin = dp(8);
        wird.addView(wb, wblp);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, dp(12), 0, 0);
        TextView minus = pill("−1", false);
        TextView plus = pill("+1", true);
        TextView plus5 = pill("+5", false);
        minus.setOnClickListener(v -> { setQuranPages(Math.max(0, db.getLog(Db.today(), "quran_pages", "pages") - 1)); refresh(); });
        plus.setOnClickListener(v -> { setQuranPages(db.getLog(Db.today(), "quran_pages", "pages") + 1); refresh(); });
        plus5.setOnClickListener(v -> { setQuranPages(db.getLog(Db.today(), "quran_pages", "pages") + 5); refresh(); });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, dp(CHIP_H), 1);
        plp.setMargins(dp(4), 0, dp(4), 0);
        btns.addView(minus, plp);
        btns.addView(plus, plp);
        btns.addView(plus5, plp);
        wird.addView(btns);

        LinearLayout unitRow = rowWrap();
        unitRow.setPadding(0, dp(12), 0, 0);
        unitRow.addView(tv("وحدة الهدف", 12, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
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

        LinearLayout goalRow = rowWrap();
        goalRow.setPadding(0, dp(4), 0, 0);
        goalRow.addView(tv("هدفي اليومي", 12, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        final EditText goalInput = new EditText(this);
        goalInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        goalInput.setText(String.valueOf(goal));
        goalInput.setTextColor(INK);
        goalInput.setTypeface(face(false));
        goalInput.setGravity(Gravity.CENTER);
        goalInput.setBackground(rounded(TRACK, 10));
        goalRow.addView(goalInput, new LinearLayout.LayoutParams(dp(64), dp(38)));
        Button saveGoal = ghostBtn("حفظ");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, dp(38));
        slp.setMarginStart(dp(8));
        saveGoal.setOnClickListener(v -> {
            try {
                int g = Math.max(1, Integer.parseInt(goalInput.getText().toString().trim()));
                prefs.edit().putInt("quran_goal", g).apply();
                setQuranPages(db.getLog(Db.today(), "quran_pages", "pages"));
                toast("حُفظ الهدف");
                refresh();
            } catch (Exception e) { toast("أدخل رقماً صحيحاً"); }
        });
        goalRow.addView(saveGoal, slp);
        wird.addView(goalRow);
        body.addView(wird);

        // ---- extra dhikr ----
        LinearLayout extra = card();
        extra.addView(tv("أذكار إضافية", 15, INK, true));
        extra.addView(tv("الهدف " + prefs.getInt("dhikr_goal", 100) + " لكل ذكر · +" + pts("dhikr", 5) + " نقاط", 12, MUTED, false));
        for (int i = 0; i < Content.EXTRA_DHIKR.length; i++) {
            final int idx = i;
            int count = db.getLog(today, "dhikr", Content.EXTRA_DHIKR[i]);
            int dgoal = prefs.getInt("dhikr_goal", 100);
            LinearLayout row = rowWrap();
            row.setPadding(0, dp(10), 0, dp(10));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView dname = tv(Content.EXTRA_DHIKR[i], 14, INK, true);
            dname.setSingleLine(true);
            dname.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(dname);
            TextView dval = tv(count + " / " + dgoal + (count >= dgoal ? " ✓" : ""), 12, count >= dgoal ? GREEN : MUTED, false);
            col.addView(dval);
            extraDhikrVals[i] = dval;
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            TextView tap = pill("+10", false);
            tap.setOnClickListener(v -> { addDhikr(idx, 10); updateExtraDhikr(); });
            TextView one = pill("اذكر", true);
            one.setOnClickListener(v -> { addDhikr(idx, 1); updateExtraDhikr(); });
            row.setOnClickListener(v -> open(() -> adhkarDetailView(sectionByTitle("أذكار إضافية"), null), "adhkar:أذكار إضافية"));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, dp(CHIP_H));
            tlp.setMarginStart(dp(6));
            row.addView(tap, tlp);
            row.addView(one, tlp);
            if (i > 0) extra.addView(hair());
            extra.addView(row);
        }
        body.addView(extra);
        liveUpdate = this::updateTracker;
        return scroll(page);
    }

    View prayerRow(final int i, final String today, double[] times) {
        final boolean done = db.getLog(today, "prayer", PRAYER_KEYS[i]) > 0;
        final boolean jamaah = db.getLog(today, "prayer_jamaah", PRAYER_KEYS[i]) > 0;
        LinearLayout row = rowWrap();
        row.setPadding(0, dp(11), 0, dp(11));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        boolean isNext = i == nextPrayerIndex(times);
        col.addView(tv(PrayerTimes.NAMES_AR[i], 15, isNext && !done ? GREEN : INK, true));
        String meta;
        if (done) {
            long ts = db.getLogTs(today, "prayer", PRAYER_KEYS[i]);
            String at = ltr(new SimpleDateFormat("h:mm a", Locale.US).format(new java.util.Date(ts)));
            meta = at + "  ·  " + PrayerTimes.format(times[i]) + (jamaah ? "  ·  في جماعة" : "");
        } else {
            meta = PrayerTimes.format(times[i]) + "  ·  +" + pts("prayer", 20) + " نقطة";
        }
        TextView metaTv = tv(meta, 12, MUTED, false);
        metaTv.setSingleLine(true);
        metaTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(metaTv);
        final TextView rowName = (TextView) col.getChildAt(0);
        trackerMeta[i] = metaTv;
        trackerName[i] = rowName;
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (done) {
            TextView jam = pill(jamaah ? "جماعة ✓" : "جماعة", jamaah);
            jam.setOnClickListener(v -> {
                if (db.getLog(today, "prayer_jamaah", PRAYER_KEYS[i]) > 0) {
                    db.deleteLog(today, "prayer_jamaah", PRAYER_KEYS[i]);
                    db.revoke(today, "prayer_jamaah", PRAYER_KEYS[i]);
                } else {
                    db.setLog(today, "prayer_jamaah", PRAYER_KEYS[i], 1);
                    db.award(today, "prayer_jamaah", PRAYER_KEYS[i], pts("jamaah", 5));
                    afterWorship("+" + pts("jamaah", 5) + " نقطة للجماعة");
                }
                refresh();
            });
            LinearLayout.LayoutParams jlp = new LinearLayout.LayoutParams(-2, dp(CHIP_H));
            jlp.setMarginEnd(dp(10));
            row.addView(jam, jlp);
        }
        if (isNext && !done) {
            TextView nx = pill("التالية", false);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, dp(CHIP_H));
            nlp.setMarginEnd(dp(8));
            row.addView(nx, nlp);
        }
        TextView dot = checkDot(done);
        row.addView(dot, new LinearLayout.LayoutParams(dp(28), dp(28)));
        trackerDot[i] = dot;
        row.setOnClickListener(v -> { togglePrayer(i); refresh(); });
        return row;
    }

    final java.util.Map<String, TextView> naflMetaViews = new java.util.HashMap<>();
    final TextView[] extraDhikrVals = new TextView[Content.EXTRA_DHIKR.length];

    /** The أذكار إضافية item a compact row counts. */
    Content.Dhikr extraDhikrItem(int i) {
        Content.Section sec = sectionByTitle("أذكار إضافية");
        int k = (i >= 0 && i < Content.EXTRA_DHIKR_SECTION.length) ? Content.EXTRA_DHIKR_SECTION[i] : 0;
        k = Math.max(0, Math.min(sec.items.length - 1, k));
        return sec.items[k];
    }

    /** Carries today's old per-name counts onto the shared key, once, so nothing is lost or doubled. */
    void migrateExtraDhikr() {
        String today = Db.today();
        for (int i = 0; i < Content.EXTRA_DHIKR.length; i++) {
            String oldK = Content.EXTRA_DHIKR[i];
            String newK = extraDhikrItem(i).text;
            int oldV = db.getLog(today, "dhikr", oldK);
            if (oldV <= 0) continue;
            int newV = db.getLog(today, "dhikr", newK);
            if (newV < oldV) db.setLog(today, "dhikr", newK, oldV);
            db.deleteLog(today, "dhikr", oldK);
        }
    }

    /** Repaints the extra-dhikr rows' numbers in place, nothing else. */
    void updateExtraDhikr() {
        String today = Db.today();
        int goal = prefs.getInt("dhikr_goal", 100);
        for (int i = 0; i < Content.EXTRA_DHIKR.length && i < extraDhikrVals.length; i++) {
            TextView v = extraDhikrVals[i];
            if (v == null) continue;
            int c = db.getLog(today, "dhikr", extraDhikrItem(i).text);
            v.setText(c + " / " + goal + (c >= goal ? " ✓" : ""));
            v.setTextColor(c >= goal ? GREEN : MUTED);
        }
    }

    /** Repaints the nafl rows' rakah counts, nothing else. */
    void updateNawafil() {
        String today = Db.today();
        if (naflTotal != null)
            naflTotal.setText("مجموع اليوم: " + db.sumLogs(today, "nafl") + " ركعة  •  الإجمالي التاريخي: "
                    + db.totalLogCount("nafl") + " ركعة");
        for (java.util.Map.Entry<String, TextView> e : naflMetaViews.entrySet()) {
            int rakahs = db.getLog(today, "nafl", e.getKey());
            e.getValue().setText(rakahs > 0
                    ? rakahs + " ركعة • +" + (rakahs * pts("nafl_rakah", 2)) + " نقطة"
                    : "لم تُسجل اليوم");
        }
    }

    final TextView[] trackerMeta = new TextView[6];
    final TextView[] trackerName = new TextView[6];
    final TextView[] trackerDot = new TextView[6];

    /** Repaints the five prayer rows of the tracker, nothing else. */
    void updateTracker() {
        String today = Db.today();
        double[] times = timesFor(Calendar.getInstance());
        for (int i : TRACKED) {
            boolean done = db.getLog(today, "prayer", PRAYER_KEYS[i]) > 0;
            paintDot(trackerDot[i], done);
            if (trackerName[i] != null) trackerName[i].setTextColor(done ? INK : INK);
            if (trackerMeta[i] != null) {
                String meta;
                if (done) {
                    long ts = db.getLogTs(today, "prayer", PRAYER_KEYS[i]);
                    String at = ltr(new SimpleDateFormat("h:mm a", Locale.US).format(new java.util.Date(ts)));
                    meta = at + "  ·  " + PrayerTimes.format(times[i]);
                } else {
                    meta = PrayerTimes.format(times[i]) + "  ·  +" + pts("prayer", 20) + " نقطة";
                }
                trackerMeta[i].setText(meta);
            }
        }
        // The tracker carries the same adhkar rows, wird card and extra-dhikr rows.
        updateExtraDhikr();
        updateHome();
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
        String key = extraDhikrItem(idx).text;
        int count = db.getLog(today, "dhikr", key) + by;
        db.setLog(today, "dhikr", key, count);
        vibrate(15);
        if (count >= prefs.getInt("dhikr_goal", 100)) {
            if (db.award(today, "dhikr_goal", key, pts("dhikr", 5)))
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
        naflTotal = tv("مجموع اليوم: " + db.sumLogs(today, "nafl") + " ركعة  •  الإجمالي التاريخي: " + db.totalLogCount("nafl") + " ركعة", 15, GREEN2, true);
        head.addView(naflTotal);
        head.addView(tv("النقاط تحفيزية فقط وليست تقييماً شرعياً، وأحكام النوافل وعدد ركعاتها تختلف بحسب النوع والمذهب.", 11, MUTED, false));
        body.addView(head);

        List<String> all = new ArrayList<>();
        for (String n : Content.NAWAFIL) all.add(n);
        all.addAll(db.customNawafil());
        for (String name : all) body.addView(naflRow(name, today));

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
            if (all.contains(name)) { toast("النافلة موجودة بالفعل"); return; }
            db.addCustomNafl(name);
            input.setText("");
            // Insert the one new row in place, right above the add card: no rebuild.
            body.addView(naflRow(name, today), Math.max(0, body.indexOfChild(add)));
            toast("أُضيفت ✓");
        });
        add.addView(addBtn);
        body.addView(add);
        liveUpdate = this::updateNawafil;
        return scroll(page);
    }
    TextView naflTotal;

    /** One nafl row; its buttons read the live count from the database, never a stale capture. */
    View naflRow(final String name, final String today) {
        int rakahs = db.getLog(today, "nafl", name);
        LinearLayout c = card();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv(name, 16, INK, true));
        TextView naflMeta = tv(rakahs > 0 ? rakahs + " ركعة • +" + (rakahs * pts("nafl_rakah", 2)) + " نقطة" : "لم تُسجل اليوم", 12, MUTED, false);
        texts.addView(naflMeta);
        naflMetaViews.put(name, naflMeta);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        Button minus = ghostBtn("−2");
        minus.setOnClickListener(v -> {
            setNafl(name, Math.max(0, db.getLog(Db.today(), "nafl", name) - 2));
            updateNawafil();
        });
        Button plus = primaryBtn("+2 ركعة");
        plus.setOnClickListener(v -> {
            setNafl(name, db.getLog(Db.today(), "nafl", name) + 2);
            updateNawafil();
        });
        row.addView(minus); row.addView(plus);
        c.addView(row);
        return c;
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
        LinearLayout page = pageWithHeader("الأذكار", "اختر القسم — من حصن المسلم");
        LinearLayout body = column(); page.addView(body);
        body.addView(adhkarStatsCard());
        for (Content.Section section : Content.ADHKAR) {
            LinearLayout c = card();
            c.addView(tv(section.title, 18, GREEN2, true));
            c.addView(tv(section.items.length + " ذكر", 12, MUTED, false));
            c.setOnClickListener(v -> open(() -> adhkarDetailView(section, null), "adhkar:" + section.title));
            body.addView(c);
        }
        java.util.List<Content.Dhikr> mine = customAdhkar();
        if (!mine.isEmpty()) {
            LinearLayout c = card();
            c.addView(tv("أذكاري", 18, GREEN2, true));
            c.addView(tv(mine.size() + " ذكر أضفته بنفسك", 12, MUTED, false));
            c.setOnClickListener(v -> open(() -> adhkarDetailView(customSection(), null), "adhkar:أذكاري"));
            body.addView(c);
        }
        LinearLayout add = card();
        add.addView(tv("➕  أضف ذكرك", 17, GREEN2, true));
        add.addView(tv("ذكر خاص بك بعدد مرات تختاره — يُحفظ على جهازك", 12, MUTED, false));
        add.setOnClickListener(v -> askCustomDhikr("أذكاري", () -> replaceScreen(this::adhkarListView, "adhkar")));
        body.addView(add);
        return scroll(page);
    }

    /** How much adhkar work he has done: today and since he installed the app, in the same ledger. */
    View adhkarStatsCard() {
        String today = Db.today();
        int todaySections = db.countLogs(today, "adhkar");
        int allSections = db.totalLogCount("adhkar");
        int todayPoints = db.pointsOnActivity(today, "adhkar");
        int allPoints = db.totalPointsActivity("adhkar");
        LinearLayout c = card();
        c.addView(tv("حصيلتك من الأذكار", 16, GREEN2, true));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, 0);
        View boxA = statBox("اليوم", ar(todaySections) + " قسم", ar(todayPoints) + " نقطة");
        View boxB = statBox("منذ البداية", ar(allSections) + " قسم", ar(allPoints) + " نقطة");
        statVals[0] = (TextView) ((LinearLayout) boxA).getChildAt(1);
        statSubs[0] = (TextView) ((LinearLayout) boxA).getChildAt(2);
        statVals[1] = (TextView) ((LinearLayout) boxB).getChildAt(1);
        statSubs[1] = (TextView) ((LinearLayout) boxB).getChildAt(2);
        row.addView(boxA, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMarginStart(dp(10));
        row.addView(boxB, lp);
        c.addView(row);
        return c;
    }

    final TextView[] statVals = new TextView[4];
    final TextView[] statSubs = new TextView[4];

    void updateStats() {
        String today = Db.today();
        if (statVals[0] != null) statVals[0].setText(ar(db.countLogs(today, "adhkar")) + " قسم");
        if (statSubs[0] != null) statSubs[0].setText(ar(db.pointsOnActivity(today, "adhkar")) + " نقطة");
        if (statVals[1] != null) statVals[1].setText(ar(db.totalLogCount("adhkar")) + " قسم");
        if (statSubs[1] != null) statSubs[1].setText(ar(db.totalPointsActivity("adhkar")) + " نقطة");
    }

    View statBox(String title, String value, String sub) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(rounded(SOFT, 14));
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        b.addView(tv(title, 12, MUTED, false));
        TextView v = tv(value, 18, INK, true);
        v.setPadding(0, dp(4), 0, 0);
        b.addView(v);
        b.addView(tv(sub, 12, GREEN2, false));
        return b;
    }

    /** The first verse of a surah block, with its ayah mark, so a list card never cuts mid-verse. */
    String firstVerse(String block) {
        if (block == null) return "";
        int m = block.indexOf('\u06DD');
        if (m < 0) return block;
        int e = m + 1;
        while (e < block.length() && !Character.isWhitespace(block.charAt(e))) e++;
        return block.substring(0, e);
    }

    Content.Section customSection() {
        java.util.List<Content.Dhikr> mine = customAdhkar();
        return new Content.Section("أذكاري", mine.toArray(new Content.Dhikr[0]));
    }

    /**
     * One dhikr at a time: the whole screen is the tap target, the count sits in the middle, and a
     * completed dhikr shows a check and hands over to the next by itself. Swiping right or left
     * moves to the next or the previous dhikr at any moment.
     */
    View adhkarDetailView(final Content.Section section, final String confirmKey) {
        final java.util.List<Content.Dhikr> items = new java.util.ArrayList<>(sectionItems(section));
        LinearLayout page = pageWithHeader(section.title, null);
        if (items.isEmpty()) {
            page.addView(tv("لا أذكار في هذا القسم بعد.", 15, MUTED, false));
            return scroll(page);
        }
        int[] stored = adhkarProgress.get(section.title);
        if (stored == null || stored.length != items.size()) {
            stored = new int[items.size()];
            for (int i = 0; i < stored.length; i++) stored[i] = items.get(i).count;
            adhkarProgress.put(section.title, stored);
        }
        final boolean dbBacked = section.title.equals("أذكار إضافية");
        final int[][] remBox = new int[][]{stored};
        final int[] pos = new int[]{Math.max(0, Math.min(items.size() - 1,
                prefs.getInt("adhkar_pos_" + section.title, 0)))};

        page.addView(adhkarStatsCard());

        final Runnable[] showRef = new Runnable[1];
        // "+" adds his own dhikr to this very section, from the top of it.
        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        addRow.setPadding(dp(20), dp(8), dp(20), dp(0));
        TextView plus = tv("➕  أضف ذكرك في هذا القسم", 14, GREEN2, true);
        plus.setBackground(rounded(SOFT, 12));
        plus.setPadding(dp(14), dp(10), dp(14), dp(10));
        plus.setOnClickListener(v -> askCustomDhikr(section.title, () -> {
            java.util.List<Content.Dhikr> fresh = sectionItems(section);
            java.util.Map<String, Integer> keep = new java.util.HashMap<>();
            for (int i = 0; i < items.size() && i < remBox[0].length; i++) keep.put(items.get(i).text, remBox[0][i]);
            items.clear(); items.addAll(fresh);
            int[] nr = new int[items.size()];
            for (int i = 0; i < nr.length; i++) {
                Integer was = keep.get(items.get(i).text);
                nr[i] = was != null ? was : items.get(i).count;
            }
            remBox[0] = nr;
            pos[0] = Math.max(0, items.size() - 1);
            if (showRef[0] != null) showRef[0].run();
            updateStats();
        }));
        addRow.addView(plus, new LinearLayout.LayoutParams(-1, -2));
        page.addView(addRow);

        final TextView posLbl = tv("", 12, MUTED, false);
        posLbl.setGravity(Gravity.CENTER);
        posLbl.setPadding(0, dp(6), 0, 0);
        page.addView(posLbl);

        LinearLayout card = card();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        final TextView dtext = tv("", 19, INK, false);
        card.addView(dtext);
        final TextView dnote = tv("", 12, MUTED, false);
        dnote.setPadding(0, dp(8), 0, 0);
        card.addView(dnote);
        final TextView dnum = tv("", 84, GREEN2, true);
        dnum.setGravity(Gravity.CENTER);
        LinearLayout ring = new LinearLayout(this);
        ring.setOrientation(LinearLayout.VERTICAL);
        ring.setGravity(Gravity.CENTER);
        ring.setBackground(rounded(SOFT, 400));
        LinearLayout.LayoutParams ringLp = new LinearLayout.LayoutParams(dp(150), dp(150));
        ringLp.topMargin = dp(18);
        ring.addView(dnum, new LinearLayout.LayoutParams(-1, -1));
        card.addView(ring, ringLp);
        final TextView hint = tv("", 13, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(14), 0, 0);
        card.addView(hint);
        page.addView(card);

        final LinearLayout footWrap = card();
        final Button confirm = primaryBtn("أتممت الأذكار ✓ احسب النقاط");
        final Button reset = ghostBtn("تصفير هذا القسم");
        final Button del = ghostBtn("حذف هذا الذكر");
        footWrap.addView(confirm);
        footWrap.addView(reset);
        footWrap.addView(del);
        page.addView(footWrap);

        final Runnable show = () -> {
            if (remBox[0].length != items.size()) {
                int[] fixed = new int[items.size()];
                for (int q = 0; q < fixed.length; q++)
                    fixed[q] = q < remBox[0].length ? remBox[0][q] : items.get(q).count;
                remBox[0] = fixed;
            }
            int i = Math.max(0, Math.min(items.size() - 1, pos[0]));
            Content.Dhikr d = items.get(i);
            if (dbBacked) {
                // Same log the compact rows write: one istighfar is one number everywhere.
                String t0 = Db.today();
                for (int q = 0; q < items.size(); q++)
                    remBox[0][q] = Math.max(0, items.get(q).count - db.getLog(t0, "dhikr", items.get(q).text));
                i = Math.max(0, Math.min(items.size() - 1, pos[0]));
                d = items.get(i);
            }
            dtext.setText(d.text);
            String note = !d.virtue.isEmpty() ? d.virtue : d.ref;
            dnote.setText(note);
            dnote.setVisibility(note.isEmpty() ? View.GONE : View.VISIBLE);
            int left = remBox[0][i];
            dnum.setText(left > 0 ? ar(left) : "✓");
            hint.setText(left > 0 ? "المتبقي من " + ar(d.count) + " — اضغط على الرقم للعدّ" : "تم بحمد الله");
            posLbl.setText("الذكر " + ar(i + 1) + " من " + ar(items.size()));
            boolean last = i >= items.size() - 1;
            del.setVisibility(d.ref.equals("ذكرك الخاص") ? View.VISIBLE : View.GONE);
            confirm.setVisibility(confirmKey != null && last && left == 0 ? View.VISIBLE : View.GONE);
            prefs.edit().putInt("adhkar_pos_" + section.title, i).apply();
        };
        showRef[0] = show;
        show.run();

        final Runnable go = () -> {
            if (pos[0] < items.size() - 1) { pos[0]++; show.run(); }
        };
        final Runnable back = () -> {
            if (pos[0] > 0) { pos[0]--; show.run(); }
        };
        final Runnable tap = () -> {
            int i = Math.max(0, Math.min(items.size() - 1, pos[0]));
            if (dbBacked) {
                Content.Dhikr d0 = items.get(i);
                String t0 = Db.today();
                int logged = db.getLog(t0, "dhikr", d0.text);
                if (logged >= d0.count) return;
                db.setLog(t0, "dhikr", d0.text, logged + 1);
                if (logged + 1 >= d0.count) {
                    db.award(t0, "dhikr_goal", d0.text, pts("dhikr", 5));
                    vibrate(80);
                } else vibrate(15);
                show.run();
                updateExtraDhikr();
                if (logged + 1 >= d0.count) handler.postDelayed(go, 650);
                return;
            }
            if (remBox[0][i] > 0) {
                remBox[0][i]--;
                vibrate(remBox[0][i] == 0 ? 80 : 15);
                show.run();
                if (remBox[0][i] == 0) handler.postDelayed(go, 650);
            }
        };
        // Only the number counts; the rest of the page is inert so a stray tap adds nothing.
        ring.setOnClickListener(v -> tap.run());
        ring.setClickable(true);

        confirm.setOnClickListener(v -> {
            String today = Db.today();
            db.setLog(today, "adhkar", confirmKey, 1);
            db.award(today, "adhkar", confirmKey, pts("adhkar", 10));
            afterWorship("تقبل الله ✓ +" + pts("adhkar", 10) + " نقاط");
            showTab(1);
        });
        reset.setOnClickListener(v -> {
            if (dbBacked) {
                String t0 = Db.today();
                for (Content.Dhikr d0 : items) {
                    db.deleteLog(t0, "dhikr", d0.text);
                    db.revoke(t0, "dhikr_goal", d0.text);
                }
                updateExtraDhikr();
            }
            int[] r0 = remBox[0];
            for (int i = 0; i < r0.length; i++) r0[i] = items.get(i).count;
            pos[0] = 0;
            show.run();
        });
        del.setOnClickListener(v -> {
            int i = Math.max(0, Math.min(items.size() - 1, pos[0]));
            if (i >= items.size()) return;
            removeCustomDhikr(items.get(i).text);
            items.remove(i);
            int[] nr = new int[items.size()];
            for (int q = 0; q < nr.length; q++) nr[q] = items.get(q).count;
            remBox[0] = nr;
            pos[0] = Math.max(0, Math.min(items.size() - 1, i));
            show.run();
            updateStats();
        });

        liveUpdate = () -> { updateStats(); show.run(); };
        ScrollView sv = scroll(page);
        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapUp(MotionEvent e) { return false; }
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                if (Math.abs(dx) < dp(60) || Math.abs(dx) < Math.abs(e2.getY() - e1.getY())) return false;
                // Same convention as the mushaf: a rightward swipe goes forward.
                if (dx > 0) go.run(); else back.run();
                return true;
            }
        });
        sv.setOnTouchListener((v, e) -> { gd.onTouchEvent(e); return false; });
        return sv;
    }

    // ---------- custom adhkar (stored on the device, never uploaded) ----------
    static final int CUSTOM_MORNING_CAP = 3;   // how many of the user's own adhkar join صباح/مساء

    /** The user's own adhkar that belong to one section. */
    java.util.List<Content.Dhikr> customAdhkarFor(String sectionTitle) {
        java.util.List<Content.Dhikr> out = new java.util.ArrayList<>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(prefs.getString("custom_adhkar", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.getJSONObject(i);
                String t = o.optString("t", "");
                int n = Math.max(1, o.optInt("c", 1));
                String sec = o.optString("s", "أذكاري");
                if (sec.equals(sectionTitle) && t.trim().length() > 0)
                    out.add(new Content.Dhikr(t, n, "", "ذكرك الخاص"));
            }
        } catch (Throwable ignored) { }
        return out;
    }

    void addCustomDhikr(String text, int count, String sectionTitle) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray(prefs.getString("custom_adhkar", "[]"));
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("t", text.trim());
            o.put("c", Math.max(1, count));
            o.put("s", sectionTitle);
            arr.put(o);
            prefs.edit().putString("custom_adhkar", arr.toString()).apply();
        } catch (Throwable ignored) { }
    }

    java.util.List<Content.Dhikr> customAdhkar() {
        java.util.List<Content.Dhikr> out = new java.util.ArrayList<>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(prefs.getString("custom_adhkar", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.getJSONObject(i);
                String t = o.optString("t", "");
                int n = Math.max(1, o.optInt("c", 1));
                if (t.trim().length() > 0) out.add(new Content.Dhikr(t, n, "", "ذكرك الخاص"));
            }
        } catch (Throwable ignored) { }
        return out;
    }

    void saveCustomAdhkar(java.util.List<Content.Dhikr> list) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (Content.Dhikr d : list) {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("t", d.text);
                o.put("c", d.count);
                arr.put(o);
            }
            prefs.edit().putString("custom_adhkar", arr.toString()).apply();
        } catch (Throwable ignored) { }
    }

    void removeCustomDhikr(String text) {
        java.util.List<Content.Dhikr> all = customAdhkar();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).text.equals(text)) { all.remove(i); break; }
        }
        saveCustomAdhkar(all);
    }

    void askCustomDhikr(String sectionTitle, Runnable after) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        final EditText text = new EditText(this);
        text.setHint("اكتب الذكر هنا");
        text.setTextSize(16);
        text.setTypeface(face(false));
        text.setMinLines(2);
        final EditText num = numInput("33");
        box.addView(text);
        box.addView(tv("عدد المرات", 13, MUTED, false));
        box.addView(num);
        new AlertDialog.Builder(this)
                .setTitle("ذكر جديد")
                .setView(box)
                .setPositiveButton("حفظ", (d, w) -> {
                    try {
                        String t = text.getText().toString().trim();
                        if (t.length() == 0) { toast("اكتب نص الذكر"); return; }
                        int n = Math.max(1, Math.min(10000, parseIntSafe(num, 33)));
                        addCustomDhikr(t, n, sectionTitle);
                        if (after != null) after.run();
                    } catch (Throwable t2) {
                        toast("تعذّر الحفظ، جرّب مرة أخرى");
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** The verses of a surah as one block, with the ayah marks the mushaf uses. */
    String surahText(int surah) {
        try {
            loadQuran();
            StringBuilder b = new StringBuilder();
            java.util.List<String> ay = quran.get(surah - 1);
            for (int i = 0; i < ay.size(); i++) {
                String t = ay.get(i);
                if (i == 0 && surah != 1) t = withoutBasmala(t);
                if (i > 0) b.append(' ');
                b.append(t).append(" \u06dd").append(ar(i + 1));
            }
            return b.toString();
        } catch (Throwable t) { return ""; }
    }

    /** A section's items as they should be shown: surahs written out, the user's own added. */
    java.util.List<Content.Dhikr> sectionItems(Content.Section section) {
        java.util.List<Content.Dhikr> out = new java.util.ArrayList<>();
        for (Content.Dhikr d : section.items) {
            if (d.text.startsWith("@SURAHS@")) {
                for (int sn : new int[]{112, 113, 114}) {
                    String t = surahText(sn);
                    if (t.length() > 0) out.add(new Content.Dhikr(t, 3, "تُقرأ ثلاث مرات", "سورة " + Content.SURAHS[sn - 1]));
                }
            } else out.add(d);
        }
        boolean me = section.title.equals("أذكار الصباح") || section.title.equals("أذكار المساء");
        int added = 0;
        for (Content.Dhikr d : customAdhkarFor(section.title)) {
            if (me && added >= CUSTOM_MORNING_CAP) break;
            out.add(d); added++;
        }
        return out;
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

        if (!compass.available()) {
            hint.setText("جهازك لا يحتوي بوصلة. زاوية القبلة من الشمال هي " + Math.round(bearing) + " درجة.");
        } else {
            compass.setStatusView(hint);
        }
        return scroll(page);
    }

    class CompassView extends View implements SensorEventListener {
        final double qibla;
        double azimuth = 0;
        double smooth = -1;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        SensorManager sm;
        Sensor rotVec, accel, mag;
        final float[] gravity = new float[3], geomagnetic = new float[3];
        boolean haveAccel = false, haveMag = false, accurate = true, registered = false;
        TextView statusView;
        android.graphics.drawable.Drawable kaaba;

        CompassView(Context ctx, double qibla) {
            super(ctx);
            this.qibla = qibla;
            if (Build.VERSION.SDK_INT >= 21) kaaba = getResources().getDrawable(R.drawable.ic_kaaba, null);
            else kaaba = getResources().getDrawable(R.drawable.ic_kaaba);
            sm = (SensorManager) ctx.getSystemService(SENSOR_SERVICE);
            if (sm != null) {
                rotVec = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
                accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
            }
        }

        boolean available() { return rotVec != null || (accel != null && mag != null); }
        void setStatusView(TextView v) { statusView = v; updateStatus(); }

        void updateStatus() {
            if (statusView == null) return;
            if (!accurate) statusView.setText("البوصلة غير معايَرة — حرّك الهاتف على شكل رقم 8");
            else statusView.setText("حرّك الهاتف على شكل رقم 8 لمعايرة البوصلة إن احتجت");
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            registerSensors();
        }

        void registerSensors() {
            if (sm == null || registered) return;
            if (rotVec != null) {
                registered = sm.registerListener(this, rotVec, SensorManager.SENSOR_DELAY_GAME);
            } else if (accel != null && mag != null) {
                sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
                sm.registerListener(this, mag, SensorManager.SENSOR_DELAY_GAME);
                registered = true;
            }
            postDelayed(() -> {
                if (smooth < 0 && statusView != null)
                    statusView.setText("لم تصل قراءات من حساس البوصلة بعد — قرّب الهاتف من نافذة أو أعد فتح الشاشة");
            }, 3000);
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            pauseSensors();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE) registerSensors(); else pauseSensors();
        }

        void pauseSensors() {
            if (sm != null) sm.unregisterListener(this);
            registered = false;
        }

        @Override public void onSensorChanged(SensorEvent e) {
            if (e.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
                float[] r = new float[9], o = new float[3];
                SensorManager.getRotationMatrixFromVector(r, e.values);
                SensorManager.getOrientation(r, o);
                push((Math.toDegrees(o[0]) + 360) % 360);
            } else if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
                System.arraycopy(e.values, 0, gravity, 0, 3);
                haveAccel = true;
                fromAccelMag();
            } else if (e.sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) {
                System.arraycopy(e.values, 0, geomagnetic, 0, 3);
                haveMag = true;
                fromAccelMag();
            }
        }

        void fromAccelMag() {
            if (!haveAccel || !haveMag) return;
            float[] r = new float[9], o = new float[3];
            if (SensorManager.getRotationMatrix(r, null, gravity, geomagnetic)) {
                SensorManager.getOrientation(r, o);
                push((Math.toDegrees(o[0]) + 360) % 360);
            }
        }

        void push(double a) {
            if (smooth < 0) {
                smooth = a;
            } else {
                double d = ((a - smooth + 540) % 360) - 180;
                smooth = (smooth + d * 0.18 + 360) % 360;
            }
            azimuth = smooth;
            invalidate();
        }

        @Override public void onAccuracyChanged(Sensor s, int accuracy) {
            boolean ok = accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_LOW;
            if (ok != accurate) {
                accurate = ok;
                updateStatus();
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float radius = Math.min(cx, cy) - dp(10);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(TRACK);
            canvas.drawCircle(cx, cy, radius, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(dp(18));
            paint.setTextAlign(Paint.Align.CENTER);
            String[] dirs = {"شمال", "شرق", "جنوب", "غرب"};
            paint.setTextSize(dp(13));
            for (int i = 0; i < 4; i++) {
                double ang = Math.toRadians(i * 90 - azimuth);
                float x = cx + (float) (Math.sin(ang) * (radius - dp(22)));
                float y = cy - (float) (Math.cos(ang) * (radius - dp(22))) + dp(5);
                paint.setTypeface(face(i == 0));
                paint.setColor(i == 0 ? GREEN : MUTED);
                canvas.drawText(dirs[i], x, y, paint);
            }
            double rel = Math.toRadians(qibla - azimuth);
            float qx = cx + (float) (Math.sin(rel) * (radius - dp(52)));
            float qy = cy - (float) (Math.cos(rel) * (radius - dp(52)));
            paint.setColor(HAIR);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            canvas.drawLine(cx, cy, qx, qy, paint);
            if (kaaba != null) {
                int size = dp(40);
                canvas.save();
                canvas.rotate((float) (qibla - azimuth), qx, qy);
                kaaba.setBounds(Math.round(qx - size / 2f), Math.round(qy - size / 2f - dp(4)),
                        Math.round(qx + size / 2f), Math.round(qy + size / 2f - dp(4)));
                kaaba.draw(canvas);
                canvas.restore();
            }
            paint.setColor(INK);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, dp(6), paint);
            paint.setTextSize(dp(12));
            paint.setColor(MUTED);
            canvas.drawText(Math.round(azimuth) + "°", cx, cy + dp(28), paint);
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
        LinearLayout page = column();
        page.addView(header("القرآن الكريم", "النص العثماني · مشروع تنزيل"));
        LinearLayout body = column();
        body.setPadding(0, dp(2), 0, dp(10));
        page.addView(body);

        LinearLayout search = rowWrap();
        search.setBackground(rounded(TRACK, 12));
        search.setPadding(dp(14), dp(11), dp(14), dp(11));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(dp(16), dp(6), dp(16), dp(6));
        search.setLayoutParams(slp);
        search.addView(tv("ابحث في القرآن", 13, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        ImageView si = new ImageView(this);
        si.setImageResource(R.drawable.ic_search);
        si.setColorFilter(MUTED, PorterDuff.Mode.SRC_IN);
        search.addView(si, new LinearLayout.LayoutParams(dp(18), dp(18)));
        search.setOnClickListener(v -> open(() -> quranSearchView()));
        body.addView(search);

        int lastPage = prefs.getInt("last_page", 0);
        int lastSurah = prefs.getInt("last_surah", 0);
        if (lastPage > 0 || lastSurah > 0) {
            LinearLayout cont = card();
            LinearLayout cr = rowWrap();
            TextView icon = tv("📖", 16, GREEN, false);
            icon.setBackground(rounded(SOFT, 11));
            icon.setGravity(Gravity.CENTER);
            cr.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
            LinearLayout cc = new LinearLayout(this);
            cc.setOrientation(LinearLayout.VERTICAL);
            cc.setPadding(dp(12), 0, dp(12), 0);
            cc.addView(tv("متابعة القراءة", 11, MUTED, false));
            if (lastPage > 0) {
                cc.addView(tv("صفحة " + ar(lastPage) + " من " + ar(currentPageCount()), 15, INK, true));
            } else {
                cc.addView(tv("سورة " + Content.SURAHS[lastSurah - 1] + " · الآية " + ar(prefs.getInt("last_ayah", 1)), 15, INK, true));
            }
            cr.addView(cc, new LinearLayout.LayoutParams(0, -2, 1));
            TextView ch = tv("‹", 20, GREEN, true);
            cr.addView(ch);
            cont.addView(cr);
            final int ls = lastSurah, lp = lastPage;
            cont.setOnClickListener(v -> open(() -> lp > 0 ? mushafView(lp) : readerAt(ls, prefs.getInt("last_ayah", 1))));
            body.addView(cont);
        }

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.setMargins(dp(12), dp(6), dp(12), dp(6));
        chips.setLayoutParams(clp);
        chips.setClipChildren(false);
        chips.setClipToPadding(false);
        View.OnClickListener[] chipClicks = {
                v -> open(() -> ajzaView()), v -> open(() -> ahzabView()),
                v -> open(() -> bookmarksView()), v -> open(() -> favoritesView())};
        String[] chipLabels = {"الأجزاء", "الأحزاب", "العلامات", "المفضلة"};
        for (int i = 0; i < 4; i++) {
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(44), 1);
            cp.setMargins(dp(4), 0, dp(4), 0);
            chips.addView(tile(chipLabels[i], chipClicks[i]), cp);
        }
        body.addView(chips);

        LinearLayout list = card();
        list.setPadding(dp(16), dp(2), dp(16), dp(2));
        for (int i = 0; i < 114; i++) {
            final int surah = i + 1;
            LinearLayout row = rowWrap();
            row.setPadding(0, dp(12), 0, dp(12));
            row.addView(tv(Content.SURAHS[i], 15, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
            TextView count = tv(quran.get(i).size() + " آية", 12, MUTED, false);
            count.setPadding(dp(10), 0, dp(10), 0);
            row.addView(count);
            TextView num = tv(String.valueOf(surah), 11, MUTED, false);
            num.setGravity(Gravity.CENTER);
            row.addView(num, new LinearLayout.LayoutParams(dp(24), -2));
            row.setOnClickListener(v -> open(() -> readerAt(surah, 1)));
            if (i > 0) list.addView(hair());
            list.addView(row);
        }
        body.addView(list);
        return scroll(page);
    }

    // ---------- mushaf: the 604-page Madani mushaf ----------
    static final int MUSHAF_PAGES = 604;

    /** 345 -> "٣٤٥" (Arabic-Indic digits, so numbers read like the mushaf). */
    String ar(int n) {
        StringBuilder b = new StringBuilder();
        for (char c : String.valueOf(n).toCharArray())
            b.append(c >= '0' && c <= '9' ? (char) ('٠' + (c - '0')) : c);
        return b.toString();
    }

    /** Which juz a verse belongs to (JUZ_STARTS is ascending). */
    int juzOf(int surah, int ayah) {
        int j = 1;
        for (int i = 0; i < Content.JUZ_STARTS.length; i++) {
            int s0 = Content.JUZ_STARTS[i][0], a0 = Content.JUZ_STARTS[i][1];
            if (surah > s0 || (surah == s0 && ayah >= a0)) j = i + 1; else break;
        }
        return j;
    }

    /** Which hizb a verse belongs to (HIZB_STARTS is ascending). */
    int hizbOf(int surah, int ayah) {
        int h = 1;
        for (int i = 0; i < Content.HIZB_STARTS.length; i++) {
            int s0 = Content.HIZB_STARTS[i][0], a0 = Content.HIZB_STARTS[i][1];
            if (surah > s0 || (surah == s0 && ayah >= a0)) h = i + 1; else break;
        }
        return h;
    }

    /** Small notice near the bottom centre, about two seconds. */
    void placeToast(String text) {
        Toast t = Toast.makeText(this, text, Toast.LENGTH_SHORT);
        t.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(110));
        t.show();
    }

    int lastJuzShown = -1, lastHizbShown = -1;

    interface Pager { void turn(int delta); }

    /** The views of one rendered page, so the text can be shrunk to fit one screen. */
    static class PageViews {
        ScrollView scroll;
        LinearLayout card;
        ArrayList<TextView> bodies = new ArrayList<>();
    }

    /** Global mushaf index (0-based) of the first verse of each surah; [114] holds the total. */
    int[] surahStart;

    void buildVerseIndex() {
        if (surahStart != null) return;
        surahStart = new int[115];
        int acc = 0;
        for (int s = 0; s < 114; s++) {
            surahStart[s] = acc;
            acc += quran.get(s).size();
        }
        surahStart[114] = acc;
    }

    int totalVerses() { return surahStart[114]; }

    int verseIndex(int surah, int ayah) { return surahStart[surah - 1] + (ayah - 1); }

    /** The verse at a global index, as {surah, ayah}. */
    int[] verseAtSafe(int idx) {
        if (surahStart == null) buildVerseIndex();
        if (idx < 0) idx = 0;
        if (idx >= totalVerses()) idx = totalVerses() - 1;
        return verseAt(idx);
    }

    /** A verse as it reads inside a page: no basmala on verse 1, since the surah band carries it. */
    String verseText(int k) {
        int[] v = verseAtSafe(k);
        String t = quran.get(v[0] - 1).get(v[1] - 1);
        if (v[1] == 1 && v[0] != 1) t = withoutBasmala(t);
        return t;
    }

    int[] verseAt(int idx) {
        if (surahStart == null) buildVerseIndex();
        if (idx < 0) idx = 0;
        if (idx >= totalVerses()) idx = totalVerses() - 1;
        int lo = 0, hi = 113;
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (surahStart[mid] <= idx) lo = mid; else hi = mid - 1;
        }
        return new int[]{lo + 1, idx - surahStart[lo] + 1};
    }

    /** Which of the 604 Madani pages holds a verse. */
    int pageOfVerse(int surah, int ayah) {
        loadQuran();
        buildVerseIndex();
        if (flowLines != null && flowPageCount() > 0) {
            int fk = verseIndex(surah, ayah);
            if (fk >= 0) return Math.max(1, flowPageOfVerse(fk));
        }
        if (versePage != null && pageTotal > 0) {
            int k = verseIndex(surah, ayah);
            if (k >= 0 && k < versePage.length) return Math.max(1, versePage[k]);
        }
        buildDerivedPages();
        int idx = verseIndex(surah, ayah);
        int lo = 0, hi = MUSHAF_PAGES - 1, ans = 0;
        while (lo <= hi) {
            int mid = (lo + hi) / 2;
            if (dynStarts[mid] <= idx) { ans = mid; lo = mid + 1; } else hi = mid - 1;
        }
        return ans + 1;
    }

    /** Page boundaries actually shown, so every page is full; null until first needed. */
    int[] dynStarts;

    /** Letters in a verse, ignoring spaces and the harakat that take no width. */
    int verseLetters(int k) {
        int[] v = verseAt(k);
        String t = quran.get(v[0] - 1).get(v[1] - 1);
        int n = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch == ' ') continue;
            if (ch >= 0x064B && ch <= 0x0652) continue;
            if (ch == 0x0670 || ch == 0x0640) continue;
            if (ch >= 0x06D6 && ch <= 0x06ED) continue;
            n++;
        }
        return n;
    }

    /**
     * Splits the whole mushaf into 604 pages balanced by how much text they carry, so every page
     * is full at about the same type size. Page N starts where page N-1 ended, so the index,
     * bookmarks and search all land on the page that really holds the verse. Where a surah begins
     * close to a boundary and both sides stay balanced, the boundary moves to it so the surah
     * opens a page with its band.
     */
    void buildDerivedPages() {
        if (dynStarts != null) return;
        loadQuran();
        buildVerseIndex();
        int total = totalVerses();
        int[] letters = new int[total];
        for (int k = 0; k < total; k++) letters[k] = verseLetters(k);
        long[] cum = new long[total + 1];
        for (int k = 0; k < total; k++) cum[k + 1] = cum[k] + letters[k];
        long sum = cum[total];
        double target = sum / (double) MUSHAF_PAGES;
        int[] starts = new int[MUSHAF_PAGES + 1];
        starts[0] = 0;
        starts[MUSHAF_PAGES] = total;
        for (int p = 1; p < MUSHAF_PAGES; p++) {
            long want = Math.round(sum * (double) p / MUSHAF_PAGES);
            int k = 0, lo = 0, hi = total;
            while (lo <= hi) {
                int mid = (lo + hi) / 2;
                if (cum[mid] >= want) { k = mid; hi = mid - 1; } else lo = mid + 1;
            }
            starts[p] = Math.max(starts[p - 1] + 1, Math.min(total - 1, k));
        }
        for (int p = 1; p < MUSHAF_PAGES; p++) {
            int best = -1;
            int idx = 0, lo = 0, hi = 113;
            while (lo <= hi) {
                int mid = (lo + hi) / 2;
                if (surahStart[mid] <= starts[p]) { idx = mid; lo = mid + 1; } else hi = mid - 1;
            }
            int c1 = surahStart[idx];
            int c2 = idx + 1 < 114 ? surahStart[idx + 1] : -1;
            best = c1;
            if (c2 > 0 && Math.abs(cum[c2] - cum[starts[p]]) < Math.abs(cum[c1] - cum[starts[p]])) best = c2;
            if (best <= starts[p - 1] || best >= starts[p + 1]) continue;
            long left = cum[best] - cum[starts[p - 1]];
            long right = cum[starts[p + 1]] - cum[best];
            if (left >= 0.78 * target && left <= 1.22 * target
                    && right >= 0.78 * target && right <= 1.22 * target) {
                starts[p] = best;
            }
        }
        dynStarts = starts;
    }

    // ---------- line-level pagination: a page ends at a line end, so no line is short ----------
    /** Per page {startVerse, startOffset, endVerse, endOffset}; a verse may cross a page break. */
    int[][] pageRanges;
    int[] versePage;
    int pageTotal = 0;
    int pagWidth = -1, pagBodyH = -1;
    float pagSp = -1f, pagGridLH = 0f;

    /**
     * Cuts the mushaf into pages at line ends, one layout pass over the whole text at the size the
     * reader uses: every page takes as many whole lines as fit, and the verse that is running at
     * the break carries on at the top of the next page. Falls back to the verse-based pages if
     * anything goes wrong, so the reader always has a usable map.
     */
    void buildLinePagination(int contentW, int bodyH, float sp) {
        if (contentW <= 0 || bodyH <= 0 || !(sp > 0f)) return;
        if (pageRanges != null && pagWidth == contentW && pagBodyH == bodyH
                && Math.abs(pagSp - sp) < 0.01f) return;
        pagWidth = contentW;
        pagBodyH = bodyH;
        try {
            loadQuran();
            buildVerseIndex();
            int total = totalVerses();
            int lineH = Math.max(1, Math.round(spToPx(sp) * 1.75f));
            int linesPerPage = Math.max(3, bodyH / lineH);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int[] vStart = new int[total + 1];
            java.util.ArrayList<Integer> bannerAt = new java.util.ArrayList<>();
            for (int k = 0; k < total; k++) {
                int[] v = verseAtSafe(k);
                if (v[1] == 1) { bannerAt.add(sb.length()); sb.append(surahBanner(v[0])); }
                vStart[k] = sb.length();
                sb.append(verseText(k));
                int mk = sb.length();
                sb.append("\u06dd").append(ar(v[1])).append(" ");
                sb.setSpan(new ForegroundColorSpan(GREEN), mk, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            vStart[total] = sb.length();
            float gridLH = bodyH / (float) linesPerPage;
            StaticLayout l = makeLayout(sb, sp, contentW, gridLH);
            int lines = l.getLineCount();
            if (lines < linesPerPage) return;
            java.util.ArrayList<int[]> pages = new java.util.ArrayList<>();
            int start = 0;
            while (start + linesPerPage <= lines) {
                int cut = start + linesPerPage - 1;
                // A surah heading never sits alone at the foot of a page: the page ends a line
                // earlier and the heading opens the next one.
                int cs = l.getLineStart(cut), ce = l.getLineEnd(cut);
                for (int bi = 0; bi < bannerAt.size(); bi++) {
                    int b = bannerAt.get(bi);
                    if (b >= cs && b < ce) { if (cut > start + 2) cut--; break; }
                }
                int s0 = l.getLineStart(start);
                int s1 = l.getLineEnd(cut);
                int vs = 0, ve = 0;
                int lo = 0, hi = total;
                while (lo <= hi) {
                    int mid = (lo + hi) / 2;
                    if (vStart[mid] <= s0) { vs = mid; lo = mid + 1; } else hi = mid - 1;
                }
                lo = 0; hi = total;
                while (lo <= hi) {
                    int mid = (lo + hi) / 2;
                    if (vStart[mid] <= s1) { ve = mid; lo = mid + 1; } else hi = mid - 1;
                }
                pages.add(new int[]{vs, s0 - vStart[vs], ve, s1 - vStart[ve]});
                start = cut + 1;
            }
            if (pages.isEmpty()) return;
            pageRanges = pages.toArray(new int[pages.size()][]);
            pageTotal = pageRanges.length;
            pagGridLH = gridLH;
            pagSp = sp;
            versePage = new int[total];
            int pi = 0;
            for (int k = 0; k < total; k++) {
                while (pi < pageTotal - 1 && k > pageRanges[pi][2]) pi++;
                versePage[k] = pi + 1;
            }
        } catch (Throwable t) {
            pageRanges = null;
            pageTotal = 0;
            versePage = null;
        }
    }

    int pageFirstVerse(int page) {
        if (pageRanges != null && pageTotal > 0) {
            int p = Math.max(1, Math.min(pageTotal, page));
            return pageRanges[p - 1][0];
        }
        buildDerivedPages();
        int p = Math.max(1, Math.min(MUSHAF_PAGES, page));
        return dynStarts[p - 1];
    }

    int pageStartOffset(int page) {
        if (pageRanges == null || pageTotal <= 0) return 0;
        int p = Math.max(1, Math.min(pageTotal, page));
        return pageRanges[p - 1][1];
    }

    int pageEndOffset(int page) {
        if (pageRanges == null || pageTotal <= 0) return 0;
        int p = Math.max(1, Math.min(pageTotal, page));
        return pageRanges[p - 1][3];
    }

    int currentPageCount() {
        int f = flowPageCount();
        if (f > 0) return f;
        return (pageRanges != null && pageTotal > 0) ? pageTotal : MUSHAF_PAGES;
    }

    /** The first verse shown on a page of the flow. */
    int flowPageFirstVerse(int page) {
        if (flowPages == null || flowPages.length == 0) return pageFirstVerse(page);
        int p = Math.max(1, Math.min(flowPages.length, page));
        int[] r = flowPages[p - 1];
        for (int j = r[0]; j < r[1] && j < flowLines.length; j++)
            if (flowLineKind[j] == WORD) return flowLineVerse[j];
        return pageFirstVerse(page);
    }

    int pageEndVerse(int page) {
        if (pageRanges != null && pageTotal > 0) {
            int p = Math.max(1, Math.min(pageTotal, page));
            return pageRanges[p - 1][2];
        }
        buildDerivedPages();
        int p = Math.max(1, Math.min(MUSHAF_PAGES, page));
        return dynStarts[p];
    }

    /** The reader, opened at the page that holds a given verse. */
    View readerAt(int surah, int ayah) {
        loadQuran();
        buildVerseIndex();
        return mushafView(pageOfVerse(surah, ayah));
    }

    /** The reader, opened at the first page of a juz. */
    View juzView(int juz) {
        loadQuran();
        buildVerseIndex();
        int j = Math.max(1, Math.min(30, juz));
        return mushafView(pageOfVerse(Content.JUZ_STARTS[j - 1][0], Content.JUZ_STARTS[j - 1][1]));
    }

    /** Where he stopped reading, as a real mushaf page. */
    int savedPage() {
        int p = prefs.getInt("last_page", 0);
        if (p >= 1 && p <= currentPageCount()) return p;
        loadQuran();
        buildVerseIndex();
        int j = prefs.getInt("last_juz", 0);
        if (j >= 1 && j <= 30) return pageOfVerse(Content.JUZ_STARTS[j - 1][0], Content.JUZ_STARTS[j - 1][1]);
        return 1;
    }

    String juzLabel(int page) {
        int[] fv = verseAt(pageFirstVerse(page));
        return "الجزء " + ar(juzOf(fv[0], fv[1]));
    }

    /** The mushaf: one real page at a time, turned by swiping the page itself. */
    View mushafView(int startPage) {
        try {
            return mushafViewImpl(startPage);
        } catch (Throwable t) {
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.addView(header("المصحف", null));
            TextView msg = tv("تعذّر فتح المصحف الآن، حاول مرة أخرى.", 15, MUTED, false);
            msg.setPadding(dp(20), dp(20), dp(20), dp(20));
            root.addView(msg);
            return root;
        }
    }

    View mushafViewImpl(int startPage) {
        loadQuran();
        buildVerseIndex();
        final int first = Math.max(1, Math.min(currentPageCount(), startPage));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout hdr = header("المصحف", juzLabel(first));
        final TextView juzLbl = headerSub;
        TextView indexChip = tv("فهرس السور", 12, GREEN2, true);
        indexChip.setGravity(Gravity.CENTER);
        indexChip.setBackground(rounded(SOFT, 11));
        indexChip.setPadding(dp(12), dp(8), dp(12), dp(8));
        indexChip.setOnClickListener(v -> open(() -> quranHomeView()));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-2, -2);
        ilp.setMarginStart(dp(8));
        ilp.gravity = Gravity.CENTER_VERTICAL;
        hdr.addView(indexChip, ilp);
        root.addView(hdr);

        final SwipeArea area = new SwipeArea(this);
        final int[] cur = new int[]{first};
        final Pager pager = new Pager() {
            @Override public void turn(int delta) {
                int p = cur[0] + delta;
                if (p < 1) { placeToast("أول المصحف"); return; }
                if (p > currentPageCount()) { placeToast("آخر المصحف"); return; }
                cur[0] = p;
                showPage(area, p, delta, juzLbl);
            }
        };
        area.builder = this::buildMushafPage;
        area.turner = pager;

        int[] fv = verseAt(pageFirstVerse(first));
        lastJuzShown = juzOf(fv[0], fv[1]);
        lastHizbShown = hizbOf(fv[0], fv[1]);

        // Draw immediately at the safe size: the tab must never depend on the measurement.
        showPage(area, first, 0, juzLbl);
        root.addView(area, new LinearLayout.LayoutParams(-1, 0, 1));
        // The base size is measured once the area has a size. Pages re-fit themselves from the
        // live viewport whenever they are laid out again, so a resize needs no extra bookkeeping.
        area.post(() -> {
            try {
                float before = pageSp;
                ensurePageMetrics(area.getWidth(), area.getHeight());
                if (pageSp != before && cur[0] == first) showPage(area, first, 0, juzLbl);
            } catch (Throwable ignored) { }
        });
        return root;
    }

    /** Renders one mushaf page into the swipe area, remembers the position, notes juz/hizb changes. */
    /** Renders one mushaf page into the swipe area, remembers the position, notes juz/hizb changes. */
    void showPage(SwipeArea area, int page, int slide, TextView juzLbl) {
        try {
            final View pv = buildMushafPage(page);
            area.showPage(pv, page, area.fromDrag ? 0 : slide);
            area.fromDrag = false;
            prefs.edit().putInt("last_page", page).apply();
            int[] fv = verseAt(flowPageFirstVerse(page));
            int jz = juzOf(fv[0], fv[1]);
            int hz = hizbOf(fv[0], fv[1]);
            if (lastJuzShown != -1 && jz != lastJuzShown) placeToast("الجزء " + ar(jz));
            else if (lastHizbShown != -1 && hz != lastHizbShown) placeToast("الحزب " + ar(hz));
            lastJuzShown = jz;
            lastHizbShown = hz;
            if (juzLbl != null) juzLbl.setText("الجزء " + ar(jz));
        } catch (Throwable ignored) { }
    }

    // ---------- the printed page ----------
    static final int PAGE_BG = 0xFFFBF7EE;      // warm off-white paper
    static final int PAGE_INK = 0xFF17181A;     // near black
    static final int PAGE_QUIET = 0xFF8A8578;   // quiet brown-grey
    static final int PAGE_BAND = 0xFFF1F6F3;
    static final int GRID_LINES = 15;
    static final String BASMALA = "\u0628\u0650\u0633\u0652\u0645\u0650 \u0671\u0644\u0644\u064e\u0651\u0647\u0650 \u0671\u0644\u0631\u064e\u0651\u062d\u0652\u0645\u064e\u0670\u0646\u0650 \u0671\u0644\u0631\u064e\u0651\u062d\u0650\u064a\u0645\u0650";
    /** The page that binds the one font size: most letters per available line. */
    static final int BINDING_PAGE = 77;
    static final int BINDING_LINES = 12;

    float pageSp = 15f;
    int pageLineH = 0;
    int pageWidth = -1;
    int pageHeight = -1;

    int mushafTopRowH() { return dp(26); }
    int mushafBandH() { return dp(36); }
    int mushafBasmalaH() { return dp(34); }
    int mushafFooterH() { return dp(26); }

    /** The surah heading now runs in the text itself, so the body starts right under the top row. */
    int mushafBodyTop(int page) { return mushafTopRowH(); }

    int mushafBodyHeight(int h, int page) {
        return Math.max(dp(60), h - mushafBodyTop(page) - mushafFooterH());
    }

    /** The grid line height for a viewport, never zero, never negative, never NaN. */
    float gridLineH(int h, int page) {
        int bodyH = mushafBodyHeight(h, page);
        float lh = bodyH / (float) GRID_LINES;
        if (!(lh > 0f) || Float.isNaN(lh) || Float.isInfinite(lh)) lh = dp(20);
        return Math.max(dp(8), Math.min(dp(200), lh));
    }

    /** Any size that reaches a paint has to be a real, sane number. */
    float safeSp(float sp) {
        if (!(sp > 0f) || Float.isNaN(sp) || Float.isInfinite(sp)) return 15f;
        return Math.max(8f, Math.min(34f, sp));
    }

    boolean pageStartsSurah(int page) { return verseAt(pageFirstVerse(page))[1] == 1; }

    /** The basmala taken off the front of a surah's first ayah, so it can sit on its own line. */
    /** The basmala exactly as this mushaf text writes it, so the match is byte-for-byte. */
    String basmalaText() {
        try {
            String b = quran.get(0).get(0).trim();
            if (b.length() > 10) return b;
        } catch (Throwable ignored) { }
        return BASMALA;
    }

    /** The surah heading as it runs in the text, with the basmala under it where the surah has one. */
    CharSequence surahBanner(int surah) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        int a = b.length();
        b.append("\n\u0633\u0648\u0631\u0629 ").append(Content.SURAHS[surah - 1]).append("\n");
        b.setSpan(new StyleSpan(Typeface.BOLD), a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new ForegroundColorSpan(GREEN), a, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (surah != 1 && surah != 9) {
            int c = b.length();
            b.append(basmalaText()).append("\n");
            b.setSpan(new ForegroundColorSpan(GREEN), c, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return b;
    }

    String withoutBasmala(String text) {
        String t = text == null ? "" : text;
        String b = basmalaText();
        if (t.startsWith(b)) return t.substring(b.length()).trim();
        return t;
    }

    /**
     * One page's text as a single spannable block: verses running together, each ending in the
     * end-of-ayah rosette U+06DD carrying its number, in the app accent. Offsets are recorded so a
     * long press can find the verse under the finger.
     */
    SpannableStringBuilder pageText(int page, ArrayList<int[]> spans) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int from = pageFirstVerse(page), to = pageEndVerse(page);
        int fromOff = pageStartOffset(page), toOff = pageEndOffset(page);
        for (int k = from; k <= to && k < totalVerses(); k++) {
            int[] v = verseAt(k);
            boolean atSurahStart = v[1] == 1 && (k != from || fromOff == 0);
            if (atSurahStart) sb.append(surahBanner(v[0]));
            String text = quran.get(v[0] - 1).get(v[1] - 1);
            if (v[1] == 1 && v[0] != 1) text = withoutBasmala(text);
            String run = text + "\u06dd" + ar(v[1]) + " ";
            int a0 = 0, a1 = run.length();
            if (pageRanges != null && pageTotal > 0) {
                if (k == from) a0 = Math.max(0, Math.min(run.length(), fromOff));
                if (k == to) a1 = Math.max(a0, Math.min(run.length(), toOff));
            }
            if (a1 <= a0) continue;
            int st = sb.length();
            String piece = run.substring(a0, a1);
            sb.append(piece);
            int mk = piece.indexOf(0x06DD);
            if (mk >= 0) sb.setSpan(new ForegroundColorSpan(GREEN), st + mk, st + piece.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            spans.add(new int[]{v[0], v[1], st});
        }
        return sb;
    }

    float spToPx(float sp) { return sp * getResources().getDisplayMetrics().scaledDensity; }

    StaticLayout makeLayout(CharSequence text, float sp, int width) {
        return makeLayout(text, sp, width, 0f);
    }

    /** Builds the page layout; lineH (when given) is the grid line height the text must sit on. */
    StaticLayout makeLayout(CharSequence text, float sp, int width, float lineH) {
        float size = safeSp(sp);
        float lh = (lineH > 0f && !Float.isNaN(lineH) && !Float.isInfinite(lineH)) ? lineH : 0f;
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(PAGE_INK);
        tp.setTextSize(spToPx(size));
        try { tp.setTypeface(getResources().getFont(R.font.amiri)); }
        catch (Exception ignored) { tp.setTypeface(face(false)); }
        float extra = 0f;
        if (lh > 0f) {
            Paint.FontMetricsInt fm = tp.getFontMetricsInt();
            extra = lh - (fm.descent - fm.ascent);
            if (!(extra > 0f) || Float.isNaN(extra) || Float.isInfinite(extra)) extra = 0f;
            extra = Math.min(extra, dp(60));
        }
        StaticLayout.Builder b = StaticLayout.Builder
                .obtain(text, 0, text.length(), tp, Math.max(1, width))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(extra, 1.0f)
                .setTextDirection(TextDirectionHeuristics.RTL);
        return b.build();
    }

    int layoutLineHeight(StaticLayout l, float sp) {
        if (l == null || l.getLineCount() == 0) return Math.max(1, Math.round(spToPx(sp) * 1.9f));
        return Math.max(1, l.getLineBottom(0) - l.getLineTop(0));
    }

    /** Page 3 (Al-Baqara 6-16) is the typical page; it sets the base size every page starts from. */
    static final int BASE_PAGE = 3;

    /**
     * Finds the base size once: the size at which a typical page fills its fifteen-line grid. Each
     * page then fine-tunes from there so it fills the page with its own text. Measured on one page
     * only, cached per width, and any failure leaves the safe size in place.
     */
    void ensurePageMetrics(int w, int h) {
        if (w <= 0 || h <= 0) return;
        if (pageWidth == w && pageHeight == h && pageSp > 0f && pageLineH > 0) return;
        pageWidth = w;
        pageHeight = h;
        try {
            if (prefs.getInt("pg_w", -1) == w && prefs.getInt("pg_h", -1) == h) {
                float sp = prefs.getFloat("pg_sp", 0f);
                int lh = prefs.getInt("pg_lh", 0);
                if (sp > 0f && lh > 0) { pageSp = sp; pageLineH = lh; return; }
            }
            int textW = w - 2 * dp(14);
            int bodyH = mushafBodyHeight(h, BASE_PAGE);
            ArrayList<int[]> spans = new ArrayList<>();
            CharSequence text = pageText(BASE_PAGE, spans);
            StaticLayout l0 = makeLayout(text, 20f, textW);
            float block0 = l0.getLineCount() * layoutLineHeight(l0, 20f);
            float sp = 20f * (float) Math.sqrt((double) bodyH / Math.max(1f, block0));
            sp = Math.max(9f, Math.min(30f, sp));
            for (int i = 0; i < 3; i++) {
                StaticLayout l = makeLayout(text, sp, textW);
                if (l.getLineCount() * layoutLineHeight(l, sp) <= bodyH) break;
                sp *= 0.96f;
            }
            pageSp = sp;
            pageLineH = layoutLineHeight(makeLayout(text, pageSp, textW), pageSp);
            prefs.edit().putInt("pg_w", w).putInt("pg_h", h)
                    .putFloat("pg_sp", pageSp).putInt("pg_lh", pageLineH).apply();
        } catch (Throwable t) {
            pageSp = 15f;
            pageLineH = 0;
        }
    }

    /**
     * The size one page uses: the size at which its own text makes exactly the fifteen lines of
     * the grid, so every page is full. Only the size moves, and only as far as the text needs.
     */
    /**
     * The size one page uses: the size at which that page's own text fills the full height of the
     * page with whole lines. Every line on the page shares that one size; the number of lines
     * follows from the viewport, which is how a printed mushaf and mainstream Quran apps work.
     */
    float fitPageSp(CharSequence text, int textW, int bodyH) {
        try {
            float base = safeSp(pageSp);
            if (textW <= 0 || bodyH <= 0) return base;
            float sp = base;
            float lo = base * 0.55f, hi = base * 2.0f;
            for (int i = 0; i < 12; i++) {
                StaticLayout l = makeLayout(text, sp, textW, 0f);
                float h = l.getHeight();
                if (!(h > 0f) || Float.isNaN(h)) break;
                float diff = bodyH - h;
                if (Math.abs(diff) <= bodyH * 0.015f) break;
                // Lines and line height both scale with the size, so the height scales with sp^2.
                float f = (float) Math.sqrt((double) bodyH / h);
                if (f > 1.15f) f = 1.15f;
                if (f < 0.87f) f = 0.87f;
                float next = Math.max(lo, Math.min(hi, sp * f));
                if (Math.abs(next - sp) < 0.05f) break;
                sp = safeSp(next);
            }
            return safeSp(sp);
        } catch (Throwable t) {
            return safeSp(pageSp);
        }
    }

    // ---------- the flow: one continuous run of words, wrapped into full lines ----------
    // The whole mushaf is wrapped once at a single glyph size: every line is filled to the width,
    // words keep their own width, and the space between them takes up the slack. Pages are then
    // just windows of whole lines, so a verse runs over a page break instead of leaving a short
    // line behind. Nothing here depends on the canonical 604-page map.
    static final int WORD = 0, HEAD = 1, BASM = 2;

    StringBuilder flowText = new StringBuilder();
    java.util.ArrayList<int[]> flowWords = new java.util.ArrayList<>();   // {start, end, verse, kind}
    java.util.ArrayList<float[]> flowWidths = new java.util.ArrayList<>(); // {width}
    int[][] flowLines;      // per line {firstWord, lastWord+1}
    int[] flowLineVerse;    // verse of a line's first word, -1 for a heading line
    int[] flowLineKind;     // WORD / HEAD / BASM
    int[][] flowPages;      // per page {firstLine, lastLine+1}
    int[] flowLinePage;     // page (1-based) of each line
    float flowSp = 0f, flowSpace = 0f, flowW = 0f, flowGrid = 0f;
    int flowBodyH = 0;

    TextPaint flowPaint() {
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(PAGE_INK);
        tp.setTextSize(spToPx(safeSp(flowSp > 0f ? flowSp : pageSp)));
        try { tp.setTypeface(getResources().getFont(R.font.amiri)); }
        catch (Exception ignored) { tp.setTypeface(face(false)); }
        return tp;
    }

    /**
     * Wraps the whole mushaf into lines at one size, then cuts those lines into pages. Words are
     * never stretched: a line is filled by sharing the leftover width between its spaces, and a
     * line may squeeze its spaces by up to a fifth to avoid carrying a single word over.
     */
    void buildFlow(int contentW, int bodyH, float sp) {
        if (contentW <= 0 || bodyH <= 0 || !(sp > 0f)) return;
        if (flowLines != null && flowW == contentW && flowBodyH == bodyH
                && Math.abs(flowSp - sp) < 0.01f) return;
        loadQuran();
        buildVerseIndex();
        flowSp = sp;
        flowW = contentW;
        flowBodyH = bodyH;
        flowText = new StringBuilder();
        flowWords = new java.util.ArrayList<>();
        flowWidths = new java.util.ArrayList<>();
        try {
            TextPaint tp = flowPaint();
            float spaceW = tp.measureText(" ");
            if (!(spaceW > 0f)) spaceW = 6f;
            flowSpace = spaceW;
            int total = totalVerses();
            java.util.ArrayList<int[]> words = flowWords;
            java.util.ArrayList<float[]> widths = flowWidths;
            java.util.ArrayList<Integer> kinds = new java.util.ArrayList<>();
            for (int k = 0; k < total; k++) {
                int[] v = verseAtSafe(k);
                if (v[1] == 1) {
                    addFlowWord(words, widths, kinds, "سورة " + Content.SURAHS[v[0] - 1], k, HEAD, tp);
                    if (v[0] != 1 && v[0] != 9) addFlowWord(words, widths, kinds, basmalaText(), k, BASM, tp);
                }
                String t = verseText(k);
                for (String w : t.split(" ")) {
                    if (w.length() == 0) continue;
                    addFlowWord(words, widths, kinds, w, k, WORD, tp);
                }
                glueFlowWord(words, widths, "\u06dd" + ar(v[1]), tp);
            }
            int n = words.size();
            int[] kind = new int[n];
            for (int i = 0; i < n; i++) kind[i] = kinds.get(i);

            // ---- wrap into lines ----
            java.util.ArrayList<int[]> lines = new java.util.ArrayList<>();
            java.util.ArrayList<Integer> lv = new java.util.ArrayList<>();
            java.util.ArrayList<Integer> lk = new java.util.ArrayList<>();
            int i = 0;
            while (i < n) {
                if (kind[i] == HEAD || kind[i] == BASM) {
                    lines.add(new int[]{i, i + 1});
                    lv.add(words.get(i)[2]);
                    lk.add(kind[i]);
                    i++;
                    continue;
                }
                int first = i;
                float sum = 0f;
                int cnt = 0;
                while (i < n && kind[i] == WORD) {
                    float ww = widths.get(i)[0];
                    float natural = sum + ww + (cnt > 0 ? flowSpace : 0f);
                    boolean rosette = flowText.charAt(words.get(i)[0]) == 0x06DD;
                    if (cnt > 0) {
                        float squeezed = sum + ww + (cnt) * flowSpace * 0.82f;
                        if (natural > contentW && squeezed > contentW) break;
                    }
                    sum += ww + (cnt > 0 ? flowSpace : 0f);
                    cnt++;
                    i++;
                }
                if (cnt == 0) { i++; continue; }
                lines.add(new int[]{first, i});
                lv.add(words.get(first)[2]);
                lk.add(WORD);
            }
            int ln = lines.size();
            if (ln < 3) return;
            int lpp = Math.max(3, Math.round(bodyH / (spToPx(sp) * 1.85f)));
            flowGrid = bodyH / (float) lpp;

            // ---- cut lines into pages: a heading never sits alone at the foot of a page ----
            java.util.ArrayList<int[]> pages = new java.util.ArrayList<>();
            int a = 0;
            int guard = 0;
            while (a < ln && guard++ < 6000) {
                int cut = Math.min(ln, a + lpp);
                while (cut > a + 3 && cut <= ln && (lk.get(cut - 1) == HEAD || lk.get(cut - 1) == BASM)) cut--;
                if (cut <= a) cut = Math.min(ln, a + lpp);
                pages.add(new int[]{a, cut});
                a = cut;
            }
            if (pages.isEmpty()) return;
            flowLines = lines.toArray(new int[lines.size()][]);
            flowLineVerse = new int[ln];
            flowLineKind = new int[ln];
            for (int j = 0; j < ln; j++) { flowLineVerse[j] = lv.get(j); flowLineKind[j] = lk.get(j); }
            flowPages = pages.toArray(new int[pages.size()][]);
            flowLinePage = new int[ln];
            for (int pi = 0; pi < flowPages.length; pi++)
                for (int j = flowPages[pi][0]; j < flowPages[pi][1]; j++) flowLinePage[j] = pi + 1;
        } catch (Throwable t) {
            flowLines = null;
            flowPages = null;
        }
    }

    /** Joins a suffix (the ayah rosette) onto the word just added, with no space between. */
    void glueFlowWord(java.util.ArrayList<int[]> words, java.util.ArrayList<float[]> widths,
                      String suffix, Paint tp) {
        if (words.isEmpty()) return;
        int[] last = words.get(words.size() - 1);
        flowText.append(suffix);
        last[1] = flowText.length();
        flowText.append(' ');
        widths.set(widths.size() - 1, new float[]{tp.measureText(flowText, last[0], last[1])});
    }

    void addFlowWord(java.util.ArrayList<int[]> words, java.util.ArrayList<float[]> widths,
                     java.util.ArrayList<Integer> kinds, String w, int verse, int kind, Paint tp) {
        int st = flowText.length();
        flowText.append(w);
        words.add(new int[]{st, flowText.length(), verse, kind});
        widths.add(new float[]{tp.measureText(w)});
        kinds.add(kind);
        flowText.append(' ');
    }

    int flowPageCount() { return flowPages != null && flowPages.length > 0 ? flowPages.length : 0; }

    /** The page a verse actually lands on in the flow. */
    int flowPageOfVerse(int verse) {
        if (flowLines == null) return 0;
        for (int j = 0; j < flowLines.length; j++) {
            if (flowLineKind[j] != WORD) continue;
            if (flowLineVerse[j] <= verse && (j + 1 >= flowLines.length || flowLineVerse[j + 1] > verse))
                return flowLinePage[j];
        }
        return flowPageCount();
    }

    View buildMushafPage(int page) {
        try {
            return new MushafPage(page);
        } catch (Throwable t) {
            TextView tv = new TextView(this);
            tv.setBackgroundColor(PAGE_BG);
            tv.setTextColor(PAGE_INK);
            tv.setTextSize(15f);
            tv.setPadding(dp(16), dp(16), dp(16), dp(16));
            try { tv.setText(pageText(page, new ArrayList<>())); } catch (Throwable ignored) { tv.setText(""); }
            return tv;
        }
    }

    /**
     * One mushaf page drawn as a single laid-out text block on the page itself: quiet top row,
     * decorated surah band and basmala when a surah begins here, the verses justified across the
     * width, and the page number at the foot.
     */
    class MushafPage extends View {
        final int page;
        StaticLayout layout;
        CharSequence text;
        int[] segStart = new int[0];
        int[] segSurah = new int[0];
        int[] segAyah = new int[0];
        boolean band, basmala;
        String surahName = "";
        final GestureDetector gesture;

        MushafPage(int page) {
            super(MainActivity.this);
            this.page = page;
            setBackgroundColor(PAGE_BG);
            band = false;
            if (band) {
                int[] fv = verseAt(pageFirstVerse(page));
                surahName = Content.SURAHS[fv[0] - 1];
                String first = quran.get(fv[0] - 1).get(fv[1] - 1);
                basmala = fv[0] != 1 && first.startsWith(basmalaText());
            }
            gesture = new GestureDetector(MainActivity.this, new GestureDetector.SimpleOnGestureListener() {
                @Override public void onLongPress(MotionEvent e) { pickVerse(e.getX(), e.getY()); }
            });
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            build(w, h);
        }

        float usedSp = 15f;
        void build(int w, int h) {
            try {
                if (w <= 0 || h <= 0) return;
                ArrayList<int[]> spans = new ArrayList<>();
                text = pageText(page, spans);
                int textW = Math.max(1, w - 2 * dp(14));
                int bodyH = mushafBodyHeight(h, page);
                usedSp = safeSp(pageSp);
                buildFlow(textW, bodyH, usedSp);
                if (flowPages != null && flowPages.length > 0) {
                    text = null;
                    layout = null;
                } else {
                    text = pageText(page, spans);
                    layout = makeLayout(text, usedSp, textW, 0f);
                }
                segStart = new int[spans.size()];
                segSurah = new int[spans.size()];
                segAyah = new int[spans.size()];
                for (int i = 0; i < spans.size(); i++) {
                    segStart[i] = spans.get(i)[2];
                    segSurah[i] = spans.get(i)[0];
                    segAyah[i] = spans.get(i)[1];
                }
            } catch (Throwable t) {
                // Last resort: plain sized text, no grid, so the page still shows and never throws.
                try {
                    ArrayList<int[]> spans2 = new ArrayList<>();
                    text = pageText(page, spans2);
                    usedSp = 14f;
                    layout = makeLayout(text, usedSp, Math.max(1, w - 2 * dp(14)), 0f);
                } catch (Throwable t2) {
                    layout = null;
                }
            }
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            try {
                drawPage(c);
            } catch (Throwable ignored) { }
        }

        void drawPage(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(face(false));
            p.setTextSize(dp(11));
            p.setColor(PAGE_QUIET);
            int[] fv = verseAt(pageFirstVerse(page));
            c.drawText("\u0627\u0644\u062c\u0632\u0621 " + ar(juzOf(fv[0], fv[1])), dp(14), dp(18), p);
            String top = band ? "\u0633\u0648\u0631\u0629 " + surahName : "\u0633\u0648\u0631\u0629 " + Content.SURAHS[fv[0] - 1];
            p.setTextAlign(Paint.Align.RIGHT);
            c.drawText(top, w - dp(14), dp(18), p);

            if (band) {
                float topY = mushafTopRowH();
                RectF r = new RectF(dp(14), topY, w - dp(14), topY + mushafBandH());
                Paint bandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                bandPaint.setColor(PAGE_BAND);
                c.drawRoundRect(r, dp(6), dp(6), bandPaint);
                Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
                line.setStyle(Paint.Style.STROKE);
                line.setStrokeWidth(dp(1));
                line.setColor(GREEN);
                c.drawRoundRect(r, dp(6), dp(6), line);
                RectF r2 = new RectF(r.left + dp(4), r.top + dp(4), r.right - dp(4), r.bottom - dp(4));
                c.drawRoundRect(r2, dp(4), dp(4), line);
                Paint d = new Paint(Paint.ANTI_ALIAS_FLAG);
                d.setColor(GREEN);
                float cy = (r.top + r.bottom) / 2f;
                for (int side = 0; side < 2; side++) {
                    float cx = side == 0 ? r.left + dp(18) : r.right - dp(18);
                    c.save();
                    c.rotate(45f, cx, cy);
                    c.drawRect(cx - dp(4), cy - dp(4), cx + dp(4), cy + dp(4), d);
                    c.restore();
                }
                Paint bt = new Paint(Paint.ANTI_ALIAS_FLAG);
                bt.setTypeface(face(true));
                bt.setTextSize(dp(19));
                bt.setColor(GREEN);
                bt.setTextAlign(Paint.Align.CENTER);
                c.drawText("\u0633\u0648\u0631\u0629 " + surahName, w / 2f, cy + dp(6), bt);

                if (basmala) {
                    Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    try { bp.setTypeface(getResources().getFont(R.font.amiri)); } catch (Exception ignored) { }
                    bp.setTextSize(spToPx(pageSp) * 1.15f);
                    bp.setColor(PAGE_INK);
                    bp.setTextAlign(Paint.Align.CENTER);
                    c.drawText(basmalaText(), w / 2f, r.bottom + dp(24), bp);
                }
            }

            drawJustifiedLines(c, w);

            Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
            try { fp.setTypeface(getResources().getFont(R.font.amiri)); } catch (Exception ignored) { }
            fp.setTextSize(dp(11));
            fp.setColor(PAGE_QUIET);
            fp.setTextAlign(Paint.Align.CENTER);
            c.drawText(ar(page), w / 2f, h - dp(8), fp);
        }

        /**
         * Every line is drawn word by word at one constant glyph size: the words keep their own
         * width and the extra space is shared out between them, so both edges are flush and no
         * line is ever stretched larger than another. This is how a printed mushaf justifies.
         */
        void drawJustifiedLines(Canvas c, int w) {
            if (flowPages != null && flowPages.length > 0) { drawFlow(c, w); return; }
            if (layout == null || text == null) return;
            float left = dp(14), right = w - dp(14);
            float contentW = right - left;
            if (contentW <= 0) return;
            Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
            ink.set(layout.getPaint());
            ink.setColor(PAGE_INK);
            ink.setTextAlign(Paint.Align.RIGHT);
            Paint accent = new Paint(ink);
            accent.setColor(GREEN);
            int lines = layout.getLineCount();
            float baseY = mushafBodyTop(page);
            for (int i = 0; i < lines; i++) {
                int s0 = layout.getLineStart(i), s1 = layout.getLineEnd(i);
                while (s1 > s0 && Character.isWhitespace(text.charAt(s1 - 1))) s1--;
                if (s1 <= s0) continue;
                java.util.ArrayList<int[]> words = new java.util.ArrayList<>();
                int k = s0;
                while (k < s1) {
                    while (k < s1 && Character.isWhitespace(text.charAt(k))) k++;
                    int st = k;
                    while (k < s1 && !Character.isWhitespace(text.charAt(k))) k++;
                    if (k > st) words.add(new int[]{st, k});
                }
                if (words.isEmpty()) continue;
                float total = 0f;
                for (int[] wd : words) total += ink.measureText(text, wd[0], wd[1]);
                int gaps = words.size() - 1;
                float extra = 0f;
                if (gaps > 0 && total < contentW) {
                    extra = (contentW - total) / gaps;
                    // Never open a gap wider than three normal spaces: a short closing line keeps
                    // its natural spacing instead of turning into rivers.
                    float spaceW = ink.measureText(" ");
                    if (spaceW > 0f && extra > spaceW * 3f) extra = spaceW * 3f;
                }
                float x = right;
                float y = baseY + layout.getLineBaseline(i);
                for (int[] wd : words) {
                    Paint use = text.charAt(wd[0]) == 0x06DD ? accent : ink;
                    float ww = use.measureText(text, wd[0], wd[1]);
                    c.drawText(text, wd[0], wd[1], x, y, use);
                    x -= ww + extra;
                }
            }
        }

        /**
         * Draws this page's lines from the flow: words at one glyph size, the leftover width shared
         * between them so every line reaches both edges, headings centred.
         */
        void drawFlow(Canvas c, int w) {
            try {
                float left = dp(14), right = w - dp(14);
                float contentW = right - left;
                if (contentW <= 0f) return;
                Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
                ink.setTypeface(face(false));
                ink.setTextSize(spToPx(safeSp(flowSp)));
                try { ink.setTypeface(getResources().getFont(R.font.amiri)); } catch (Exception ignored) { }
                ink.setColor(PAGE_INK);
                ink.setTextAlign(Paint.Align.RIGHT);
                Paint accent = new Paint(ink);
                accent.setColor(GREEN);
                Paint head = new Paint(ink);
                head.setColor(GREEN);
                head.setFakeBoldText(true);
                head.setTextAlign(Paint.Align.CENTER);
                int p = Math.max(1, Math.min(flowPages.length, page));
                int[] r = flowPages[p - 1];
                float y = mushafBodyTop(page);
                float spaceW = Math.max(1f, ink.measureText(" "));
                for (int j = r[0]; j < r[1] && j < flowLines.length; j++) {
                    float baseline = y + flowGrid * 0.76f;
                    if (flowLineKind[j] == HEAD) {
                        drawSurahBand(c, left, right, y, flowGrid, j, head);
                    } else if (flowLineKind[j] == BASM) {
                        // The basmala is a normal line of the text: same font, same size, in ink.
                        int wi = flowLines[j][0];
                        int[] wd = flowWords.get(wi);
                        Paint bp = new Paint(ink);
                        bp.setTextAlign(Paint.Align.CENTER);
                        c.drawText(flowText, wd[0], wd[1], w / 2f, baseline, bp);
                    } else {
                        int a = flowLines[j][0], b = flowLines[j][1];
                        float sum = 0f;
                        for (int i = a; i < b; i++) sum += flowWidths.get(i)[0];
                        int gaps = b - a - 1;
                        float extra = 0f;
                        if (gaps > 0) {
                            extra = (contentW - sum) / gaps;
                            float maxGap = spaceW * 3.2f;
                            float minGap = spaceW * 0.78f;
                            if (extra > maxGap) extra = maxGap;
                            if (extra < minGap) extra = minGap;
                        }
                        float x = right;
                        for (int i = a; i < b; i++) {
                            int[] wd = flowWords.get(i);
                            float ww = flowWidths.get(i)[0];
                            int dd = -1;
                            for (int q = wd[0]; q < wd[1]; q++)
                                if (flowText.charAt(q) == 0x06DD) { dd = q; break; }
                            if (dd > wd[0]) {
                                c.drawText(flowText, wd[0], dd, x, baseline, ink);
                                float pw = ink.measureText(flowText, wd[0], dd);
                                c.drawText(flowText, dd, wd[1], x - pw, baseline, accent);
                            } else if (dd == wd[0]) {
                                c.drawText(flowText, wd[0], wd[1], x, baseline, accent);
                            } else {
                                c.drawText(flowText, wd[0], wd[1], x, baseline, ink);
                            }
                            x -= ww + extra;
                        }
                    }
                    y += flowGrid;
                }
            } catch (Throwable ignored) { }
        }

        /**
         * The surah header exactly as a Madani mushaf prints it: a framed band with a double rule,
         * a diamond at each end and the surah name centred inside. It sits on one line of the flow,
         * so it is measured with the text and can never be the last thing on a page.
         */
        void drawSurahBand(Canvas c, float left, float right, float top, float h, int line, Paint namePaint) {
            try {
                float pad = h * 0.10f;
                RectF r = new RectF(left, top + pad, right, top + h - pad);
                Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
                fill.setColor(PAGE_BAND);
                c.drawRoundRect(r, dp(5), dp(5), fill);
                Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setColor(GREEN);
                stroke.setStrokeWidth(1.2f * getResources().getDisplayMetrics().density);
                c.drawRoundRect(r, dp(5), dp(5), stroke);
                RectF in = new RectF(r.left + dp(3), r.top + dp(3), r.right - dp(3), r.bottom - dp(3));
                stroke.setStrokeWidth(0.8f * getResources().getDisplayMetrics().density);
                c.drawRoundRect(in, dp(3), dp(3), stroke);
                Paint d = new Paint(Paint.ANTI_ALIAS_FLAG);
                d.setColor(GREEN);
                float cy = (r.top + r.bottom) / 2f;
                for (int side = 0; side < 2; side++) {
                    float cx = side == 0 ? r.left + dp(14) : r.right - dp(14);
                    c.save();
                    c.rotate(45f, cx, cy);
                    c.drawRect(cx - dp(4), cy - dp(4), cx + dp(4), cy + dp(4), d);
                    c.restore();
                }
                int wi = flowLines[line][0];
                int[] wd = flowWords.get(wi);
                Paint np = new Paint(namePaint);
                np.setTextAlign(Paint.Align.CENTER);
                np.setTextSize(np.getTextSize() * 0.92f);
                c.drawText(flowText, wd[0], wd[1], (left + right) / 2f, cy + np.getTextSize() * 0.34f, np);
            } catch (Throwable ignored) { }
        }

        /** The closing line is stretched to the full width so both edges end flush, like print. */
        @Override public boolean onTouchEvent(MotionEvent e) {
            gesture.onTouchEvent(e);
            return true;
        }

        void pickVerse(float x, float y) {
            try {
                if (flowPages != null && flowPages.length > 0) {
                    int p = Math.max(1, Math.min(flowPages.length, page));
                    int[] r = flowPages[p - 1];
                    int li = (int) ((y - mushafBodyTop(page)) / Math.max(1f, flowGrid));
                    int j = r[0] + Math.max(0, Math.min(r[1] - r[0] - 1, li));
                    if (j < 0 || j >= flowLines.length) return;
                    int a = flowLines[j][0], b = flowLines[j][1];
                    int verse = flowLineVerse[j];
                    if (flowLineKind[j] != WORD) {
                        if (verse >= 0) { int[] vv = verseAtSafe(verse); verseMenu(vv[0], vv[1]); }
                        return;
                    }
                    for (int i = a; i < b; i++) {
                        int[] wd = flowWords.get(i);
                        if (x <= dp(14) + 0f) break;
                    }
                    if (verse >= 0) { int[] vv = verseAtSafe(verse); verseMenu(vv[0], vv[1]); }
                    return;
                }
                if (layout == null || segStart.length == 0) return;
                if (segSurah.length != segStart.length || segAyah.length != segStart.length) return;
                int ly = (int) (y - mushafBodyTop(page));
                if (ly < 0 || ly > layout.getHeight()) return;
                int line = layout.getLineForVertical(Math.min(ly, Math.max(0, layout.getHeight() - 1)));
                line = Math.max(0, Math.min(layout.getLineCount() - 1, line));
                int off = layout.getOffsetForHorizontal(line, Math.max(0f, x - dp(14)));
                int idx = 0;
                for (int i = 0; i < segStart.length; i++) if (off >= segStart[i]) idx = i;
                if (idx < 0 || idx >= segSurah.length) return;
                verseMenu(segSurah[idx], segAyah[idx]);
            } catch (Throwable ignored) { }
        }
    }

    /** The page stack: the page follows the finger and settles into place.
     *  A rightward drag goes to the next page (the incoming page comes in from the left, the way
     *  an Arabic mushaf is turned) and a leftward drag goes back. Only this horizontal swipe
     *  turns pages; vertical drags scroll the page and a finger that stays put opens the verse
     *  menu. */
    class SwipeArea extends FrameLayout {
        interface PageBuilder { View build(int page); }

        PageBuilder builder;
        Pager turner;
        int page;
        View current;
        View incoming;
        int pendingDir;
        boolean fromDrag;
        final int slop;
        float downX, downY, lastX, velocity;
        long lastT;
        boolean locked;

        SwipeArea(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        void showPage(final View pv, final int pageNo, final int slide) {
            removeAllViews();
            current = pv;
            incoming = null;
            pendingDir = 0;
            locked = false;
            page = pageNo;
            final Runnable add = () -> {
                addView(current, new FrameLayout.LayoutParams(-1, -1));
                if (slide != 0) {
                    current.setTranslationX(slide > 0 ? -dp(46) : dp(46));
                    current.setAlpha(0.5f);
                    current.animate().translationX(0f).alpha(1f).setDuration(180).start();
                }
            };
            // The first page is built before the container has been measured; fit it as soon as
            // there is a size to fit to, and only then show it.
            if (getWidth() > 0 && getHeight() > 0) add.run(); else post(add);
        }

        /** Builds the page the finger is pulling in, parked just off the side it comes from. */
        void beginDrag(float dx) {
            for (int i = getChildCount() - 1; i >= 0; i--) {
                View c = getChildAt(i);
                if (c != current) removeView(c);
            }
            incoming = null;
            pendingDir = dx > 0 ? 1 : -1;   // forward = swipe right
            int ni = page + pendingDir;
            if (builder != null && ni >= 1 && ni <= currentPageCount()) {
                View pv = builder.build(ni);
                incoming = pv;
                addView(incoming, new FrameLayout.LayoutParams(-1, -1));
                incoming.setTranslationX(pendingDir > 0 ? -getWidth() : getWidth());
            }
        }

        void dragTo(float dx) {
            if (current == null) return;
            float w = Math.max(1, getWidth());
            float shift = incoming == null ? dx * 0.35f : dx;
            shift = Math.max(-w, Math.min(w, shift));
            current.setTranslationX(shift);
            if (incoming != null) incoming.setTranslationX((pendingDir > 0 ? -w : w) + shift);
        }

        void finishTurn() {
            final int dir = pendingDir;
            fromDrag = true;
            float w = Math.max(1, getWidth());
            if (current == null) {
                if (turner != null) turner.turn(dir);
                return;
            }
            current.animate().translationX(dir > 0 ? w : -w).setDuration(150)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> {
                        int before = page;
                        if (turner != null) turner.turn(dir);
                        // Edge of the mushaf: no page behind this one, so the page comes back.
                        if (page == before && current != null) {
                            current.animate().translationX(0f).setDuration(160)
                                    .setInterpolator(new DecelerateInterpolator()).start();
                        }
                    }).start();
            if (incoming != null) {
                incoming.animate().translationX(0f).setDuration(150)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
        }

        void settleBack() {
            float w = Math.max(1, getWidth());
            if (current != null) {
                current.animate().translationX(0f).setDuration(160)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
            final View inc = incoming;
            incoming = null;
            if (inc != null) {
                inc.animate().translationX(pendingDir > 0 ? -w : w).setDuration(160)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(() -> removeView(inc)).start();
            }
        }

        boolean claim(MotionEvent e) {
            float dx = e.getX() - downX, dy = e.getY() - downY;
            if (Math.abs(dx) > slop * 1.2f && Math.abs(dx) > Math.abs(dy) * 1.25f) {
                locked = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                beginDrag(dx);
                return true;
            }
            return false;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    lastX = downX;
                    lastT = e.getEventTime();
                    velocity = 0f;
                    locked = false;
                    pendingDir = 0;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    return locked || claim(e);
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    lastX = downX;
                    lastT = e.getEventTime();
                    velocity = 0f;
                    locked = false;
                    pendingDir = 0;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (!locked) claim(e);
                    if (!locked) return true;
                    float x = e.getX();
                    long t = e.getEventTime();
                    if (t > lastT) velocity = (x - lastX) / (float) (t - lastT) * 1000f;
                    lastX = x;
                    lastT = t;
                    dragTo(x - downX);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (!locked) return true;
                    float dx = e.getX() - downX;
                    long t = e.getEventTime();
                    if (t > lastT) velocity = (e.getX() - lastX) / (float) (t - lastT) * 1000f;
                    boolean far = Math.abs(dx) > getWidth() * 0.26f;
                    boolean fast = Math.abs(velocity) > 620f && Math.abs(dx) > dp(18);
                    boolean dirOk = (dx > 0 ? 1 : -1) == pendingDir;
                    if (e.getActionMasked() == MotionEvent.ACTION_UP && dirOk && (far || fast)) finishTurn();
                    else settleBack();
                    locked = false;
                    return true;
                }
            }
            return locked;
        }
    }

    /** Long-press menu for one verse: bookmark, copy, share. */
    void verseMenu(final int surah, final int ayah) {
        final String ref = "سورة " + Content.SURAHS[surah - 1] + " — الآية " + ar(ayah);
        final String full = quran.get(surah - 1).get(ayah - 1) + " ﴿" + ar(ayah) + "﴾\n(" + ref + ")";
        new AlertDialog.Builder(this)
                .setTitle(ref)
                .setItems(new String[]{"علامة مرجعية 🔖", "نسخ الآية", "مشاركة الآية"}, (d, which) -> {
                    if (which == 0) {
                        toast(db.toggleBookmark(surah, ayah) ? "أُضيفت علامة مرجعية 🔖" : "أُزيلت العلامة");
                    } else if (which == 1) {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("آية", full));
                        toast("نُسخت الآية ✓");
                    } else {
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("text/plain");
                        send.putExtra(Intent.EXTRA_TEXT, full);
                        startActivity(Intent.createChooser(send, "مشاركة الآية"));
                    }
                }).show();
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
                        final int ayahNo = a + 1;
                        LinearLayout c = card();
                        c.addView(tv("سورة " + Content.SURAHS[s] + " — آية " + (a + 1), 13, GREEN2, true));
                        c.addView(tv(ayahs.get(a), 17, INK, false));
                        c.setOnClickListener(view -> open(() -> readerAt(surah, ayahNo)));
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
            c.setOnClickListener(v -> open(() -> readerAt(m[0], m[1])));
            body.addView(c);
        }
        return scroll(page);
    }

    View ajzaView() {
        LinearLayout page = pageWithHeader("أجزاء القرآن", "اضغط على الجزء لقراءته متصلاً كصفحة مصحف");
        LinearLayout body = column(); page.addView(body);
        for (int j = 0; j < 30; j++) {
            int surah = Content.JUZ_STARTS[j][0];
            int ayah = Content.JUZ_STARTS[j][1];
            LinearLayout c = card();
            c.addView(tv("الجزء " + ar(j + 1), 16, INK, true));
            c.addView(tv("يبدأ من سورة " + Content.SURAHS[surah - 1] + " — آية " + ar(ayah), 12, MUTED, false));
            final int jj = j + 1;
            c.setOnClickListener(v -> open(() -> juzView(jj)));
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
            c.setOnClickListener(v -> open(() -> readerAt(surah, ayah)));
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
            c.setOnClickListener(v -> open(() -> readerAt(surah, ayah)));
            body.addView(c);
        }
        return scroll(page);
    }

    // ---------- stats / achievements / review ----------
    View statsView() {
        LinearLayout page = column();
        page.addView(header("الإحصائيات", "تقدّمك عبر الأيام — قارن نفسك بنفسك فقط"));
        LinearLayout body = column();
        body.setPadding(0, dp(2), 0, dp(10));
        page.addView(body);
        String today = Db.today();

        LinearLayout trio = card();
        trio.setOrientation(LinearLayout.HORIZONTAL);
        trio.setPadding(dp(4), dp(16), dp(4), dp(16));
        trio.addView(statCol(db.pointsOn(today) + "", "اليوم"), new LinearLayout.LayoutParams(0, -2, 1));
        trio.addView(statDivider());
        trio.addView(statCol(db.pointsBetween(Db.dayKeyOffset(-6), today) + "", "آخر 7 أيام"), new LinearLayout.LayoutParams(0, -2, 1));
        trio.addView(statDivider());
        trio.addView(statCol(db.totalPoints() + "", "الإجمالي"), new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(trio);

        LinearLayout chart = card();
        chart.addView(tv("نقاط آخر 7 أيام", 15, INK, true));
        int[] values = new int[7];
        String[] labels = new String[7];
        String[] dayNames = {"أحد", "اثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت"};
        for (int i = 0; i < 7; i++) {
            int offset = i - 6;
            values[i] = db.pointsOn(Db.dayKeyOffset(offset));
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.DAY_OF_MONTH, offset);
            labels[i] = dayNames[cal.get(Calendar.DAY_OF_WEEK) - 1];
        }
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(-1, dp(160));
        chlp.topMargin = dp(8);
        chart.addView(new BarChartView(this, values, labels), chlp);
        body.addView(chart);

        LinearLayout rows = card();
        rows.setPadding(dp(16), dp(2), dp(16), dp(2));
        rows.addView(statRow("أيام أكملت فيها الصلوات الخمس", db.daysWithPrayers(5) + ""));
        rows.addView(hair());
        rows.addView(statRow("أيام نشطة", countActiveDays() + ""));
        rows.addView(hair());
        rows.addView(statRow("ركعات النوافل", db.totalLogCount("nafl") + ""));
        rows.addView(hair());
        rows.addView(statRow("وحدات الورد المنجزة", db.totalLogCount("quran_pages") + ""));
        rows.addView(hair());
        rows.addView(statRow("أيام أتممت فيها الأذكار", countAdhkarDays() + ""));
        rows.addView(hair());
        rows.addView(statRow("المستوى", levelName()));
        body.addView(rows);

        LinearLayout calendarCard = card();
        Calendar nowCal = Calendar.getInstance();
        String[] monthNames = {"يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"};
        LinearLayout calHead = rowWrap();
        calHead.addView(tv("تقويم " + monthNames[nowCal.get(Calendar.MONTH)] + " " + nowCal.get(Calendar.YEAR), 15, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        calHead.addView(tv("اضغط أي يوم", 11, MUTED, false));
        calendarCard.addView(calHead);

        String[] weekLetters = {"س", "ح", "ن", "ث", "ر", "خ", "ج"};
        LinearLayout letters = new LinearLayout(this);
        letters.setOrientation(LinearLayout.HORIZONTAL);
        letters.setPadding(0, dp(12), 0, dp(2));
        for (String w : weekLetters) {
            TextView wv = tv(w, 11, MUTED, false);
            wv.setGravity(Gravity.CENTER);
            letters.addView(wv, new LinearLayout.LayoutParams(0, -2, 1));
        }
        calendarCard.addView(letters);

        int firstDow = nowCal.get(Calendar.DAY_OF_WEEK) - 1;
        int daysInMonth = nowCal.getActualMaximum(Calendar.DAY_OF_MONTH);
        LinearLayout weekRow = new LinearLayout(this);
        weekRow.setOrientation(LinearLayout.HORIZONTAL);
        weekRow.setPadding(0, dp(2), 0, dp(2));
        for (int i = 0; i < firstDow; i++) {
            weekRow.addView(new View(this), new LinearLayout.LayoutParams(0, dp(34), 1));
        }
        for (int day = 1; day <= daysInMonth; day++) {
            if ((firstDow + day - 1) % 7 == 0 && day > 1) {
                calendarCard.addView(weekRow);
                weekRow = new LinearLayout(this);
                weekRow.setOrientation(LinearLayout.HORIZONTAL);
                weekRow.setPadding(0, dp(2), 0, dp(2));
            }
            Calendar dc = (Calendar) nowCal.clone();
            dc.set(Calendar.DAY_OF_MONTH, day);
            final String dateKey = Db.dayKey(dc);
            boolean isToday = dateKey.equals(today);
            boolean hasPoints = db.pointsOn(dateKey) > 0;
            TextView dv = tv(String.valueOf(day), 12, isToday ? Color.WHITE : (hasPoints ? INK : MUTED), isToday || hasPoints);
            dv.setGravity(Gravity.CENTER);
            if (isToday) dv.setBackground(rounded(GREEN, 20));
            else if (hasPoints) dv.setBackground(rounded(SOFT, 20));
            dv.setOnClickListener(v -> open(() -> reviewView(dateKey)));
            LinearLayout.LayoutParams dvp = new LinearLayout.LayoutParams(0, dp(34), 1);
            dvp.setMargins(dp(1), dp(1), dp(1), dp(1));
            weekRow.addView(dv, dvp);
        }
        calendarCard.addView(weekRow);
        body.addView(calendarCard);

        LinearLayout history = card();
        history.setPadding(dp(16), dp(2), dp(16), dp(2));
        history.addView(tv("سجل آخر 14 يوماً", 15, INK, true));
        for (int offset = 0; offset > -14; offset--) {
            String date = Db.dayKeyOffset(offset);
            LinearLayout row = rowWrap();
            row.setPadding(0, dp(10), 0, dp(10));
            row.addView(tv(date + (offset == 0 ? "  اليوم" : offset == -1 ? "  أمس" : ""), 13, INK, offset == 0), new LinearLayout.LayoutParams(0, -2, 1));
            TextView pv = tv(db.pointsOn(date) + " نقطة · " + db.countLogs(date, "prayer") + " من 5", 12, MUTED, false);
            pv.setGravity(Gravity.END);
            row.addView(pv, new LinearLayout.LayoutParams(0, -2, 1));
            final String d = date;
            row.setOnClickListener(v -> open(() -> reviewView(d)));
            history.addView(hair());
            history.addView(row);
        }
        body.addView(history);
        addStatsCards(body);
        return scroll(page);
    }

    View statCol(String value, String label) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.addView(tv(value, 19, INK, true));
        c.addView(tv(label, 11, MUTED, false));
        return c;
    }

    View statDivider() {
        View v = new View(this);
        v.setBackgroundColor(HAIR);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(30));
        lp.gravity = Gravity.CENTER_VERTICAL;
        v.setLayoutParams(lp);
        return v;
    }

    View statRow(String label, String value) {
        LinearLayout row = rowWrap();
        row.setPadding(0, dp(12), 0, dp(12));
        row.addView(tv(label, 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(tv(value, 13, MUTED, true));
        return row;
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
            float barW = slot * 0.5f;
            float base = h - dp(24);
            for (int i = 0; i < values.length; i++) {
                float barH = (base - dp(30)) * values[i] / max;
                float left = slot * i + (slot - barW) / 2;
                boolean last = i == values.length - 1;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(last ? GREEN : TRACK);
                canvas.drawRoundRect(new RectF(left, base - barH, left + barW, base), dp(7), dp(7), paint);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(face(true));
                paint.setColor(last ? GREEN : MUTED);
                paint.setTextSize(dp(12));
                canvas.drawText(String.valueOf(values[i]), left + barW / 2, base - barH - dp(7), paint);
                paint.setTypeface(face(false));
                paint.setColor(MUTED);
                paint.setTextSize(dp(11));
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
            c.addView(tv(a[2] + (ts > 0 ? " • حصلت عليه " + ltr(new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date(ts))) : ""), 12, MUTED, false));
            body.addView(c);
        }
        return scroll(page);
    }

    View reviewView(String date) {
        LinearLayout page = pageWithHeader("حصاد يومك", date);
        LinearLayout body = column(); page.addView(body);
        LinearLayout c = card();
        int prayers = db.countLogs(date, "prayer");
        c.addView(tv("🕌 الصلوات: " + prayers + " من 5", 16, INK, false));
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
        back.setOnClickListener(v -> open(() -> statsView()));
        LinearLayout wrap = card(); wrap.addView(back); body.addView(wrap);
        return scroll(page);
    }

    // ---------- more menu ----------
    View aboutView() {
        LinearLayout page = pageWithHeader("عن التطبيق", null);
        LinearLayout body = column();
        page.addView(body);
        LinearLayout c = card();
        c.setPadding(dp(18), dp(20), dp(18), dp(20));
        String[] paras = Content.ABOUT_TEXT.split("\n\n");
        for (int i = 0; i < paras.length; i++) {
            TextView msg = tv(paras[i], 16, INK, false);
            msg.setGravity(Gravity.RIGHT);
            msg.setTextDirection(View.TEXT_DIRECTION_RTL);
            msg.setLineSpacing(dp(4), 1.6f);
            if (i > 0) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(18);
                msg.setLayoutParams(lp);
            }
            c.addView(msg);
        }
        body.addView(c);
        return scroll(page);
    }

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
            {"عن التطبيق", "كلمة عن التطبيق"},
        };
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            LinearLayout c = card();
            c.addView(tv(items[i][0], 17, GREEN2, true));
            c.addView(tv(items[i][1], 12, MUTED, false));
            c.setOnClickListener(v -> {
                switch (idx) {
                    case 0: open(() -> adhkarListView()); break;
                    case 1: open(() -> tasbihView()); break;
                    case 2: open(() -> qiblaView()); break;
                    case 3: open(() -> namesView()); break;
                    case 4: open(() -> duasView()); break;
                    case 5: open(() -> statsView()); break;
                    case 6: open(() -> achievementsView()); break;
                    case 7: open(() -> reviewView(Db.dayKeyOffset(-1))); break;
                    case 8: open(() -> settingsView()); break;
                    default: open(() -> aboutView()); break;
                }
            });
            body.addView(c);
        }
        return scroll(page);
    }

    /**
     * The 99 names one at a time: a large name on a soft card, its number, and how far through the
     * list he has got. Tapping the card or swiping moves on; the position is remembered.
     */
    View namesView() {
        LinearLayout page = pageWithHeader("أسماء الله الحسنى", "«ولله الأسماء الحسنى فادعوه بها» — الأعراف ١٨٠");
        LinearLayout body = column(); page.addView(body);

        final int total = Content.NAMES_OF_ALLAH.length;
        final int[] pos = new int[]{Math.max(0, Math.min(total - 1, prefs.getInt("names_pos", 0)))};
        final int[] seen = new int[]{Math.max(1, Math.min(total, prefs.getInt("names_seen", 1)))};

        LinearLayout prog = card();
        final TextView progLabel = tv("", 13, MUTED, false);
        prog.addView(progLabel);
        final BarView bar = new BarView(this, 0f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(6));
        blp.topMargin = dp(8);
        prog.addView(bar, blp);
        body.addView(prog);

        LinearLayout big = card();
        big.setGravity(Gravity.CENTER);
        big.setPadding(dp(18), dp(18), dp(18), dp(18));
        big.setBackground(gradient(SOFT, CARD, 18));
        // Fixed height, so a short meaning never pulls the buttons up and a long one never pushes
        // them down: the card is the same size on every name and the content sits centred in it.
        LinearLayout.LayoutParams bigLp = new LinearLayout.LayoutParams(-1, dp(360));
        bigLp.setMargins(dp(16), dp(6), dp(16), dp(6));
        big.setLayoutParams(bigLp);
        final TextView num = tv("", 13, MUTED, false);
        num.setGravity(Gravity.CENTER);
        final TextView name = tv("", 44, GREEN, true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(10), 0, dp(10));
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        final TextView meaning = tv("", 17, INK, false);
        meaning.setGravity(Gravity.CENTER);
        meaning.setPadding(dp(6), 0, dp(6), dp(12));
        meaning.setMaxLines(4);
        meaning.setEllipsize(android.text.TextUtils.TruncateAt.END);
        final TextView hint = tv("اضغط للاسم التالي · اسحب للتنقل", 12, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        big.addView(num);
        big.addView(name);
        big.addView(meaning);
        big.addView(hint);
        body.addView(big);

        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setPadding(dp(16), dp(4), dp(16), dp(4));
        final Button prev = ghostBtn("السابق");
        final Button next = primaryBtn("التالي");
        navRow.addView(prev, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1);
        nlp.setMarginStart(dp(8));
        navRow.addView(next, nlp);
        body.addView(navRow);

        final Runnable show = () -> {
            int i = Math.max(0, Math.min(total - 1, pos[0]));
            name.setText(Content.NAMES_OF_ALLAH[i]);
            meaning.setText(Content.NAMES_MEANINGS[Math.max(0, Math.min(Content.NAMES_MEANINGS.length - 1, i))]);
            num.setText("الاسم " + ar(i + 1) + " من " + ar(total));
            if (i + 1 > seen[0]) seen[0] = i + 1;
            progLabel.setText("وصلت إلى " + ar(seen[0]) + " من " + ar(total) + " اسماً");
            bar.setRatio((float) seen[0] / total);
            prefs.edit().putInt("names_pos", i).putInt("names_seen", seen[0]).apply();
        };
        show.run();
        final Runnable go = () -> { if (pos[0] < total - 1) { pos[0]++; show.run(); } };
        final Runnable back = () -> { if (pos[0] > 0) { pos[0]--; show.run(); } };
        next.setOnClickListener(v -> go.run());
        prev.setOnClickListener(v -> back.run());
        big.setOnClickListener(v -> go.run());
        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                if (Math.abs(dx) < dp(60) || Math.abs(dx) < Math.abs(e2.getY() - e1.getY())) return false;
                // Same convention as the mushaf: a rightward swipe goes forward.
                if (dx > 0) go.run(); else back.run();
                return true;
            }
        });
        ScrollView sv = scroll(page);
        sv.setOnTouchListener((v, e) -> { gd.onTouchEvent(e); return false; });
        liveUpdate = show;
        return sv;
    }

    /** The rest of the numbers, all read from the same logs and points tables. */
    void addStatsCards(LinearLayout body) {
        String today = Db.today();
        String weekFrom = Db.dayKeyOffset(-6), monthFrom = Db.dayKeyOffset(-29);

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        grid.setPadding(dp(10), dp(2), dp(10), dp(2));
        grid.addView(statBox("الصلوات", ar(db.countLogs(today, "prayer")) + " / ٥", "اليوم"), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams g2 = new LinearLayout.LayoutParams(0, -2, 1);
        g2.setMarginStart(dp(8));
        grid.addView(statBox("هذا الأسبوع", ar(db.countLogsBetween("prayer", weekFrom, today)) + " صلاة",
                ar(db.countLogsBetween("prayer_jamaah", weekFrom, today)) + " جماعة"), g2);
        LinearLayout.LayoutParams g3 = new LinearLayout.LayoutParams(0, -2, 1);
        g3.setMarginStart(dp(8));
        grid.addView(statBox("من البداية", ar(db.totalLogCount("prayer")) + " صلاة",
                ar(db.totalLogCount("prayer_jamaah")) + " جماعة"), g3);
        body.addView(grid);

        LinearLayout adh = card();
        adh.addView(tv("الأذكار", 15, GREEN2, true));
        adh.addView(tv("اليوم " + ar(db.countLogs(today, "adhkar")) + " قسم  ·  الأسبوع " + ar(db.countLogsBetween("adhkar", weekFrom, today))
                + "  ·  الشهر " + ar(db.countLogsBetween("adhkar", monthFrom, today)) + "  ·  الكل " + ar(db.totalLogCount("adhkar")), 13, INK, false));
        adh.addView(tv("نقاط الأذكار: اليوم " + ar(db.pointsOnActivity(today, "adhkar")) + "  ·  الإجمالي " + ar(db.totalPointsActivity("adhkar")), 12, MUTED, false));
        body.addView(adh);

        int pagesAll = db.totalLogCount("quran_pages");
        LinearLayout quran = card();
        quran.addView(tv("القرآن", 15, GREEN2, true));
        quran.addView(tv("صفحات اليوم " + ar(db.getLog(today, "quran_pages", "pages")) + "  ·  الإجمالي " + ar(pagesAll) + " صفحة", 13, INK, false));
        quran.addView(tv("تقدّم الختمة " + ar(Math.round(pagesAll * 100f / 604f)) + "٪ من ٦٠٤ صفحة", 12, MUTED, false));
        BarView qb = new BarView(this, Math.min(1f, pagesAll / 604f));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, dp(6));
        qlp.topMargin = dp(8);
        quran.addView(qb, qlp);
        body.addView(quran);

        LinearLayout nafl = card();
        nafl.addView(tv("النوافل", 15, GREEN2, true));
        nafl.addView(tv("ركعات اليوم " + ar(db.sumLogs(today, "nafl")) + "  ·  الأسبوع " + ar(db.sumLogsBetween("nafl", weekFrom, today))
                + "  ·  الإجمالي " + ar(db.totalLogCount("nafl")), 13, INK, false));
        body.addView(nafl);

        LinearLayout dhikr = card();
        dhikr.addView(tv("الذكر والورد", 15, GREEN2, true));
        dhikr.addView(tv("أذكار إضافية اليوم " + ar(db.sumLogs(today, "dhikr")) + "  ·  الإجمالي " + ar(db.totalLogCount("dhikr")), 13, INK, false));
        dhikr.addView(tv("أيام تحقّق الورد في آخر ٣٠ يوماً: " + ar(db.countLogsBetween("quran_goal", monthFrom, today)), 12, MUTED, false));
        body.addView(dhikr);

        LinearLayout streak = card();
        streak.addView(tv("الاستمرار", 15, GREEN2, true));
        streak.addView(tv("أيام متتابعة بالصلوات الخمس: " + ar(prayerStreak()), 13, INK, false));
        streak.addView(tv("أيام فيها صلوات: " + ar(db.daysWithPrayers(1)) + "  ·  بخمس صلوات: " + ar(db.daysWithPrayers(5)), 12, MUTED, false));
        body.addView(streak);
    }

    /** Consecutive days, ending today or yesterday, with all five prayers logged. */
    int prayerStreak() {
        int run = 0;
        boolean started = false;
        for (int d = 0; d < 400; d++) {
            String day = Db.dayKeyOffset(-d);
            boolean full = db.countLogs(day, "prayer") >= 5;
            if (full) { run++; started = true; }
            else if (!started && d == 0) { continue; }
            else break;
        }
        return run;
    }

    // ---------- adhan sound ----------
    static final String[] ADHAN_PREFS = {"adhan_uri_0", "adhan_uri_1", "adhan_uri_2",
            "adhan_uri_3", "adhan_uri_4", "adhan_uri_5"};
    final java.util.Map<Integer, TextView> adhanLabels = new java.util.HashMap<>();
    TextView defaultSoundLabel;
    TextView adhanOnStateTv;
    Button adhanOnBtn;
    TextView adhanLastTv;
    static final int REQ_SOUND_FILE = 501, REQ_SYSTEM_SOUND = 502;
    int pendingSoundPrayer = -1;

    String adhanUri(int prayer) {
        // One source of truth: whatever the player will actually use for this prayer.
        return AdhanService.soundFor(this, prayer);
    }

    String adhanOnState() {
        return prefs.getBoolean("adhan_on", true)
                ? "الأذان شغال وقت كل صلاة مفعّلة" : "الأذان مقفول — الإشعارات بس";
    }

    String adhanLastLine() {
        return "آخر محاولة: " + prefs.getString(AdhanService.LAST_KEY, "لسه محصلش");
    }

    /** Plays the adhan through the real service path and says exactly why if it cannot. */
    void testAdhanNow() { testAdhanFor(2); }

    void testAdhanFor(int idx) {
        String why = AdhanService.whyNoAdhan(this, idx);
        if (why != null) { adhanProblemDialog(why); return; }
        String res = AdhanService.startFor(this, idx, "تجربة الأذان");
        if (res != null) { adhanProblemDialog(res); return; }
        if (adhanLastTv != null) adhanLastTv.setText(adhanLastLine());
        toast("شغّال — كده هيشتغل " + (idx >= 0 ? "وقت صلاة " + PrayerTimes.NAMES_AR[idx] : "وقت الصلاة"));
    }

    void adhanProblemDialog(String why) {
        if (adhanLastTv != null) adhanLastTv.setText(adhanLastLine());
        new AlertDialog.Builder(this)
                .setTitle("الأذان مش هيشتغل")
                .setMessage(why)
                .setPositiveButton("شاشة الصلاحيات", (d, w) -> open(() -> permissionsView(), "perms"))
                .setNegativeButton("تمام", null)
                .show();
    }

    String soundLabel(String uri) {
        if (uri == null || uri.length() == 0) return "بدون صوت";
        if (uri.startsWith("asset:")) return "الأذان المدمج في التطبيق";
        String u = Uri.decode(uri);
        int slash = u.lastIndexOf('/');
        String name = slash >= 0 && slash + 1 < u.length() ? u.substring(slash + 1) : u;
        if (name.length() > 34) name = name.substring(0, 34) + "…";
        return name;
    }

    void playSound(String uri) {
        if (uri == null || uri.length() == 0) { toast("اختر صوتاً أولاً"); return; }
        try {
            Intent play = new Intent(this, AdhanService.class);
            play.putExtra("uri", uri);
            play.putExtra("title", "تجربة الصوت");
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(play); else startService(play);
        } catch (Throwable t) { toast("تعذّر تشغيل الصوت"); }
    }

    View adhanView() {
        LinearLayout page = pageWithHeader("صوت الأذان", "كل الأصوات تعمل بدون إنترنت");
        LinearLayout body = column(); page.addView(body);

        LinearLayout on = card();
        on.addView(tv("الأذان وقت الصلاة", 16, GREEN2, true));
        adhanOnStateTv = tv(adhanOnState(), 13, MUTED, false);
        on.addView(adhanOnStateTv);
        adhanOnBtn = primaryBtn(prefs.getBoolean("adhan_on", true) ? "إيقاف الأذان" : "تشغيل الأذان");
        adhanOnBtn.setOnClickListener(v -> {
            boolean now = !prefs.getBoolean("adhan_on", true);
            prefs.edit().putBoolean("adhan_on", now).apply();
            adhanOnStateTv.setText(adhanOnState());
            adhanOnBtn.setText(now ? "إيقاف الأذان" : "تشغيل الأذان");
            PrayerScheduler.scheduleAll(this);
        });
        on.addView(adhanOnBtn);
        Button testNow = primaryBtn("جرّب الأذان الآن");
        testNow.setOnClickListener(v -> testAdhanNow());
        on.addView(testNow);
        String adhanWhy = AdhanService.whyNoAdhan(this, -1);
        if (adhanWhy != null) {
            TextView warn = tv("✗ " + adhanWhy, 12, Color.RED, false);
            warn.setPadding(0, dp(8), 0, 0);
            on.addView(warn);
        }
        adhanLastTv = tv(adhanLastLine(), 12, MUTED, false);
        adhanLastTv.setPadding(0, dp(8), 0, 0);
        on.addView(adhanLastTv);
        body.addView(on);

        LinearLayout common = card();
        common.addView(tv("الصوت الافتراضي لكل الصلوات", 15, GREEN2, true));
        defaultSoundLabel = tv(soundLabel(adhanUri(-1)), 13, INK, false);
        common.addView(defaultSoundLabel);
        Button defPick = ghostBtn("اختيار صوت");
        defPick.setOnClickListener(v -> pickSound(-1));
        Button defTest = ghostBtn("تجربة");
        defTest.setOnClickListener(v -> testAdhanFor(-1));
        LinearLayout defRow = new LinearLayout(this);
        defRow.setOrientation(LinearLayout.HORIZONTAL);
        defRow.addView(defPick, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, -2, 1);
        dlp.setMarginStart(dp(8));
        defRow.addView(defTest, dlp);
        common.addView(defRow);
        body.addView(common);

        for (int i : new int[]{0, 2, 3, 4, 5}) {
            final int idx = i;
            LinearLayout c = card();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(tv(PrayerTimes.NAMES_AR[i] + (i == 0 ? " · صوت خاص للفجر" : ""), 15, INK, true));
            final TextView sub = tv(soundLabel(adhanUri(i)), 12, MUTED, false);
            col.addView(sub);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            Button test = ghostBtn("تجربة");
            test.setOnClickListener(v -> testAdhanFor(idx));
            Button pick = ghostBtn("تغيير");
            pick.setOnClickListener(v -> pickSound(idx));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, dp(38));
            blp.setMarginStart(dp(6));
            row.addView(test, blp);
            LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-2, dp(38));
            blp2.setMarginStart(dp(6));
            row.addView(pick, blp2);
            c.addView(row);
            adhanLabels.put(idx, sub);
            body.addView(c);
        }

        LinearLayout rem = card();
        rem.addView(tv("تذكيرات الأذكار", 16, GREEN2, true));
        final TextView remState = tv(prefs.getBoolean("adhkar_remind", true)
                ? "التذكيرات مفعّلة: صباح، مساء، نوم" : "التذكيرات مقفولة", 12, MUTED, false);
        rem.addView(remState);
        final Button remBtn = primaryBtn(prefs.getBoolean("adhkar_remind", true) ? "إيقاف التذكيرات" : "تشغيل التذكيرات");
        remBtn.setOnClickListener(v -> {
            boolean now = !prefs.getBoolean("adhkar_remind", true);
            prefs.edit().putBoolean("adhkar_remind", now).apply();
            remState.setText(now ? "التذكيرات مفعّلة: صباح، مساء، نوم" : "التذكيرات مقفولة");
            remBtn.setText(now ? "إيقاف التذكيرات" : "تشغيل التذكيرات");
            PrayerScheduler.scheduleAll(this);
        });
        rem.addView(remBtn);
        String[][] times = {{"adhkar_t_morning", "5:00", "الصباح"}, {"adhkar_t_evening", "17:00", "المساء"}, {"adhkar_t_sleep", "21:00", "النوم"}};
        final EditText[] inputs = new EditText[3];
        for (int k = 0; k < times.length; k++) {
            LinearLayout tr = new LinearLayout(this);
            tr.setOrientation(LinearLayout.HORIZONTAL);
            tr.setGravity(Gravity.CENTER_VERTICAL);
            tr.addView(tv("وقت تذكير " + times[k][2] + " — مثال " + ltr("5:00"), 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
            EditText e = new EditText(this);
            e.setText(prefs.getString(times[k][0], times[k][1]));
            e.setTextColor(INK);
            e.setTextSize(14);
            // A time field is a left-to-right value even inside an Arabic screen.
            e.setTextDirection(View.TEXT_DIRECTION_LTR);
            e.setGravity(Gravity.START);
            inputs[k] = e;
            tr.addView(e, new LinearLayout.LayoutParams(dp(90), -2));
            rem.addView(tr);
        }
        Button saveTimes = ghostBtn("حفظ الأوقات");
        saveTimes.setOnClickListener(v -> {
            for (int k = 0; k < times.length; k++) {
                String t = inputs[k].getText().toString().trim();
                prefs.edit().putString(times[k][0], t.length() == 0 ? times[k][1] : t).apply();
            }
            // Saving a time means he wants the reminders, so switch them on with it.
            prefs.edit().putBoolean("adhkar_remind", true).apply();
            remState.setText("التذكيرات مفعّلة: صباح، مساء، نوم");
            remBtn.setText("إيقاف التذكيرات");
            PrayerScheduler.scheduleAll(this);
            toast("حُفظت الأوقات وفُعّلت التذكيرات");
        });
        rem.addView(saveTimes);

        Button testRem = primaryBtn("تجربة التذكير الآن");
        testRem.setOnClickListener(v -> sendAdhkarTest());
        rem.addView(testRem);

        final TextView soundState = tv(soundChoiceLabel(), 12, MUTED, false);
        soundState.setPadding(0, dp(10), 0, 0);
        rem.addView(soundState);
        Button soundBtn = ghostBtn("تغيير نغمة التذكير (مع تجربة)");
        soundBtn.setOnClickListener(v -> {
            final String[] keys = {"chime", "chime2", "chime3", "chime4", "default"};
            final String[] names = new String[keys.length];
            for (int q = 0; q < keys.length; q++) names[q] = PrayerScheduler.adhkarToneName(keys[q]);
            new AlertDialog.Builder(this)
                    .setTitle("نغمة تذكير الأذكار — دوس تسمعها")
                    .setItems(names, (d, which) -> {
                        prefs.edit().putString("adhkar_sound", keys[which]).apply();
                        soundState.setText(soundChoiceLabel());
                        if ("default".equals(keys[which])) sendAdhkarTest();
                        else previewTone(keys[which]);
                    })
                    .setNegativeButton("إلغاء", null)
                    .show();
        });
        rem.addView(soundBtn);
        android.app.NotificationManager nm0 = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean notifOn = nm0 == null || nm0.areNotificationsEnabled();
        if (!notifOn) {
            TextView warn = tv("الإشعارات مقفولة لنور من إعدادات الموبايل، فلن يظهر أي تذكير حتى تسمح بها.", 12, MUTED, false);
            warn.setPadding(0, dp(8), 0, 0);
            rem.addView(warn);
            Button openNotif = ghostBtn("فتح إعدادات الإشعارات");
            openNotif.setOnClickListener(v -> open(() -> permissionsView(), "perms"));
            rem.addView(openNotif);
        }
        body.addView(rem);

        LinearLayout silent = card();
        silent.addView(tv("احترام الوضع الصامت", 16, GREEN2, true));
        final TextView silentState = tv(prefs.getBoolean("adhan_respect_silent", true)
                ? "مفعّل: لو الموبايل صامت أو اهتزاز، الأذان يفضل ساكت والإشعار يظهر"
                : "مقفول: الأذان هيشتغل حتى لو الموبايل صامت", 12, MUTED, false);
        silent.addView(silentState);
        final Button silentBtn = ghostBtn(prefs.getBoolean("adhan_respect_silent", true) ? "إلغاء الاحترام" : "تفعيل الاحترام");
        silentBtn.setOnClickListener(v -> {
            boolean now = !prefs.getBoolean("adhan_respect_silent", true);
            prefs.edit().putBoolean("adhan_respect_silent", now).apply();
            silentState.setText(now ? "مفعّل: لو الموبايل صامت أو اهتزاز، الأذان يفضل ساكت والإشعار يظهر"
                    : "مقفول: الأذان هيشتغل حتى لو الموبايل صامت");
            silentBtn.setText(now ? "إلغاء الاحترام" : "تفعيل الاحترام");
        });
        silent.addView(silentBtn);
        body.addView(silent);

        LinearLayout tips = card();
        tips.addView(tv("ملاحظات", 15, GREEN2, true));
        tips.addView(tv("• الصوت يشتغل كخدمة في الخلفية، وفي الإشعار زر إيقاف.\n"
                + "• لو الموبايل أوقف التطبيق، اسمح له بالعمل في الخلفية من شاشة الصلاحيات.\n"
                + "• وضع «عدم الإزعاج» يمنع الصوت إلا لو سمحت لنور بالوصول له.", 12, MUTED, false));
        Button permBtn2 = ghostBtn("صلاحيات التشغيل في الخلفية والصوت");
        permBtn2.setOnClickListener(v -> open(() -> permissionsView(), "perms"));
        tips.addView(permBtn2);
        body.addView(tips);
        return scroll(page);
    }

    String soundChoiceLabel() {
        return "النغمة: " + PrayerScheduler.adhkarToneName(prefs.getString("adhkar_sound", "chime"));
    }

    /** Plays one of the four bundled chimes so he can hear it before choosing. */
    void previewTone(String choice) {
        try {
            android.media.MediaPlayer mp = android.media.MediaPlayer.create(this,
                    PrayerScheduler.adhkarToneRes(choice));
            if (mp == null) return;
            mp.setOnCompletionListener(x -> { try { x.release(); } catch (Throwable ignored) { } });
            mp.start();
        } catch (Throwable ignored) { }
    }

    /** Posts the adhkar reminder through the real path, so he can hear it and see it now. */
    void sendAdhkarTest() {
        try {
            Intent i = new Intent(this, PrayerAlarmReceiver.class);
            i.putExtra("title", "أذكار الصباح");
            i.putExtra("body", "تجربة: كده هيوصلك تذكير الأذكار بصوت");
            i.putExtra("adhkar", true);
            i.putExtra("silent", false);
            i.putExtra("kind", "adhkar");
            sendBroadcast(i);
            toast("هيظهر التذكير دلوقتي — لو مش ظهر راجع صلاحية الإشعارات");
        } catch (Throwable t) { toast("تعذّر إرسال التذكير"); }
    }

    void pickSound(int prayer) {
        pendingSoundPrayer = prayer;
        new AlertDialog.Builder(this)
                .setTitle("من أين الصوت؟")
                .setItems(new String[]{"الأذان المدمج في التطبيق (يعمل بدون إنترنت)",
                                "ملف صوتي من الموبايل", "نغمة من نغمات النظام", "بدون صوت لهذه الصلاة"},
                        (d, which) -> {
                            if (which == 0) {
                                saveSound(Uri.parse("asset:adhan/azan_full.mp3"));
                            } else if (which == 1) {
                                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                                i.addCategory(Intent.CATEGORY_OPENABLE);
                                i.setType("audio/*");
                                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                try { startActivityForResult(i, REQ_SOUND_FILE); }
                                catch (Exception e) { toast("لا يوجد تطبيق لاختيار ملف"); }
                            } else if (which == 2) {
                                Intent i = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER);
                                i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,
                                        android.media.RingtoneManager.TYPE_ALARM);
                                i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
                                i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true);
                                try { startActivityForResult(i, REQ_SYSTEM_SOUND); }
                                catch (Exception e) { toast("لا يوجد تطبيق للنغمات"); }
                            } else {
                                saveSound(null);
                            }
                        })
                .show();
    }

    void saveSound(Uri uri) {
        String val = uri == null ? "" : uri.toString();
        String key = pendingSoundPrayer < 0 ? "adhan_uri" : ADHAN_PREFS[pendingSoundPrayer];
        // Choosing a sound means he wants to hear it, so switch the adhan on with it.
        prefs.edit().putString(key, val).putBoolean("adhan_on", true).apply();
        if (pendingSoundPrayer == 0) prefs.edit().putString("adhan_uri_fajr", val).apply();
        if (pendingSoundPrayer < 0) {
            if (defaultSoundLabel != null) defaultSoundLabel.setText(soundLabel(adhanUri(-1)));
        } else {
            TextView sub = adhanLabels.get(pendingSoundPrayer);
            if (sub != null) sub.setText(soundLabel(adhanUri(pendingSoundPrayer)));
        }
        if (adhanOnStateTv != null) adhanOnStateTv.setText(adhanOnState());
        if (adhanOnBtn != null) adhanOnBtn.setText("إيقاف الأذان");
        PrayerScheduler.scheduleAll(this);
        toast(val.length() == 0 ? "الصوت اتقفل لهذه الصلاة" : "اتحفظ الصوت ✓ — الأذان شغال");
    }

    // ---------- permissions ----------
    View permissionsView() {
        LinearLayout page = pageWithHeader("الصلاحيات", "عشان الأذان والتنبيهات يوصلوا في وقتهم");
        LinearLayout body = column(); page.addView(body);

        LinearLayout st = card();
        st.addView(tv("حالة الأذان دلوقتي", 16, GREEN2, true));
        boolean notifOk = true;
        android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) { try { notifOk = nm.areNotificationsEnabled(); } catch (Throwable ignored) { } }
        boolean exactOk = true;
        android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
        if (Build.VERSION.SDK_INT >= 31 && am != null) exactOk = PrayerScheduler.canExact(am);
        boolean battOk = false;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) { try { battOk = pm.isIgnoringBatteryOptimizations(getPackageName()); } catch (Throwable ignored) { } }
        android.media.AudioManager au = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        int ringer = android.media.AudioManager.RINGER_MODE_NORMAL;
        int vol = 1;
        if (au != null) {
            try { ringer = au.getRingerMode(); } catch (Throwable ignored) { }
            try { vol = au.getStreamVolume(android.media.AudioManager.STREAM_ALARM); } catch (Throwable ignored) { }
        }
        st.addView(statusLine("الإشعارات", notifOk, notifOk ? "مسموحة" : "مقفولة"));
        st.addView(statusLine("المنبهات الدقيقة", exactOk, exactOk ? "مسموحة" : "غير مسموحة"));
        st.addView(statusLine("العمل في الخلفية", battOk, battOk ? "مسموح" : "البطارية ممكن توقف التطبيق"));
        st.addView(statusLine("صوت المنبه في الموبايل", vol > 0, vol > 0 ? "مرفوع" : "على صفر"));
        String ringerText = ringer == android.media.AudioManager.RINGER_MODE_NORMAL ? "عادي"
                : ringer == android.media.AudioManager.RINGER_MODE_VIBRATE ? "اهتزاز" : "صامت";
        st.addView(statusLine("وضع الموبايل", ringer == android.media.AudioManager.RINGER_MODE_NORMAL, ringerText));
        String adhanWhy = AdhanService.whyNoAdhan(this, -1);
        TextView adhanState = tv(adhanWhy == null ? "✓ الأذان جاهز يشتغل وقت الصلاة" : "✗ " + adhanWhy,
                12, adhanWhy == null ? GREEN2 : Color.RED, false);
        adhanState.setPadding(0, dp(8), 0, 0);
        st.addView(adhanState);
        TextView lastTry = tv(adhanLastLine(), 12, MUTED, false);
        lastTry.setPadding(0, dp(8), 0, 0);
        st.addView(lastTry);
        Button testHere = primaryBtn("جرّب الأذان الآن");
        testHere.setOnClickListener(v -> testAdhanNow());
        st.addView(testHere);
        body.addView(st);

        LinearLayout c1 = card();
        c1.addView(tv("المنبهات الدقيقة", 16, GREEN2, true));
        c1.addView(tv("بدونها قد يتأخر التنبيه دقائق.", 12, MUTED, false));
        Button exact = primaryBtn("فتح إعدادات المنبهات الدقيقة");
        exact.setOnClickListener(v -> {
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) { toast("افتح إعدادات التطبيق واسمح بالمنبهات"); }
        });
        c1.addView(exact);
        body.addView(c1);

        LinearLayout c2 = card();
        c2.addView(tv("العمل في الخلفية (البطارية)", 16, GREEN2, true));
        c2.addView(tv("بعض الموبايلات توقف التطبيق فتضيع التنبيهات.", 12, MUTED, false));
        Button batt = primaryBtn("إعدادات البطارية");
        batt.setOnClickListener(v -> {
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                try { startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
                catch (Exception e2) { toast("افتح إعدادات البطارية واسمح لنور"); }
            }
        });
        c2.addView(batt);
        body.addView(c2);

        LinearLayout c3 = card();
        c3.addView(tv("عدم الإزعاج", 16, GREEN2, true));
        c3.addView(tv("لو وضع عدم الإزعاج شغال، الصوت مش هيطلع إلا لو سمحت لنور بالوصول.", 12, MUTED, false));
        Button dnd = ghostBtn("إعدادات عدم الإزعاج");
        dnd.setOnClickListener(v -> {
            try { startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); }
            catch (Exception e) { toast("افتح إعدادات عدم الإزعاج"); }
        });
        c3.addView(dnd);
        body.addView(c3);

        LinearLayout c4 = card();
        c4.addView(tv("إشعارات التطبيق", 16, GREEN2, true));
        Button notif = ghostBtn("فتح إعدادات الإشعارات");
        notif.setOnClickListener(v -> {
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
                startActivity(i);
            } catch (Exception e) { toast("افتح إعدادات الإشعارات"); }
        });
        c4.addView(notif);
        body.addView(c4);
        return scroll(page);
    }


    View statusLine(String label, boolean ok, String state) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(4), 0, dp(4));
        r.addView(tv(label, 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(tv((ok ? "✓ " : "✗ ") + state, 12, ok ? GREEN2 : Color.RED, false));
        return r;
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
        try {
            String raw = e.getText().toString().trim();
            StringBuilder ascii = new StringBuilder();
            for (int i = 0; i < raw.length(); i++) {
                char ch = raw.charAt(i);
                if (ch >= 0x0660 && ch <= 0x0669) ascii.append((char) ('0' + (ch - 0x0660)));
                else if (ch >= 0x06F0 && ch <= 0x06F9) ascii.append((char) ('0' + (ch - 0x06F0)));
                else if (ch == '-' || (ch >= '0' && ch <= '9')) ascii.append(ch);
            }
            if (ascii.length() == 0) return def;
            return Integer.parseInt(ascii.toString());
        } catch (Exception ex) { return def; }
    }

    View settingsView() {
        LinearLayout page = pageWithHeader("الإعدادات", "كل شيء محلي على جهازك");
        LinearLayout body = column(); page.addView(body);

        LinearLayout appearance = card();
        appearance.addView(tv("المظهر", 16, GREEN2, true));
        Switch dark = new Switch(this);
        dark.setText("الوضع الليلي");
        dark.setTextColor(INK);
        dark.setChecked(isDark());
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
        notif.addView(tv("إشعارات الصلاة المكتوبة تصل حتى لو كان الصوت مقفولاً.", 12, MUTED, false));
        Button adhanBtn = primaryBtn("صوت الأذان والأصوات");
        adhanBtn.setOnClickListener(v -> open(() -> adhanView(), "adhan"));
        notif.addView(adhanBtn);
        Button permBtn = ghostBtn("صلاحيات التشغيل في الخلفية والصوت");
        permBtn.setOnClickListener(v -> open(() -> permissionsView(), "perms"));
        notif.addView(permBtn);
        if (Build.VERSION.SDK_INT >= 31) {
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null && !am.canScheduleExactAlarms()) {
                notif.addView(tv("تنبيه الصلاة يحتاج إذن «المنبهات والتذكيرات الدقيقة»، وهو غير ممنوح الآن. "
                        + "بدونه قد يتأخر التنبيه دقائق، لأن أندرويد لا يوقظ التطبيق إلا في نوافذ محددة.", 12, MUTED, false));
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
        // Choosing an adhan sound comes through here too, and a ringtone picker returns no data URI.
        if (requestCode == REQ_SOUND_FILE || requestCode == REQ_SYSTEM_SOUND) {
            try {
                if (resultCode != RESULT_OK || data == null) return;
                if (requestCode == REQ_SOUND_FILE) {
                    Uri uri = data.getData();
                    if (uri != null) {
                        try {
                            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        } catch (Throwable ignored) { }
                        saveSound(uri);
                    }
                } else {
                    Uri uri = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
                    saveSound(uri);
                }
            } catch (Throwable ignored) { }
            return;
        }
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
