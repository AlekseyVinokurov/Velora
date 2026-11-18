package soundgram.music;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import soundgram.music.wave.*;
import org.telegram.messenger.MessageObject;

/** Actual WaveQueueManager filtering/pools/batching, with local provider/DAO doubles. */
public class WavePreferencesQueueTest {
    static int checks;
    static void check(boolean ok, String why) { checks++; if (!ok) throw new AssertionError(why); }
    static Field field(String name) throws Exception { Field f = WaveQueueManager.class.getDeclaredField(name); f.setAccessible(true); return f; }
    static Object call(WaveQueueManager m, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = WaveQueueManager.class.getDeclaredMethod(name, types); method.setAccessible(true); return method.invoke(m, args);
    }
    @SuppressWarnings("unchecked") static Deque<InnerTubeClient.RawTrack> pool(WaveQueueManager m, String name) throws Exception {
        return (Deque<InnerTubeClient.RawTrack>) field(name).get(m);
    }
    static InnerTubeClient.RawTrack song(String artist, String title) { return new InnerTubeClient.RawTrack(null, title, artist, 180); }
    static void add(WaveQueueManager m, String pool, InnerTubeClient.RawTrack... tracks) throws Exception {
        call(m, "addCandidatesFiltered", new Class<?>[]{Deque.class, List.class}, pool(m, pool), Arrays.asList(tracks));
    }
    static InnerTubeClient.RawTrack next(WaveQueueManager m) throws Exception {
        return (InnerTubeClient.RawTrack) call(m, "pollNextCandidate", new Class<?>[0]);
    }
    static WaveQueueManager manager(int account) throws Exception {
        WaveQueueManager m = new WaveQueueManager(account, null, "mood", .5f);
        call(m, "refreshPreferences", new Class<?>[0]); return m;
    }
    static WaveHistoryDao.HistoryEntry complete(String artist, String title) {
        WaveHistoryDao.HistoryEntry e = new WaveHistoryDao.HistoryEntry();
        e.attemptId = artist + title; e.artist = artist; e.title = title;
        e.hash = TrackSanitizer.generateHash(artist, title);e.startedAt = System.currentTimeMillis() - 10_000;
        e.completedAt = e.listenedAt = System.currentTimeMillis();return e;
    }
    public static void main(String[] args) throws Exception {
        WaveHistoryDao.histories.put(100L, Arrays.asList(complete("Preferred", "p0"), complete("Preferred", "p1"), complete("Preferred", "p2"),
                complete("Mozart", "Classical concerto"), complete("Mozart", "m1"), complete("Mozart", "m2")));
        WaveQueueManager personalized = manager(0), cold = manager(1), genre = manager(0), ratio = manager(0), unavailable = manager(0);
        try {
            add(personalized, "discoveryPool", song("Neutral", "n"), song("Preferred", "fresh"));
            add(cold, "discoveryPool", song("Neutral", "n"), song("Preferred", "fresh"));
            check(next(personalized).artist.equals("Preferred"), "history changes actual manager selection before resolution");
            check(next(cold).artist.equals("Neutral"), "different account with no history preserves legacy order");
            check(next(personalized).artist.equals("Neutral"), "artist diversity considers previous candidate");
            check(next(personalized) == null, "exhausted queue terminates");
            int reads = WaveHistoryDao.reads;
            call(personalized, "refreshPreferences", new Class<?>[0]);
            check(WaveHistoryDao.reads == reads, "bounded refresh avoids per-candidate SQLite reads");
            personalized.stop();
            call(personalized, "refreshPreferences", new Class<?>[0]);
            check(WaveHistoryDao.reads == reads, "cancelled manager cannot reload preferences");
            field("detectedCluster").set(genre, "рэп");
            add(genre, "discoveryPool", song("Mozart", "Classical concerto"), song("Preferred", "rap song"));
            check(pool(genre, "discoveryPool").size() == 1 && next(genre).artist.equals("Preferred"), "genre filter rejects highly preferred distant candidate before ranking");
            for (int i = 0; i < 9; i++) { add(ratio, "discoveryPool", song("Discovery", "d" + i));add(ratio, "anchorPool", song("Anchor", "a" + i)); }
            for (int i = 1; i <= 9; i++) check(next(ratio).artist.equals(i % 3 == 0 ? "Anchor" : "Discovery"), "existing discovery/anchor ratio preserved");

            field("isRunning").setBoolean(unavailable, true);
            SmartRadioEngine.isWaveActive = true;
            InnerTubeClient.RawTrack duplicate = song("Preferred", "unavailable");
            add(unavailable, "discoveryPool", duplicate, duplicate, song("Neutral", "fallback"));
            MusicSourceResolver.attempted.clear();
            Object result = call(unavailable, "resolveBatch", new Class<?>[]{int.class}, 1);
            check(((List<?>) result).isEmpty(), "preferred but unavailable track never becomes playable");
            check(!((AtomicBoolean) field("initialFired").get(unavailable)).get(), "no first-track callback without a usable stream");
            check(Collections.frequency(MusicSourceResolver.attempted, "Preferred/unavailable") == 1, "ranking does not amplify duplicate expensive searches in a batch");
            check(MusicSourceResolver.attempted.contains("Neutral/fallback"), "unavailable favorites do not block neutral fallback");
            InnerTubeClient.RawTrack alternative1 = song("Preferred", "variant"), alternative2 = song("Preferred", "variant");
            alternative1.videoId = "video1"; alternative2.videoId = "video2";
            add(unavailable, "discoveryPool", alternative1, alternative2);
            MusicSourceResolver.attempted.clear();
            call(unavailable, "resolveBatch", new Class<?>[]{int.class}, 1);
            check(Collections.frequency(MusicSourceResolver.attempted, "Preferred/variant") == 2,
                    "same composition with different source IDs retains both resolution alternatives");
        } finally {
            for (WaveQueueManager m : Arrays.asList(personalized, cold, genre, ratio, unavailable)) m.stop();
            SmartRadioEngine.isWaveActive = false;
        }
        System.out.println("Wave preference queue checks passed: " + checks);
    }
}
