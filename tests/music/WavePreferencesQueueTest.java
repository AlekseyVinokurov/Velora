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
    static void sessionDiscovery() throws Exception {
        WaveQueueManager first = manager(3), second = manager(3), other = manager(4);
        try {
            InnerTubeClient.RawTrack repeated = song("Artist", "first");
            repeated.downloadUrl = "https://fixture/first.mp3";
            field("isRunning").setBoolean(first, true);
            check(call(first, "resolveSingleCandidate", new Class<?>[]{InnerTubeClient.RawTrack.class}, repeated) != null,
                    "usable recommendation is prepared without adding a listening fact");
            add(second, "discoveryPool", song("Artist", "first"), song("Artist", "fresh"));
            check(next(second).title.equals("fresh"), "next session suppresses the previous session exposure");
            check(next(second).title.equals("first"), "limited pool eventually reuses the exposed track");
            add(other, "discoveryPool", song("Artist", "first"), song("Artist", "fresh"));
            check(next(other).title.equals("first"), "exposure memory is isolated by stable account ID");
            field("waveMode").setInt(second, WaveQueueManager.MODE_ARTIST);
            add(second, "anchorPool", repeated);
            check(next(second) == repeated, "explicit artist mode retains exposed tracks");
            field("detectedCluster").set(second, "рэп");
            add(second, "discoveryPool", song("Mozart", "Classical concerto"), song("Unknown", "rap song"));
            check(pool(second, "discoveryPool").size() == 1, "cold discovery cannot bypass genre isolation");
            first.stop();
            call(first, "rememberRecommendation", new Class<?>[]{InnerTubeClient.RawTrack.class}, song("Artist", "late"));
            add(other, "discoveryPool", song("Artist", "late"));
            check(next(other) != null, "cancelled session leaves other account usable");
            WaveQueueManager reopened = manager(3);
            try {
                add(reopened, "discoveryPool", song("Artist", "late"), song("Artist", "fresh"));
                check(next(reopened).title.equals("late"), "cancelled session cannot record late exposure");
            } finally { reopened.stop(); }
        } finally { first.stop(); second.stop(); other.stop(); }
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
            for (WaveRecommendationMode mode : Arrays.asList(WaveRecommendationMode.FAMILIAR, WaveRecommendationMode.DISCOVERY, WaveRecommendationMode.VARIETY)) {
                WaveQueueManager ranked = manager(0);
                try {
                    ranked.setRecommendationMode(mode);
                    add(ranked, "discoveryPool", song("Preferred", "fresh"), song("New", "fresh"));
                    check(next(ranked).artist.equals(mode == WaveRecommendationMode.DISCOVERY ? "New" : "Preferred"),
                            "actual queue applies ranking profile before stream resolution: " + mode);
                } finally { ranked.stop(); }
            }
            sessionDiscovery();
        } finally {
            for (WaveQueueManager m : Arrays.asList(personalized, cold, genre, ratio, unavailable)) m.stop();
            SmartRadioEngine.isWaveActive = false;
        }
        System.out.println("Wave preference queue checks passed: " + checks);
    }
}
