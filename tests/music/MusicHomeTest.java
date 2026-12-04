package soundgram.music;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import soundgram.music.wave.*;

/** Real home queries and SQLite listening facts, with controlled catalog responses. */
public final class MusicHomeTest {
    private static int checks;
    static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    static void fact(long user, String artist, String title, boolean listened) {
        MusicPlaybackTracker tracker = new MusicPlaybackTracker();
        long now = System.currentTimeMillis();
        tracker.select(new MusicPlaybackTracker.Track(0, user, title,
                TrackSanitizer.generateHash(artist, title), artist, title, "web", 0),
                WaveHistoryDao.getInstance()::recordPlayback, now - 40000);
        for (long p = 0; p <= (listened ? 35000 : 1000); p += 1000) {
            tracker.sample(p, 180000, p + 1000, now - 40000 + p, true, 1);
        }
        tracker.finish("stopped", now);
    }
    public static void main(String[] args) throws Exception {
        File storage = new File(args[0]);
        File playlists = new File(storage, "playlists");
        playlists.mkdirs();
        MusicHomeRepository own = new MusicHomeRepository(101, storage, playlists);
        MusicHomeRepository other = new MusicHomeRepository(202, storage, playlists);
        AtomicBoolean cancelled = new AtomicBoolean();
        try {
            check(own.load(MusicHomeRepository.Section.RECENT, cancelled).isEmpty(), "empty history");
            check(own.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).isEmpty(), "no invented recommendations");
            check(InnerTubeClient.calls == 0, "no network radio without listening signals");
            fact(101, "Fav", "one", true);
            fact(101, "Fav", "two", true);
            fact(101, "Fav", "three", true);
            fact(101, "Fav", "one", true);
            fact(202, "Private", "other", true);
            List<MusicHomeRepository.Item> recent = own.load(MusicHomeRepository.Section.RECENT, cancelled);
            check(recent.size() == 3, "recent deduplication");
            check(recent.stream().allMatch(t -> t.artist.equals("Fav")), "account isolation");
            check(other.load(MusicHomeRepository.Section.RECENT, cancelled).get(0).artist.equals("Private"), "other account");
            check(own.load(MusicHomeRepository.Section.ARTISTS, cancelled).size() == 1, "unique artists");
            check(recent.get(0).duration == 180, "recorded duration preserved");
            InnerTubeClient.search = List.of(new InnerTubeClient.RawTrack("seed", "one", "Fav", 180),
                    new InnerTubeClient.RawTrack("seed2", "two", "Fav", 180),
                    new InnerTubeClient.RawTrack("seed3", "three", "Fav", 180));
            InnerTubeClient.radio = List.of(new InnerTubeClient.RawTrack("a", "discovery", "Other", 180),
                    new InnerTubeClient.RawTrack("b", "new", "Fav", 180),
                    new InnerTubeClient.RawTrack("b2", "new", "Fav", 180));
            List<MusicHomeRepository.Item> picks = own.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled);
            check(picks.size() == 2, "radio results deduplicated");
            check(picks.get(0).artist.equals("Fav"), "existing preferences order real candidates");
            check(picks.get(0).videoId.equals("b"), "provider identity preserved");
            InnerTubeClient.search = List.of(new InnerTubeClient.RawTrack("wrong", "unrelated", "Fav", 180));
            check(own.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).isEmpty(), "unrelated search hit cannot seed picks");
            cancelled.set(true);
            int calls = InnerTubeClient.calls;
            check(own.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).isEmpty(), "cancelled request");
            check(InnerTubeClient.calls == calls, "cancelled request avoids network");
            cancelled.set(false);
            List<InnerTubeClient.RawTrack> many = new ArrayList<>();
            for (int i = 0; i < 40; i++) many.add(new InnerTubeClient.RawTrack("id" + i, "title" + i, "Other", 180));
            WavePreferences prefs = WavePreferences.fromHistory(WaveHistoryDao.getInstance().readHistory(101, 500), System.currentTimeMillis());
            check(MusicHomeRepository.rankRecommendations(many, prefs, "seed").size() == 12, "bounded radio shelf");
            String track = "{\"id\":1,\"title\":\"Actual\",\"duration\":180,\"artist\":{\"name\":\"Artist\"},\"album\":{\"cover_medium\":\"https://images.example/1\"}}";
            List<MusicHomeRepository.Item> chart = MusicHomeRepository.parseCatalog("{\"data\":[" + track + "," + track + ",{}]}", false, LocalDate.now());
            check(chart.size() == 1, "chart validates and deduplicates provider rows");
            check(chart.get(0).title.equals("Actual") && chart.get(0).duration == 180, "chart metadata preserved");
            String release = "{\"id\":5,\"title\":\"Release\",\"release_date\":\"2026-12-01\",\"artist\":{\"name\":\"Artist\"}}";
            LocalDate date = LocalDate.of(2026, 12, 4);
            check(MusicHomeRepository.parseCatalog("{\"data\":[" + release + "]}", true, date).size() == 1, "dated release accepted");
            for (String invalid : List.of("2020-01-01", "2027-01-01", "", "2026-02-30")) {
                check(MusicHomeRepository.parseCatalog("{\"data\":[" + release.replace("2026-12-01", invalid) + "]}", true, date).isEmpty(), "missing, old, future or invalid date rejected");
            }
            check(MusicHomeRepository.parseCatalog("{\"data\":[]}", false, date).isEmpty(), "empty catalog");
            boolean failed = false;
            try { MusicHomeRepository.parseCatalog("{\"error\":{}}", false, date); }
            catch (IllegalStateException expected) { failed = true; }
            check(failed, "provider error is explicit");
            Files.writeString(new File(storage, "saved_albums.txt").toPath(), "Saved|||SEARCH_ALBUM:Saved::::Artist|||https://images.example/album\ninvalid\n");
            check(own.load(MusicHomeRepository.Section.ALBUMS, cancelled).size() == 1, "account album file and malformed line");
            Files.writeString(new File(playlists, "one.txt").toPath(), "My playlist");
            check(own.load(MusicHomeRepository.Section.PLAYLISTS, cancelled).get(0).reference.endsWith("one.txt"), "playlist opens original account file");
            check(new MusicHomeRepository(0, storage, playlists).load(MusicHomeRepository.Section.POPULAR, cancelled).isEmpty(), "logged out account does not load data");
            uiLifecycle(own);
            homeQueue();
        } finally { WaveHistoryDao.getInstance().close(); }
        System.out.println("Music home checks passed: " + checks);
    }
    static void homeQueue() {
        HomeQueueHarness home = new HomeQueueHarness();
        MusicHomeRepository.Item first = new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK,
                "First", "Artist", "", "deezer:42", "", 200);
        MusicHomeRepository.Item selected = new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK,
                "Second", "Artist", "", "", "abcdef12345", 201);
        MusicHomeRepository.Item last = new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK,
                "Last", "Artist", "", "", "", 202);
        List<MusicHomeRepository.Item> section = List.of(first, selected, last);
        home.playHomeSelection(selected, section);
        check(home.queue.size() == 3, "queue retains the complete section");
        check(home.queue.get(0).title.equals("First") && home.queue.get(2).title.equals("Last"), "section order preserved");
        check(home.selected == home.queue.get(1), "selected result stays selected");
        check(home.queue.get(0).reference.isEmpty(), "unresolved entry stays catalog-only");
        check(home.queue.get(0).catalogId.equals("deezer:42"), "catalog identity retained");
        check(home.queue.get(1).reference.endsWith("abcdef12345"), "recommendation video identity retained");
        org.telegram.messenger.MessageObject local = new org.telegram.messenger.MessageObject(0, "Artist", "First", 200);
        home.audioMessages.add(local);
        home.playHomeSelection(first, section);
        check(home.selected == local, "local recording reused with account and metadata match");
        home.currentAccount = 1;
        home.playHomeSelection(first, section);
        check(home.selected != local, "other account local recording not reused");
    }
    static Object field(Object owner, String name) throws Exception {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
    static void settle() throws Exception {
        Thread.sleep(250);
        org.telegram.messenger.AndroidUtilities.drain();
    }
    static void uiLifecycle(MusicHomeRepository repository) throws Exception {
        org.telegram.messenger.UserConfig.user = 101;
        android.content.Context context = new android.content.Context();
        MusicHomeView view = new MusicHomeView(context, new android.view.View(context), 0, 101, repository, (item, section) -> {});
        try {
            MusicWebSearcher.failChart = true;
            view.refresh(true);
            for (int i = 0; i < 30; i++) {
                settle();
                Map<?,?> states = (Map<?,?>) field(view, "states");
                if (!(boolean) field(states.get(MusicHomeRepository.Section.POPULAR), "loading")) break;
            }
            Map<?,?> states = (Map<?,?>) field(view, "states");
            check((boolean) field(states.get(MusicHomeRepository.Section.POPULAR), "failed"), "section error isolated");
            check(!((List<?>) field(states.get(MusicHomeRepository.Section.RECENT), "items")).isEmpty(), "history survives independent catalog error");
            MusicWebSearcher.failChart = false;
            MusicWebSearcher.gate = new java.util.concurrent.CountDownLatch(1);
            view.refresh(true);
            org.telegram.messenger.UserConfig.user = 202;
            MusicWebSearcher.gate.countDown();
            settle();
            check((boolean) field(states.get(MusicHomeRepository.Section.POPULAR), "loading"), "late account response suppressed");
            org.telegram.messenger.UserConfig.user = 101;
            view.refresh(true);
            view.dispose();
            settle();
            check((boolean) field(view, "disposed"), "destroyed view disposed");
            check(((java.util.concurrent.ExecutorService) field(view, "workers")).isShutdown(), "destroy releases workers");
        } finally {
            view.dispose();
            MusicWebSearcher.gate = null;
        }
    }
}
