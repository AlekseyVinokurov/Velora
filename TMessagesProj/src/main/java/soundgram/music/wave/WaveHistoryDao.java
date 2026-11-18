package soundgram.music.wave;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.ArrayList;

public final class WaveHistoryDao extends SQLiteOpenHelper {
    private static final String TAG = "WaveHistoryDao";
    private static final String DB_NAME = "soundgram_wave_history.db";
    private static final int DB_VERSION = 2;
    private static final long EXPIRATION_WINDOW_MS = 2L * 60 * 60 * 1000;
    private static final String TABLE = "music_playback";

    // v1 described resolved candidates, without account identity. Preserve it verbatim,
    // but never migrate it into listening facts or infer an owner for those rows.
    private static final String CREATE_LEGACY = "CREATE TABLE IF NOT EXISTS wave_history ("
            + "track_hash TEXT PRIMARY KEY, played_at INTEGER NOT NULL)";
    private static final String CREATE_PLAYBACK = "CREATE TABLE IF NOT EXISTS music_playback ("
            + "attempt_id TEXT PRIMARY KEY, account_id INTEGER NOT NULL, track_key TEXT NOT NULL, "
            + "track_hash TEXT NOT NULL, artist TEXT, title TEXT, source TEXT NOT NULL, "
            + "wave_session_id INTEGER NOT NULL, started_at INTEGER NOT NULL, "
            + "listened_ms INTEGER NOT NULL, covered_ms INTEGER NOT NULL, duration_ms INTEGER NOT NULL, "
            + "listened_at INTEGER NOT NULL, completed_at INTEGER NOT NULL, skipped_at INTEGER NOT NULL, "
            + "ended_at INTEGER NOT NULL, end_reason TEXT NOT NULL, replay_of TEXT)";
    private static final String CREATE_RECENT_INDEX = "CREATE INDEX IF NOT EXISTS idx_music_recent "
            + "ON music_playback(account_id, track_hash, listened_at)";
    private static final String CREATE_HISTORY_INDEX = "CREATE INDEX IF NOT EXISTS idx_music_history "
            + "ON music_playback(account_id, started_at)";
    private static volatile WaveHistoryDao sInstance;

    public static WaveHistoryDao getInstance() {
        if (sInstance == null) {
            synchronized (WaveHistoryDao.class) {
                if (sInstance == null) sInstance = new WaveHistoryDao(ApplicationLoader.applicationContext);
            }
        }
        return sInstance;
    }

    private WaveHistoryDao(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(CREATE_LEGACY);
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wave_played_at ON wave_history(played_at)");
        createPlayback(db);
    }

    private static void createPlayback(SQLiteDatabase db) {
        db.execSQL(CREATE_PLAYBACK);
        db.execSQL(CREATE_RECENT_INDEX);
        db.execSQL(CREATE_HISTORY_INDEX);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createPlayback(db);
    }

    /** Two-hour soft repeat filter for the given Telegram user ID, based only on actual listening. */
    public boolean isRecentlyPlayed(long accountId, String hash) {
        if (accountId <= 0 || hash == null || hash.isEmpty()) return false;
        try (Cursor cursor = getReadableDatabase().query(TABLE, new String[]{"attempt_id"},
                "account_id = ? AND track_hash = ? AND listened_at > ?",
                new String[]{String.valueOf(accountId), hash,
                        String.valueOf(System.currentTimeMillis() - EXPIRATION_WINDOW_MS)},
                null, null, null, "1")) {
            return cursor.moveToFirst();
        } catch (Exception e) {
            FileLog.e(TAG + " isRecentlyPlayed error: " + e);
            return false;
        }
    }

    /** Called on globalQueue with immutable snapshots; no network or writes on the player thread. */
    public synchronized void recordPlayback(MusicPlaybackTracker.Snapshot s) {
        if (s.track.accountId <= 0 || s.startedAt <= 0) return;
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                ContentValues values = new ContentValues();
                values.put("attempt_id", s.attemptId);
                values.put("account_id", s.track.accountId);
                values.put("track_key", s.track.key);
                values.put("track_hash", s.track.hash);
                values.put("artist", s.track.artist);
                values.put("title", s.track.title);
                values.put("source", s.track.source);
                values.put("wave_session_id", s.track.waveSessionId);
                values.put("started_at", s.startedAt);
                values.put("listened_ms", s.listenedMs);
                values.put("covered_ms", s.coveredMs);
                values.put("duration_ms", s.durationMs);
                values.put("listened_at", s.listenedAt);
                values.put("completed_at", s.completedAt);
                values.put("skipped_at", s.skippedAt);
                values.put("ended_at", s.endedAt);
                values.put("end_reason", s.endReason);
                String[] identity = {s.attemptId, String.valueOf(s.track.accountId)};
                if (db.update(TABLE, values, "attempt_id = ? AND account_id = ?", identity) == 0) {
                    // A replay is another observed start, not pause/resume or a queued candidate.
                    try (Cursor previous = db.query(TABLE, new String[]{"attempt_id"},
                            "account_id = ? AND track_hash = ?",
                            new String[]{String.valueOf(s.track.accountId), s.track.hash},
                            null, null, "started_at DESC, rowid DESC", "1")) {
                        if (previous.moveToFirst()) values.put("replay_of", previous.getString(0));
                    }
                    db.insertOrThrow(TABLE, null, values);
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (Exception e) {
            FileLog.e(TAG + " recordPlayback error: " + e);
        }
    }

    public static final class HistoryEntry {
        public final String attemptId, hash, artist, title, source, endReason, replayOf;
        public final long startedAt, listenedMs, coveredMs, durationMs, listenedAt, completedAt, skippedAt, endedAt;

        private HistoryEntry(Cursor c) {
            attemptId = c.getString(0);
            hash = c.getString(1);
            artist = c.getString(2);
            title = c.getString(3);
            source = c.getString(4);
            endReason = c.getString(5);
            replayOf = c.getString(6);
            startedAt = c.getLong(7);
            listenedMs = c.getLong(8);
            coveredMs = c.getLong(9);
            durationMs = c.getLong(10);
            listenedAt = c.getLong(11);
            completedAt = c.getLong(12);
            skippedAt = c.getLong(13);
            endedAt = c.getLong(14);
        }
    }

    /** Local history for future consumers. Does not prune listening facts. */
    public ArrayList<HistoryEntry> readHistory(long accountId, int limit) {
        ArrayList<HistoryEntry> history = new ArrayList<>();
        if (accountId <= 0 || limit <= 0) return history;
        try (Cursor c = getReadableDatabase().query(TABLE,
                new String[]{"attempt_id", "track_hash", "artist", "title", "source", "end_reason", "replay_of",
                        "started_at", "listened_ms", "covered_ms", "duration_ms", "listened_at",
                        "completed_at", "skipped_at", "ended_at"},
                "account_id = ?", new String[]{String.valueOf(accountId)}, null, null,
                "started_at DESC, rowid DESC", String.valueOf(Math.min(limit, 1000)))) {
            while (c.moveToNext()) history.add(new HistoryEntry(c));
        } catch (Exception e) {
            FileLog.e(TAG + " readHistory error: " + e);
        }
        return history;
    }
}
