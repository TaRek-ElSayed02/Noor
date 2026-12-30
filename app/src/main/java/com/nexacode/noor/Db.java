package com.nexacode.noor;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Local SQLite: worship logs + points ledger with anti-duplicate constraints. */
public class Db extends SQLiteOpenHelper {
    public Db(Context ctx) { super(ctx, "noor.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE logs(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, type TEXT NOT NULL, subtype TEXT NOT NULL, count INTEGER NOT NULL DEFAULT 0, ts INTEGER NOT NULL, UNIQUE(date,type,subtype))");
        db.execSQL("CREATE TABLE points_tx(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, activity TEXT NOT NULL, points INTEGER NOT NULL, ref TEXT NOT NULL DEFAULT '', ts INTEGER NOT NULL, UNIQUE(date,activity,ref))");
        db.execSQL("CREATE TABLE achievements(key TEXT PRIMARY KEY, unlocked_at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE bookmarks(surah INTEGER NOT NULL, ayah INTEGER NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY(surah,ayah))");
        db.execSQL("CREATE TABLE favorites(category TEXT NOT NULL, item TEXT NOT NULL, PRIMARY KEY(category,item))");
        db.execSQL("CREATE TABLE custom_nawafil(name TEXT PRIMARY KEY)");
        db.execSQL("CREATE INDEX idx_logs_date ON logs(date)");
        db.execSQL("CREATE INDEX idx_points_date ON points_tx(date)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {}

    public static String today() { return dayKey(Calendar.getInstance()); }
    public static String dayKey(Calendar c) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime());
    }
    public static String dayKeyOffset(int offset) {
        Calendar c = Calendar.getInstance(); c.add(Calendar.DAY_OF_MONTH, offset);
        return dayKey(c);
    }

    // ---- logs ----
    public void setLog(String date, String type, String subtype, int count) {
        ContentValues v = new ContentValues();
        v.put("date", date); v.put("type", type); v.put("subtype", subtype);
        v.put("count", count); v.put("ts", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("logs", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }
    public void deleteLog(String date, String type, String subtype) {
        getWritableDatabase().delete("logs", "date=? AND type=? AND subtype=?", new String[]{date, type, subtype});
    }
    public int getLog(String date, String type, String subtype) {
        Cursor c = getReadableDatabase().query("logs", new String[]{"count"},
                "date=? AND type=? AND subtype=?", new String[]{date, type, subtype}, null, null, null);
        int r = c.moveToFirst() ? c.getInt(0) : 0;
        c.close(); return r;
    }
    public long getLogTs(String date, String type, String subtype) {
        Cursor c = getReadableDatabase().query("logs", new String[]{"ts"},
                "date=? AND type=? AND subtype=?", new String[]{date, type, subtype}, null, null, null);
        long r = c.moveToFirst() ? c.getLong(0) : 0;
        c.close(); return r;
    }
    public int sumLogs(String date, String type) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COALESCE(SUM(count),0) FROM logs WHERE date=? AND type=?",
                new String[]{date, type});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }
    public int countLogs(String date, String type) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM logs WHERE date=? AND type=? AND count>0",
                new String[]{date, type});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }

    // ---- points ledger ----
    /** Awards once per (date, activity, ref). Returns true if newly awarded. */
    public boolean award(String date, String activity, String ref, int points) {
        ContentValues v = new ContentValues();
        v.put("date", date); v.put("activity", activity); v.put("ref", ref);
        v.put("points", points); v.put("ts", System.currentTimeMillis());
        long id = getWritableDatabase().insertWithOnConflict("points_tx", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        return id != -1;
    }
    /** Sets (replaces) points for an activity, e.g. nafl rakahs changing. */
    public void setPoints(String date, String activity, String ref, int points) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("points_tx", "date=? AND activity=? AND ref=?", new String[]{date, activity, ref});
        if (points != 0) award(date, activity, ref, points);
    }
    public void revoke(String date, String activity, String ref) {
        getWritableDatabase().delete("points_tx", "date=? AND activity=? AND ref=?", new String[]{date, activity, ref});
    }
    public int pointsOn(String date) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COALESCE(SUM(points),0) FROM points_tx WHERE date=?", new String[]{date});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }
    public int pointsBetween(String from, String to) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COALESCE(SUM(points),0) FROM points_tx WHERE date>=? AND date<=?", new String[]{from, to});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }
    public int totalPoints() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COALESCE(SUM(points),0) FROM points_tx", null);
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }
    /** How many log rows of a type landed between two day keys (inclusive). */
    public int countLogsBetween(String type, String from, String to) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM logs WHERE type=? AND date>=? AND date<=?", new String[]{type, from, to});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }

    /** The sum of the counts of a type between two day keys (inclusive). */
    public int sumLogsBetween(String type, String from, String to) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(count),0) FROM logs WHERE type=? AND date>=? AND date<=?", new String[]{type, from, to});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }

    /** Points earned today for one activity, from the same points_tx ledger. */
    public int pointsOnActivity(String date, String activity) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(points),0) FROM points_tx WHERE date=? AND activity=?",
                new String[]{date, activity});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }

    /** All points ever earned for one activity, from the same points_tx ledger. */
    public int totalPointsActivity(String activity) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(points),0) FROM points_tx WHERE activity=?",
                new String[]{activity});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }

    public int totalLogCount(String type) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COALESCE(SUM(count),0) FROM logs WHERE type=?", new String[]{type});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }
    public int daysWithPrayers(int minPrayers) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM (SELECT date FROM logs WHERE type='prayer' AND count>0 GROUP BY date HAVING COUNT(*)>=?)",
                new String[]{String.valueOf(minPrayers)});
        int r = c.moveToFirst() ? c.getInt(0) : 0; c.close(); return r;
    }

    // ---- achievements ----
    public boolean unlock(String key) {
        ContentValues v = new ContentValues();
        v.put("key", key); v.put("unlocked_at", System.currentTimeMillis());
        return getWritableDatabase().insertWithOnConflict("achievements", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }
    public long achievementTs(String key) {
        Cursor c = getReadableDatabase().query("achievements", new String[]{"unlocked_at"}, "key=?", new String[]{key}, null, null, null);
        long r = c.moveToFirst() ? c.getLong(0) : 0; c.close(); return r;
    }
    public String lastAchievement() {
        Cursor c = getReadableDatabase().query("achievements", new String[]{"key"}, null, null, null, null, "unlocked_at DESC", "1");
        String r = c.moveToFirst() ? c.getString(0) : null; c.close(); return r;
    }

    // ---- bookmarks / favorites / custom nawafil ----
    public boolean toggleBookmark(int surah, int ayah) {
        if (isBookmarked(surah, ayah)) {
            getWritableDatabase().delete("bookmarks", "surah=? AND ayah=?", new String[]{""+surah, ""+ayah});
            return false;
        }
        ContentValues v = new ContentValues();
        v.put("surah", surah); v.put("ayah", ayah); v.put("ts", System.currentTimeMillis());
        getWritableDatabase().insert("bookmarks", null, v);
        return true;
    }
    public boolean isBookmarked(int surah, int ayah) {
        Cursor c = getReadableDatabase().query("bookmarks", new String[]{"surah"}, "surah=? AND ayah=?",
                new String[]{""+surah, ""+ayah}, null, null, null);
        boolean r = c.moveToFirst(); c.close(); return r;
    }
    public List<int[]> bookmarks() {
        List<int[]> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("bookmarks", new String[]{"surah","ayah"}, null, null, null, null, "ts DESC");
        while (c.moveToNext()) out.add(new int[]{c.getInt(0), c.getInt(1)});
        c.close(); return out;
    }
    public List<String> customNawafil() {
        List<String> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("custom_nawafil", new String[]{"name"}, null, null, null, null, null);
        while (c.moveToNext()) out.add(c.getString(0));
        c.close(); return out;
    }
    public void addCustomNafl(String name) {
        ContentValues v = new ContentValues(); v.put("name", name);
        getWritableDatabase().insertWithOnConflict("custom_nawafil", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }
    public boolean toggleFavorite(String category, String item) {
        Cursor c = getReadableDatabase().query("favorites", new String[]{"item"},
                "category=? AND item=?", new String[]{category, item}, null, null, null);
        boolean exists = c.moveToFirst(); c.close();
        if (exists) {
            getWritableDatabase().delete("favorites", "category=? AND item=?", new String[]{category, item});
            return false;
        }
        ContentValues v = new ContentValues();
        v.put("category", category); v.put("item", item);
        getWritableDatabase().insert("favorites", null, v);
        return true;
    }
    public boolean isFavorite(String category, String item) {
        Cursor c = getReadableDatabase().query("favorites", new String[]{"item"},
                "category=? AND item=?", new String[]{category, item}, null, null, null);
        boolean r = c.moveToFirst(); c.close(); return r;
    }
    public List<String> favorites(String category) {
        List<String> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("favorites", new String[]{"item"},
                "category=?", new String[]{category}, null, null, null);
        while (c.moveToNext()) out.add(c.getString(0));
        c.close(); return out;
    }
    public void wipeAll() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("logs", null, null); db.delete("points_tx", null, null);
        db.delete("achievements", null, null); db.delete("bookmarks", null, null);
        db.delete("favorites", null, null); db.delete("custom_nawafil", null, null);
    }
}
