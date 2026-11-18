package soundgram.music;

import android.content.Context;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import soundgram.music.wave.SeedSelector;
import soundgram.music.wave.WaveQueueManager;

/**
 * SmartRadioEngine — координатор движка «Моя Волна».
 * Делегирует всю логику SeedSelector (выбор 2–3 сидов)
 * и WaveQueueManager (параллельные запросы InnerTube, Round-Robin интерливинг,
 * локальная SQLite дедупликация, префетч 3+ треков и мгновенный старт).
 */
public final class SmartRadioEngine {

    private static final String TAG = "SmartRadioEngine";

    public interface WaveCallback {
        void onTracksFound(ArrayList<MessageObject> tracks);
        void onMoreTracksAdded(ArrayList<MessageObject> tracks);
        void onError();
    }

    public static class WaveConfig {
        public String query = "Любой жанр";
        public String mood = "Бодрое";
        public float moodProgress = 0.75f;
    }

    public static WaveConfig currentConfig = new WaveConfig();
    public static volatile boolean isWaveActive = false;
    public static volatile boolean isLoading = false;
    public static volatile int sCurrentMode = -1;
    public static volatile String sCurrentTarget = "";

    private static volatile WaveQueueManager sCurrentManager = null;
    private static long nextSessionId;
    private static Session currentSession;

    private static final class Session {
        final long id = ++nextSessionId;
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final ExecutorService seeds = Executors.newSingleThreadExecutor(r -> new Thread(r, "wave-seeds-" + id));
        final String mood = currentConfig.mood;
        final float moodProgress = currentConfig.moodProgress;
        final int account;
        Runnable timeout;

        Session(int account) { this.account = account; }
    }

    public static synchronized void restoreSettings(int account) {
        android.content.SharedPreferences prefs = MessagesController.getMainSettings(account);
        WaveConfig config = new WaveConfig();
        config.query = prefs.getString("wave_genre", "инди");
        config.mood = prefs.getString("wave_mood", config.mood);
        float progress = prefs.getFloat("wave_mood_progress", config.moodProgress);
        config.moodProgress = Float.isNaN(progress) ? 0.75f : Math.max(0f, Math.min(1f, progress));
        currentConfig = config;
    }

    public static synchronized void saveSettings(int account) {
        MessagesController.getMainSettings(account).edit()
                .putString("wave_genre", currentConfig.query)
                .putString("wave_mood", currentConfig.mood)
                .putFloat("wave_mood_progress", currentConfig.moodProgress).apply();
    }

    private static boolean isCurrent(Session session) {
        return currentSession == session && !session.cancelled.get() && isWaveActive;
    }

    private static Session beginSession(int account, WaveCallback callback) {
        stopWaveSession();
        Session session = new Session(account);
        currentSession = session;
        isWaveActive = true;
        isLoading = true;
        session.timeout = () -> new WaveCallbackWrapper(session, callback).onError();
        AndroidUtilities.runOnUIThread(session.timeout, 60_000);
        return session;
    }

    private SmartRadioEngine() {}

    /**
     * Проверка совпадения запущенной сессии с запрошенными параметрами.
     */
    public static synchronized boolean isCurrentSession(int mode, String target, int account) {
        if (!isWaveActive || currentSession == null || currentSession.account != account) return false;
        if (sCurrentMode != mode) return false;
        if (target == null) return sCurrentTarget == null;
        return target.trim().equalsIgnoreCase(sCurrentTarget != null ? sCurrentTarget.trim() : "");
    }

    /**
     * Остановка текущей сессии волны.
     */
    public static synchronized void stopWaveSession() {
        isWaveActive = false;
        isLoading = false;
        sCurrentMode = -1;
        sCurrentTarget = "";
        Session old = currentSession;
        currentSession = null;
        if (old != null) {
            old.cancelled.set(true);
            AndroidUtilities.cancelRunOnUIThread(old.timeout);
            old.seeds.shutdownNow();
        }
        if (sCurrentManager != null) {
            sCurrentManager.stop();
            sCurrentManager = null;
        }
    }

    /**
     * Запуск новой сессии волны по выбранному жанру/настройкам (Режим «По жанру»).
     * Запускается МГНОВЕННО за счет встроенного каталога маяков-сидов.
     */
    public static synchronized void generateWaveFromSettings(int currentAccount, WaveCallback callback) {
        Session session = beginSession(currentAccount, callback);

        String genre = currentConfig.query != null ? currentConfig.query : "default";
        String mood = currentConfig.mood != null ? currentConfig.mood : "Бодрое";
        sCurrentMode = WaveQueueManager.MODE_GENRE;
        sCurrentTarget = genre;

        session.seeds.execute(() -> {
            try {
                List<String> seeds = SeedSelector.selectSeedsByGenre(genre, mood, session.cancelled);
                if (session.cancelled.get()) return;

                synchronized (SmartRadioEngine.class) {
                    if (!isCurrent(session)) return;
                    WaveQueueManager manager = new WaveQueueManager(currentAccount, new WaveCallbackWrapper(session, callback), session.mood, session.moodProgress);
                    sCurrentManager = manager;
                    manager.startSession(seeds, WaveQueueManager.MODE_GENRE, genre);
                }
            } catch (Exception e) {
                FileLog.e(TAG + " generateWaveFromSettings error", e);
                new WaveCallbackWrapper(session, callback).onError();
            }
        });
    }

    /**
     * Запуск волны по исполнителю (Режим «По артисту»).
     */
    public static synchronized void generateWaveByArtist(String artistName, int currentAccount, WaveCallback callback) {
        Session session = beginSession(currentAccount, callback);

        sCurrentMode = WaveQueueManager.MODE_ARTIST;
        sCurrentTarget = artistName != null ? artistName.trim() : "";

        session.seeds.execute(() -> {
            try {
                List<String> seeds = SeedSelector.selectSeedsByArtist(artistName, session.cancelled);
                if (session.cancelled.get()) return;

                synchronized (SmartRadioEngine.class) {
                    if (!isCurrent(session)) return;
                    WaveQueueManager manager = new WaveQueueManager(currentAccount, new WaveCallbackWrapper(session, callback), session.mood, session.moodProgress);
                    sCurrentManager = manager;
                    manager.startSession(seeds, WaveQueueManager.MODE_ARTIST, artistName);
                }
            } catch (Exception e) {
                FileLog.e(TAG + " generateWaveByArtist error", e);
                new WaveCallbackWrapper(session, callback).onError();
            }
        });
    }

    /**
     * Запуск волны по альбому (Режим «По альбому»).
     */
    public static synchronized void generateWaveByAlbum(String artistName, String albumName, int currentAccount, WaveCallback callback) {
        generateWaveByAlbum(artistName, albumName, null, currentAccount, callback);
    }

    public static synchronized void generateWaveByAlbum(String artistName, String albumName, ArrayList<MessageObject> albumTracks, int currentAccount, WaveCallback callback) {
        Session session = beginSession(currentAccount, callback);

        sCurrentMode = WaveQueueManager.MODE_ALBUM;
        sCurrentTarget = (artistName != null && !artistName.trim().isEmpty() ? artistName.trim() + " - " : "") + (albumName != null ? albumName.trim() : "");

        session.seeds.execute(() -> {
            try {
                List<String> seeds = SeedSelector.selectSeedsByAlbum(artistName, albumName, albumTracks, session.cancelled);
                if (session.cancelled.get()) return;

                synchronized (SmartRadioEngine.class) {
                    if (!isCurrent(session)) return;
                    WaveQueueManager manager = new WaveQueueManager(currentAccount, new WaveCallbackWrapper(session, callback), session.mood, session.moodProgress);
                    sCurrentManager = manager;
                    manager.startSession(seeds, WaveQueueManager.MODE_ALBUM, artistName, albumName, albumTracks);
                }
            } catch (Exception e) {
                FileLog.e(TAG + " generateWaveByAlbum error", e);
                new WaveCallbackWrapper(session, callback).onError();
            }
        });
    }

    /**
     * Запуск волны по локальному плейлисту (Режим «По плейлисту»).
     */
    public static synchronized void generateWaveByPlaylist(ArrayList<MessageObject> originalPlaylist, int currentAccount, WaveCallback callback) {
        Session session = beginSession(currentAccount, callback);

        sCurrentMode = WaveQueueManager.MODE_PLAYLIST;
        sCurrentTarget = "playlist";

        session.seeds.execute(() -> {
            try {
                List<String> seeds = SeedSelector.selectSeedsByPlaylist(originalPlaylist, session.cancelled);
                if (session.cancelled.get()) return;

                synchronized (SmartRadioEngine.class) {
                    if (!isCurrent(session)) return;
                    WaveQueueManager manager = new WaveQueueManager(currentAccount, new WaveCallbackWrapper(session, callback), session.mood, session.moodProgress);
                    sCurrentManager = manager;
                    manager.startSession(seeds, WaveQueueManager.MODE_PLAYLIST, originalPlaylist);
                }
            } catch (Exception e) {
                FileLog.e(TAG + " generateWaveByPlaylist error", e);
                new WaveCallbackWrapper(session, callback).onError();
            }
        });
    }

    /** Capture at playback selection; never attach old-track feedback to a new wave. */
    public static synchronized long getSessionId(int account) {
        return currentSession != null && isWaveActive && currentSession.account == account
                ? currentSession.id : 0;
    }

    public static synchronized void reportSkip(MessageObject track, long playedMs, long sessionId) {
        if (track == null || sessionId == 0 || getSessionId(track.currentAccount) != sessionId) return;
        if (sCurrentManager != null) {
            sCurrentManager.reportSkip(track.getMusicAuthor(), track.getMusicTitle(), playedMs);
        }
    }

    /** Called once for a verified completion, not when preparing or starting a candidate. */
    public static synchronized void reportTrackPlayed(MessageObject track, long sessionId) {
        if (track == null || sessionId == 0 || getSessionId(track.currentAccount) != sessionId) return;
        if (sCurrentManager != null) sCurrentManager.reportTrackPlayed(track);
    }

    /**
     * Добавление трека в библиотеку пользователя.
     */
    public static void reportLibraryAdd(String artist, String title) {
        // Boost artist/track in current session if needed
    }

    /**
     * Проверка и обновление сидов (no-op для совместимости со старыми вызовами).
     */
    public static void checkAndUpdateWaveSeeds(Context context) {
        // Seeds are dynamically selected or fetched via InnerTube
    }

    // Dispatch and the delegate's queue mutation share the session lock. Check on the
    // UI thread as well: cancellation can happen after the worker posts its result.
    private static class WaveCallbackWrapper implements WaveCallback {
        private final Session session;
        private final WaveCallback delegate;

        WaveCallbackWrapper(Session session, WaveCallback delegate) {
            this.session = session;
            this.delegate = delegate;
        }

        @Override
        public void onTracksFound(ArrayList<MessageObject> tracks) {
            AndroidUtilities.runOnUIThread(() -> {
                synchronized (SmartRadioEngine.class) {
                    if (!isCurrent(session) || !isLoading) return;
                    if (tracks == null || tracks.isEmpty()) {
                        onError();
                        return;
                    }
                    isLoading = false;
                    AndroidUtilities.cancelRunOnUIThread(session.timeout);
                    if (delegate != null) delegate.onTracksFound(tracks);
                }
            });
        }

        @Override
        public void onMoreTracksAdded(ArrayList<MessageObject> tracks) {
            AndroidUtilities.runOnUIThread(() -> {
                synchronized (SmartRadioEngine.class) {
                    if (!isCurrent(session) || isLoading) return;
                    if (delegate != null) delegate.onMoreTracksAdded(tracks);
                }
            });
        }

        @Override
        public void onError() {
            AndroidUtilities.runOnUIThread(() -> {
                synchronized (SmartRadioEngine.class) {
                    if (!isCurrent(session) || !isLoading) return;
                    stopWaveSession();
                    if (delegate != null) delegate.onError();
                }
            });
        }
    }
}
