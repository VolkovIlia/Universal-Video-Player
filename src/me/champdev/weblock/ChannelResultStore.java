package me.champdev.weblock;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Temporary sessions share one cache DB. Ordinals and checkpoints commit with their portion. */
final class ChannelResultStore {
    private static ChannelResultStore instance;
    private final SQLiteDatabase db;

    static final class Session {
        final long id;
        int[] counts = new int[ChannelData.ItemType.values().length];
        long sequence;
        int checkpoint;
        String document;

        Session(long id) { this.id = id; }

        int count(ChannelData.ItemType type) { return counts[type.ordinal()]; }
        int size() { return counts[0] + counts[1] + counts[2]; }
    }

    static final class Position {
        final ChannelData.ItemType type;
        final int offset;

        Position(ChannelData.ItemType type, int offset) { this.type = type; this.offset = offset; }
    }

    static synchronized ChannelResultStore open(Context context) {
        if (instance == null) instance = new ChannelResultStore(new File(context.getCacheDir(), "channel-results-1.sqlite"));
        return instance;
    }

    private ChannelResultStore(File file) {
        db = SQLiteDatabase.openOrCreateDatabase(file, null);
        db.enableWriteAheadLogging();
        db.setForeignKeyConstraintsEnabled(true);
        db.execSQL("CREATE TABLE IF NOT EXISTS session(id INTEGER PRIMARY KEY, checkpoint INTEGER, document TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS card(s INTEGER NOT NULL REFERENCES session(id) ON DELETE CASCADE," +
            "key TEXT NOT NULL, seq INTEGER NOT NULL, kind INTEGER NOT NULL, data TEXT NOT NULL, referer TEXT NOT NULL," +
            "PRIMARY KEY(s,key), UNIQUE(s,seq))");
        db.execSQL("CREATE INDEX IF NOT EXISTS card_window ON card(s,kind,seq)");
        db.delete("session", null, null);
    }

    Session create() {
        return new Session(db.insertOrThrow("session", "checkpoint", new ContentValues()));
    }

    void drop(Session session) {
        if (session != null) db.delete("session", "id=?", new String[]{Long.toString(session.id)});
    }

    void append(Session session, ChannelData.Scan slice) {
        long sequence = session.sequence;
        int[] counts = session.counts.clone();
        String id = Long.toString(session.id);
        db.beginTransaction();
        try {
            for (ChannelData.Item item : slice.items) {
                ChannelData.Item existing = find(id, item.pageUrl);
                if (existing == null) {
                    insert(session, ++sequence, item);
                    counts[item.itemType.ordinal()]++;
                } else {
                    ChannelData.ItemType oldType = existing.itemType;
                    if (ChannelItems.merge(existing, item)) {
                        db.update("card", values(existing), "s=? AND key=?", new String[]{id, existing.pageUrl});
                        counts[oldType.ordinal()]--;
                        counts[existing.itemType.ordinal()]++;
                    }
                }
            }
            ContentValues progress = new ContentValues(2);
            progress.put("checkpoint", session.checkpoint + 1);
            progress.put("document", slice.documentUrl);
            db.update("session", progress, "id=?", new String[]{id});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        session.sequence = sequence;
        session.counts = counts;
        session.checkpoint++;
        session.document = slice.documentUrl;
    }

    private ChannelData.Item find(String session, String key) {
        try (Cursor cursor = db.rawQuery("SELECT data,referer FROM card WHERE s=? AND key=?", new String[]{session, key})) {
            return cursor.moveToNext() ? item(cursor) : null;
        }
    }

    private void insert(Session session, long sequence, ChannelData.Item item) {
        ContentValues row = values(item);
        row.put("s", session.id);
        row.put("seq", sequence);
        row.put("key", item.pageUrl);
        db.insertOrThrow("card", null, row);
    }

    private static ContentValues values(ChannelData.Item item) {
        try {
            ContentValues row = new ContentValues(6);
            row.put("kind", item.itemType.ordinal());
            row.put("data", ChannelItemJson.write(item).toString());
            row.put("referer", item.referer);
            return row;
        } catch (JSONException error) { throw new SQLiteException("Invalid channel card", error); }
    }

    private static ChannelData.Item item(Cursor cursor) {
        try { return ChannelItemJson.read(new JSONObject(cursor.getString(0)), cursor.getString(1)); }
        catch (JSONException error) { throw new SQLiteException("Invalid cached channel card", error); }
    }

    List<ChannelData.Item> window(Session session, ChannelData.ItemType type, int first, int limit) {
        String id = Long.toString(session.id), kind = Integer.toString(type.ordinal());
        String[] params = {id, kind, id, kind, Integer.toString(first), Integer.toString(limit)};
        List<ChannelData.Item> items = new ArrayList<>(limit);
        try (Cursor cursor = db.rawQuery("SELECT data,referer FROM card WHERE s=? AND kind=? AND seq >= " +
            "(SELECT seq FROM card WHERE s=? AND kind=? ORDER BY seq LIMIT 1 OFFSET ?) ORDER BY seq LIMIT ?", params)) {
            while (cursor.moveToNext()) items.add(item(cursor));
        }
        return items;
    }

    Position position(Session session, String key) {
        String id = Long.toString(session.id);
        try (Cursor cursor = db.rawQuery("SELECT kind,(SELECT count(*) FROM card b WHERE b.s=a.s AND " +
            "b.kind=a.kind AND b.seq<a.seq) FROM card a WHERE a.s=? AND a.key=?", new String[]{id, key})) {
            return cursor.moveToNext() ? new Position(ChannelData.ItemType.values()[cursor.getInt(0)], cursor.getInt(1)) : null;
        }
    }
}
