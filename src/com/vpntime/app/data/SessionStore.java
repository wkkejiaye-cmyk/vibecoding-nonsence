package com.vpntime.app.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.vpntime.app.util.Formats;

import java.util.ArrayList;
import java.util.List;

/** SQLite persistence. All public methods are synchronized on this instance. */
public final class SessionStore {

    private static final String DB_NAME = "vpn_time.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE = "sessions";

    private static volatile SessionStore instance;

    private final DbHelper helper;

    private SessionStore(Context context) {
        helper = new DbHelper(context.getApplicationContext());
        helper.setWriteAheadLoggingEnabled(true);
    }

    public static SessionStore get(Context context) {
        if (instance == null) {
            synchronized (SessionStore.class) {
                if (instance == null) {
                    instance = new SessionStore(context);
                }
            }
        }
        return instance;
    }

    public synchronized Session getOpen() {
        SQLiteDatabase db = helper.getReadableDatabase();
        return queryOpen(db);
    }

    public synchronized long startAuto(long now) {
        SQLiteDatabase db = helper.getWritableDatabase();
        Session open = queryOpen(db);
        if (open != null) return open.id;
        ContentValues v = new ContentValues();
        v.put("start_ms", now);
        v.putNull("end_ms");
        v.put("source", "auto");
        v.put("note", "");
        v.put("last_seen_ms", now);
        return db.insertOrThrow(TABLE, null, v);
    }

    public synchronized void touchOpen(long id, long now) {
        ContentValues v = new ContentValues();
        v.put("last_seen_ms", now);
        helper.getWritableDatabase().update(TABLE, v, "id=? AND end_ms IS NULL", new String[]{String.valueOf(id)});
    }

    /** Closes the open session. Very short glitches (<1.5s) are discarded. */
    public synchronized long closeOpen(long endMs) {
        SQLiteDatabase db = helper.getWritableDatabase();
        Session open = queryOpen(db);
        if (open == null) return 0;
        long end = Math.max(open.startMs, endMs);
        if (end - open.startMs < 1500L) {
            db.delete(TABLE, "id=?", new String[]{String.valueOf(open.id)});
            return 0;
        }
        ContentValues v = new ContentValues();
        v.put("end_ms", end);
        v.put("last_seen_ms", end);
        db.update(TABLE, v, "id=?", new String[]{String.valueOf(open.id)});
        return open.id;
    }

    /** Used after a process restart when the exact stop time is unknown. */
    public synchronized long closeOpenAtLastSeen(long now) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Session open = queryOpen(db);
        if (open == null) return 0;
        long end = open.lastSeenMs > 0 ? Math.min(now, open.lastSeenMs + 10_000L) : now;
        return closeOpen(end);
    }

    public synchronized long addManual(long startMs, long endMs, String note) {
        validate(startMs, endMs);
        ContentValues v = new ContentValues();
        v.put("start_ms", startMs);
        v.put("end_ms", endMs);
        v.put("source", "manual");
        v.put("note", note == null ? "" : note.trim());
        v.put("last_seen_ms", endMs);
        return helper.getWritableDatabase().insertOrThrow(TABLE, null, v);
    }

    public synchronized boolean updateManual(long id, long startMs, long endMs, String note) {
        validate(startMs, endMs);
        ContentValues v = new ContentValues();
        v.put("start_ms", startMs);
        v.put("end_ms", endMs);
        v.put("note", note == null ? "" : note.trim());
        v.put("last_seen_ms", endMs);
        int rows = helper.getWritableDatabase().update(TABLE, v, "id=? AND source='manual'",
                new String[]{String.valueOf(id)});
        return rows > 0;
    }

    public synchronized void delete(long id) {
        helper.getWritableDatabase().delete(TABLE, "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized void deleteAll() {
        helper.getWritableDatabase().delete(TABLE, null, null);
    }

    public synchronized List<Session> getRecent(int limit) {
        ArrayList<Session> out = new ArrayList<>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query(TABLE, null, null, null, null, null, "start_ms DESC", String.valueOf(limit));
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public synchronized List<Session> getAll() {
        ArrayList<Session> out = new ArrayList<>();
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query(TABLE, null, null, null, null, null, "start_ms ASC");
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public synchronized String exportCsv() {
        List<Session> all = getAll();
        if (all.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("\uFEFF开始时间,结束时间,时长(分钟),来源,备注\n");
        for (Session s : all) {
            long end = s.isOpen() ? System.currentTimeMillis() : s.endMs;
            String when = s.isOpen() ? "（进行中）" : Formats.iso(s.endMs);
            long minutes = Math.max(0, end - s.startMs) / 60_000L;
            sb.append(Formats.csvEscape(Formats.iso(s.startMs))).append(',')
                    .append(Formats.csvEscape(when)).append(',')
                    .append(minutes).append(',')
                    .append(s.isManual() ? "手动" : "自动").append(',')
                    .append(Formats.csvEscape(s.note)).append('\n');
        }
        return sb.toString();
    }

    private static void validate(long startMs, long endMs) {
        if (endMs <= startMs) {
            throw new IllegalArgumentException("结束时间必须晚于开始时间");
        }
        if (endMs - startMs > 7L * 24 * 60 * 60 * 1000) {
            throw new IllegalArgumentException("单条记录不能超过 7 天");
        }
    }

    private static Session queryOpen(SQLiteDatabase db) {
        Cursor c = db.query(TABLE, null, "end_ms IS NULL", null, null, null, "start_ms DESC", "1");
        try {
            if (c.moveToFirst()) return read(c);
        } finally {
            c.close();
        }
        return null;
    }

    private static Session read(Cursor c) {
        return new Session(
                c.getLong(c.getColumnIndexOrThrow("id")),
                c.getLong(c.getColumnIndexOrThrow("start_ms")),
                c.getLong(c.getColumnIndexOrThrow("end_ms")),
                c.getString(c.getColumnIndexOrThrow("source")),
                c.getString(c.getColumnIndexOrThrow("note")),
                c.getLong(c.getColumnIndexOrThrow("last_seen_ms")));
    }

    private static final class DbHelper extends SQLiteOpenHelper {
        DbHelper(Context context) {
            super(context, DB_NAME, null, DB_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE " + TABLE + " ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "start_ms INTEGER NOT NULL,"
                    + "end_ms INTEGER,"
                    + "source TEXT NOT NULL DEFAULT 'auto',"
                    + "note TEXT,"
                    + "last_seen_ms INTEGER)");
            db.execSQL("CREATE INDEX idx_sessions_start ON " + TABLE + "(start_ms)");
            db.execSQL("CREATE INDEX idx_sessions_end ON " + TABLE + "(end_ms)");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            // Version 1: no migrations yet.
        }
    }
}
