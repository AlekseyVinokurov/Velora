package soundgram.music;

import android.content.Context;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import soundgram.music.wave.SeedSelector;
import soundgram.music.wave.WaveRecommendationMode;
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
        public WaveRecommendationMode recommendationMode = WaveRecommendationMode.MY_WAVE;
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
    private static Session pendingGenre;
    private static WaveQueueManager retiringPreparation;
    private static final java.util.Map<Integer, Long> preparationErrors = new java.util.HashMap<>();
    private static final ThreadPoolExecutor genreWorker = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread thread = new Thread(task, "wave-genre-preparation"); thread.setDaemon(true); return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    static { genreWorker.allowCoreThreadTimeOut(true); }

    private static final class Session {
        final long id = ++nextSessionId;
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final ExecutorService seeds = Executors.newSingleThreadExecutor(r -> new Thread(r, "wave-seeds-" + id));
        final WaveRecommendationMode recommendationMode = currentConfig.recommendationMode;
        final String mood = currentConfig.mood;
        final float moodProgress = currentConfig.moodProgress;
        final int account;
        final long userId;
        Future<?> preparation;
        WaveQueueManager manager;
        String genre;
        ArrayList<MessageObject> prepared;
        WaveCallback callback;
        Runnable ready;
        boolean startWhenReady;
        Runnable timeout;

        Session(int account) {
            this.account = account;
            userId = org.telegram.messenger.UserConfig.getInstance(account).getClientUserId();
        }
    }

    private static final String SETTINGS_OWNER = "wave_settings_owner_uid";
    private static int settingsAccount = -1;
    private static long settingsUserId;

    private static long settingsUser(int account) {
        return org.telegram.messenger.UserConfig.getInstance(account).getClientUserId();
    }

    private static String settingKey(String name, long userId) {
        return name + "_user_" + userId;
    }

    private static android.content.SharedPreferences settings(int account, long userId) {
        android.content.SharedPreferences prefs = MessagesController.getMainSettings(account);
        if (userId <= 0 || prefs.contains(settingKey("wave_genre", userId))) return prefs;
        long legacyOwner = prefs.getLong(SETTINGS_OWNER, 0);
        boolean adoptLegacy = legacyOwner == 0 || legacyOwner == userId;
        android.content.SharedPreferences.Editor editor = prefs.edit()
                .putString(settingKey("wave_genre", userId), adoptLegacy ? prefs.getString("wave_genre", "инди") : "инди")
                .putString(settingKey("wave_mood", userId), adoptLegacy ? prefs.getString("wave_mood", "Бодрое") : "Бодрое")
                .putFloat(settingKey("wave_mood_progress", userId), adoptLegacy ? prefs.getFloat("wave_mood_progress", .75f) : .75f);
        if (legacyOwner == 0) editor.putLong(SETTINGS_OWNER, userId);
        // Keep legacy keys intact. Only the first known owner may adopt their unscoped values.
        if (!editor.commit()) FileLog.e("Wave settings migration could not be persisted");
        return prefs;
    }

    private static WaveConfig readSettings(int account, long userId) {
        WaveConfig config = new WaveConfig();
        config.query = "инди";
        if (userId <= 0) return config;
        android.content.SharedPreferences prefs = settings(account, userId);
        String genre = prefs.getString(settingKey("wave_genre", userId), config.query);
        if (genre != null && !genre.trim().isEmpty()) config.query = genre.trim();
        config.recommendationMode = WaveRecommendationMode.parse(prefs.getString(settingKey("wave_recommendation_mode", userId), "MY_WAVE"));
        config.mood = prefs.getString(settingKey("wave_mood", userId), config.mood);
        float progress = prefs.getFloat(settingKey("wave_mood_progress", userId), config.moodProgress);
        config.moodProgress = Float.isNaN(progress) ? .75f : Math.max(0f, Math.min(1f, progress));
        return config;
    }

    public static synchronized void restoreSettings(int account) {
        if (currentSession != null && !sameUser(currentSession)) stopWaveSession();
        if (pendingGenre != null && (pendingGenre.account != account || !sameUser(pendingGenre))) cancelPendingGenre();
        settingsAccount = account;
        settingsUserId = settingsUser(account);
        currentConfig = readSettings(account, settingsUserId);
    }

    private static void ensureSettings(int account) {
        if (settingsAccount != account || settingsUserId != settingsUser(account)) restoreSettings(account);
    }

    /** Preferences belong to the account, never to the playing session or another open screen. */
    public static synchronized String confirmedGenre(int account) {
        return readSettings(account, settingsUser(account)).query;
    }

    public static synchronized WaveRecommendationMode confirmedMode(int account) {
        return readSettings(account, settingsUser(account)).recommendationMode;
    }

    public static synchronized boolean hasPreparationError(int account) {
        return settingsUser(account) > 0 && preparationErrors.getOrDefault(account, 0L) == settingsUser(account);
    }

    public static synchronized boolean isCurrentWaveSettings(int account) {
        return isCurrentSession(WaveQueueManager.MODE_GENRE, confirmedGenre(account), account)
                && currentSession.recommendationMode == confirmedMode(account);
    }

    /** Mood edits cannot confirm a draft genre or copy another account's global configuration. */
    public static synchronized boolean saveSettings(int account) {
        long userId = settingsUser(account);
        if (userId <= 0 || settingsAccount != account || settingsUserId != userId) return false;
        settings(account, userId).edit()
                .putString(settingKey("wave_mood", userId), currentConfig.mood)
                .putFloat(settingKey("wave_mood_progress", userId), currentConfig.moodProgress).apply();
        return true;
    }

    public static synchronized void setMood(int account, String mood, float progress) {
        ensureSettings(account);
        currentConfig.mood = mood;
        currentConfig.moodProgress = Float.isNaN(progress) ? .75f : Math.max(0f, Math.min(1f, progress));
    }

    private static boolean confirmWaveSettings(int account, String genre, WaveRecommendationMode mode) {
        ensureSettings(account);
        long userId = settingsUser(account);
        android.content.SharedPreferences prefs = settings(account, userId);
        String key = settingKey("wave_genre", userId);
        String previous = confirmedGenre(account);
        String modeKey = settingKey("wave_recommendation_mode", userId);
        WaveRecommendationMode previousMode = confirmedMode(account);
        // Apply is a low-frequency explicit action. Finish the durable write before scheduling providers.
        if (!prefs.edit().putString(key, genre).putString(modeKey, mode.name()).commit()) {
            // SharedPreferences changes memory even when commit fails. Restore the last confirmed value.
            if (!prefs.edit().putString(key, previous).putString(modeKey, previousMode.name()).commit()) FileLog.e("Wave settings rollback could not be persisted");
            FileLog.e("Wave preferences could not be persisted");
            return false;
        }
        currentConfig.query = genre;
        currentConfig.recommendationMode = mode;
        return true;
    }

    private static boolean isCurrent(Session session) {
        return currentSession == session && !session.cancelled.get() && isWaveActive && sameUser(session);
    }

    private static Session beginSession(int account, WaveCallback callback) {
        ensureSettings(account);
        stopWaveSession();
        preparationErrors.remove(account);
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
        if (!isWaveActive || currentSession == null || currentSession.account != account || !sameUser(currentSession)) return false;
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
        cancelPendingGenre();
        Session old = currentSession;
        currentSession = null;
        stopSession(old);
        sCurrentManager = null;
    }

    private static boolean sameUser(Session session) {
        return session.userId > 0 && session.userId == org.telegram.messenger.UserConfig.getInstance(session.account).getClientUserId();
    }

    private static void stopSession(Session session) {
        if (session == null) return;
        session.cancelled.set(true);
        AndroidUtilities.cancelRunOnUIThread(session.timeout);
        if (session.preparation != null) session.preparation.cancel(true);
        session.seeds.shutdownNow();
        if (session.manager != null) session.manager.stop();
    }

    public static synchronized void cancelPendingGenre() {
        Session old = pendingGenre;
        pendingGenre = null;
        if (old != null && old.manager != null) retiringPreparation = old.manager;
        stopSession(old);
        genreWorker.getQueue().clear();
    }

    public static synchronized boolean hasPendingGenre(int account) {
        return pendingGenre != null && pendingGenre.account == account && isPending(pendingGenre);
    }

    public static synchronized boolean isGenrePreparing(int account) {
        return hasPendingGenre(account) && pendingGenre.prepared == null;
    }

    /** Confirm settings immediately; prepare privately without mutating the active session or playback. */
    public static synchronized boolean prepareGenre(int account, String genre, WaveCallback callback, Runnable ready) {
        return prepareGenre(account, genre, callback, ready, false);
    }

    public static synchronized boolean prepareGenre(int account, String genre, WaveCallback callback, Runnable ready, boolean resetSession) {
        return prepareWave(account, genre, confirmedMode(account), callback, ready, resetSession);
    }

    public static synchronized boolean prepareWave(int account, String genre, WaveRecommendationMode mode,
            WaveCallback callback, Runnable ready, boolean resetSession) {
        if (genre == null || genre.trim().isEmpty() || settingsUser(account) <= 0) return false;
        genre = genre.trim();
        mode = WaveRecommendationMode.parse(mode == null ? null : mode.name());
        if (!confirmWaveSettings(account, genre, mode)) return false;
        preparationErrors.remove(account);
        if (resetSession) stopWaveSession();
        if (hasPendingGenre(account) && genre.equalsIgnoreCase(pendingGenre.genre) && pendingGenre.recommendationMode == mode) return true;
        cancelPendingGenre();
        if (isCurrentWaveSettings(account)) return true;
        Session session = new Session(account);
        session.genre = genre; session.callback = callback; session.ready = ready;
        pendingGenre = session;
        session.timeout = () -> failPreparation(session);
        AndroidUtilities.runOnUIThread(session.timeout, 60_000);
        WaveQueueManager retiring = retiringPreparation;
        try {
            session.preparation = genreWorker.submit(() -> prepareGenreSession(session, retiring));
        } catch (java.util.concurrent.RejectedExecutionException error) { failPreparation(session); }
        return true;
    }

    private static void prepareGenreSession(Session session, WaveQueueManager retiring) {
        try {
            // Do not multiply blocked provider workers during rapid repeated Apply actions.
            if (retiring != null && !retiring.awaitStopped(10, TimeUnit.SECONDS)) { failPreparation(session); return; }
            if (session.cancelled.get()) return;
            List<String> seeds = SeedSelector.selectSeedsByGenre(session.genre, session.mood, session.cancelled);
            synchronized (SmartRadioEngine.class) {
                if (!isPending(session)) return;
                session.manager = new WaveQueueManager(session.account, new PreparedGenreCallback(session), session.mood, session.moodProgress);
                session.manager.setRecommendationMode(session.recommendationMode);
                session.manager.prepareOnly();
                session.manager.startSession(seeds, WaveQueueManager.MODE_GENRE, session.genre);
            }
        } catch (Exception error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            failPreparation(session);
        }
    }

    private static boolean isPending(Session session) {
        if (pendingGenre == session && !sameUser(session)) cancelPendingGenre();
        return pendingGenre == session && !session.cancelled.get();
    }

    private static void failPreparation(Session session) {
        AndroidUtilities.runOnUIThread(() -> {
            synchronized (SmartRadioEngine.class) {
                if (!isPending(session)) return;
                preparationErrors.put(session.account, session.userId);
                cancelPendingGenre();
                if (session.callback != null) session.callback.onError();
            }
        });
    }

    /** The caller finishes old-track history before changing the session identity. Never called on readiness alone. */
    public static synchronized ArrayList<MessageObject> activatePreparedGenre(int account, Runnable finishCurrent) {
        if (!hasPendingGenre(account) || pendingGenre.prepared == null) return null;
        Session session = pendingGenre;
        finishCurrent.run();
        stopSession(currentSession);
        pendingGenre = null;
        currentSession = session;
        sCurrentManager = session.manager;
        sCurrentMode = WaveQueueManager.MODE_GENRE; sCurrentTarget = session.genre;
        isWaveActive = true; isLoading = false;
        session.manager.activatePrepared();
        return new ArrayList<>(session.prepared);
    }

    private static final class PreparedGenreCallback implements WaveCallback {
        private final Session session;
        PreparedGenreCallback(Session session) { this.session = session; }
        @Override public void onTracksFound(ArrayList<MessageObject> tracks) {
            AndroidUtilities.runOnUIThread(() -> {
                synchronized (SmartRadioEngine.class) {
                    if (!isPending(session) || session.prepared != null) return;
                    if (tracks == null || tracks.isEmpty()) { failPreparation(session); return; }
                    session.prepared = new ArrayList<>(tracks);
                    AndroidUtilities.cancelRunOnUIThread(session.timeout);
                    if (session.startWhenReady) {
                        ArrayList<MessageObject> prepared = activatePreparedGenre(session.account, () -> {});
                        if (session.callback != null) session.callback.onTracksFound(prepared);
                    } else if (session.ready != null) session.ready.run();
                }
            });
        }
        @Override public void onMoreTracksAdded(ArrayList<MessageObject> tracks) {
            new WaveCallbackWrapper(session, session.callback).onMoreTracksAdded(tracks);
        }
        @Override public void onError() { failPreparation(session); }
    }

    /**
     * Запуск новой сессии волны по выбранному жанру/настройкам (Режим «По жанру»).
     * Запускается МГНОВЕННО за счет встроенного каталога маяков-сидов.
     */
    public static synchronized void generateWaveFromSettings(int currentAccount, WaveCallback callback) {
        ensureSettings(currentAccount);
        if (hasPendingGenre(currentAccount) && pendingGenre.genre.equalsIgnoreCase(currentConfig.query) && pendingGenre.recommendationMode == currentConfig.recommendationMode) {
            Session prepared = pendingGenre;
            prepared.callback = callback;
            prepared.startWhenReady = true;
            if (prepared.prepared != null) {
                ArrayList<MessageObject> tracks = activatePreparedGenre(currentAccount, () -> {});
                if (callback != null) callback.onTracksFound(tracks);
            }
            return;
        }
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
                    session.manager = sCurrentManager = manager;
                    manager.setRecommendationMode(session.recommendationMode);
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
                    session.manager = sCurrentManager = manager;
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
                    session.manager = sCurrentManager = manager;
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
                    session.manager = sCurrentManager = manager;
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
        return currentSession != null && isWaveActive && currentSession.account == account && sameUser(currentSession)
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
