package soundgram.music;

import java.util.*;
import soundgram.music.wave.*;

/** Production scoring over real Wave-2A facts and persisted, account-scoped SQLite rows. */
public class WavePreferencesTest {
    static final long NOW = 1_800_000_000_000L;
    static final WaveHistoryDao dao = WaveHistoryDao.getInstance();
    static int checks;
    static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    static InnerTubeClient.RawTrack song(String artist, String title) {
        return new InnerTubeClient.RawTrack(null, title, artist, 180);
    }
    static WavePreferences profile(long account, long now) {
        return WavePreferences.fromHistory(dao.readHistory(account, WavePreferences.HISTORY_LIMIT), now);
    }
    static void fact(long account, String artist, String title, String kind) {
        MusicPlaybackTracker t = new MusicPlaybackTracker();
        MusicPlaybackTracker.Snapshot[] last = new MusicPlaybackTracker.Snapshot[1];
        long length = kind.equals("complete") ? 10_000 : kind.equals("listen") ? 30_000 : 5_000;
        long duration = kind.equals("complete") ? 10_000 : 180_000;
        t.select(new MusicPlaybackTracker.Track(0, account, artist + "/" + title,
                TrackSanitizer.generateHash(artist, title), artist, title, "wave", 1), s -> last[0] = s, NOW - length);
        for (long p = 0; p <= length; p += 5_000) t.sample(p, duration, p, NOW - length + p, true, 1);
        t.finish(kind.equals("complete") ? "natural" : kind.equals("listen") || kind.equals("start") ? "stopped" : kind, NOW);
        dao.recordPlayback(last[0]);
    }
    static void three(long account, String artist, String kind) {
        for (int i = 0; i < 3; i++) fact(account, artist, "song" + i, kind);
    }
    public static void main(String[] args) {
        try {
            if (args.length > 0) {
                List<InnerTubeClient.RawTrack> pool = Arrays.asList(song("Other", "fresh"), song("Fav", "fresh"));
                check(profile(9001, NOW).choose(pool, Collections.emptyList(), 1) == 1, "reopened JVM rebuilds Fav preference");
                check(profile(9010, NOW).choose(pool, Collections.emptyList(), 1) == 0, "reopened JVM rebuilds other account preference");
                check(profile(9001, NOW).score("Fav", "fresh") == 12, "no profile file/cache needed after restart");
            } else run();
        } finally { dao.close(); }
        System.out.println("Wave preference checks passed: " + checks + (args.length > 0 ? " (restore)" : ""));
    }
    static void run() {
        WavePreferences empty = profile(9001, NOW);
        List<InnerTubeClient.RawTrack> pool = Arrays.asList(song("Other", "fresh"), song("Fav", "fresh"));
        check(!empty.isEnabled() && empty.choose(pool, Collections.emptyList(), 1) == 0, "empty history preserves legacy order");
        check(empty.choose(Collections.emptyList(), Collections.emptyList(), 1) == -1, "empty pool finishes");
        fact(9001, "Fav", "song0", "complete");
        fact(9001, "Fav", "song1", "complete");
        check(!profile(9001, NOW).isEnabled() && profile(9001, NOW).choose(pool, Collections.emptyList(), 1) == 0, "insufficient history uses existing queue");
        fact(9001, "Fav", "song2", "complete");
        WavePreferences fav = profile(9001, NOW);
        check(fav.isEnabled() && fav.choose(pool, Collections.emptyList(), 1) == 1, "completed artist moves ahead of neutral candidate");
        check(fav.score("Fav", "song0") > fav.score("Fav", "fresh"), "exact composition has its own affinity");
        check(fav.choose(Arrays.asList(song("Fav", "fresh"), song("Fav", "song0")), Collections.emptyList(), 1) == 1, "track preference changes ordering within artist");
        check(fav.choose(pool, Collections.emptyList(), 4) == 0, "every fourth candidate preserves original exploration order");
        check(fav.choose(Arrays.asList(song("Tie1", "x"), song("Tie2", "y")), Collections.emptyList(), 1) == 0, "stable ties preserve source order");
        check(!empty.supports(WaveRecommendationMode.FAMILIAR) && fav.supports(WaveRecommendationMode.FAMILIAR), "Familiar requires real positive listening history");
        check(!fav.supports(WaveRecommendationMode.FAVORITES), "no Favorites mode without an explicit favorites source");
        check(fav.choose(pool, Collections.emptyList(), 4, Collections.emptySet(), false, WaveRecommendationMode.FAMILIAR) == 1, "Familiar keeps positive affinity on exploration steps");
        check(fav.choose(pool, Collections.emptyList(), 1, Collections.emptySet(), false, WaveRecommendationMode.DISCOVERY) == 0, "Discovery gives unfamiliar artists more weight");
        check(fav.choose(Arrays.asList(song("New", "a"), song("Other", "b")), Arrays.asList("new"), 1,
                Collections.emptySet(), false, WaveRecommendationMode.VARIETY) == 1, "Variety avoids adjacent artist repetition");
        for (WaveRecommendationMode mode : WaveRecommendationMode.values()) {
            check(fav.choose(Collections.singletonList(song("Fav", "song0")), Arrays.asList("fav", "fav", "fav"), 1,
                    Collections.emptySet(), true, mode) == 0, "mode soft constraints do not starve a singleton: " + mode);
            check(fav.choose(Collections.emptyList(), Collections.emptyList(), 1, Collections.emptySet(), true, mode) == -1,
                    "mode handles an empty pool: " + mode);
        }
        check(WaveRecommendationMode.parse("future") == WaveRecommendationMode.MY_WAVE
                && WaveRecommendationMode.parse("FAVORITES") == WaveRecommendationMode.MY_WAVE, "unknown and unsupported persisted modes fall back safely");
        WavePreferences same = profile(9001, NOW);
        check(Double.doubleToLongBits(same.score("Fav", "song0")) == Double.doubleToLongBits(fav.score("Fav", "song0"))
                && same.choose(pool, Collections.emptyList(), 1) == 1, "identical input produces identical score/order");
        List<WaveHistoryDao.HistoryEntry> one = dao.readHistory(9001, 1);
        List<WaveHistoryDao.HistoryEntry> duplicate = Arrays.asList(one.get(0), one.get(0));
        check(WavePreferences.fromHistory(one, NOW).score("Fav", "song2") == WavePreferences.fromHistory(duplicate, NOW).score("Fav", "song2"), "duplicate attempt does not inflate preferences");
        check(WavePreferences.normalizeArtist(" FAV feat. Guest ").equals("fav"), "existing artist normalization is shared");

        fact(9002, "Replay", "same", "complete");
        double first = profile(9002, NOW).score("Replay", "same");
        fact(9002, "Replay", "same", "complete");
        double repeated = profile(9002, NOW).score("Replay", "same");
        check(repeated > first, "qualified replay has stronger positive signal");
        fact(9002, "Replay", "same", "start");
        check(profile(9002, NOW).score("Replay", "same") == repeated, "mere repeated start has no bonus");
        fact(9008, "Retry", "same", "start");
        fact(9008, "Retry", "same", "complete");
        check(profile(9008, NOW).score("Retry", "same") == first, "retry after a mere start is not a confirmed-listening replay bonus");
        three(9004, "Moderate", "listen");
        WavePreferences moderate = profile(9004, NOW);
        check(moderate.isEnabled() && moderate.score("Moderate", "new") > 0
                && moderate.score("Moderate", "new") < fav.score("Fav", "fresh"), "long listening is positive, weaker than completion");
        fact(9005, "Skip", "song0", "skip");
        WavePreferences accidental = profile(9005, NOW);
        check(!accidental.isEnabled() && accidental.score("Skip", "song0") == -2, "one accidental skip is weak and cannot activate personalization");
        fact(9005, "Skip", "song1", "skip");
        fact(9005, "Skip", "song2", "skip");
        WavePreferences skipped = profile(9005, NOW);
        check(skipped.isEnabled() && skipped.score("Skip", "song0") < accidental.score("Skip", "song0"), "repeated early skips strengthen artist penalty");
        List<InnerTubeClient.RawTrack> negative = Arrays.asList(song("Skip", "song0"), song("Neutral", "new"));
        check(skipped.choose(negative, Collections.emptyList(), 1) == 1, "negative signal lowers priority");
        check(skipped.choose(negative, Collections.emptyList(), 4) == 1, "exploration prefers an unfamiliar artist");
        check(skipped.choose(Collections.singletonList(negative.get(0)), Arrays.asList("skip", "skip"), 1) == 0, "single-artist pool never starves");
        WavePreferences recovered = profile(9005, NOW + WavePreferences.HISTORY_WINDOW_MS);
        check(!recovered.isEnabled() && recovered.score("Skip", "song0") == 0, "old negative preference expires without deleting history");
        check(dao.readHistory(9005, 10).size() == 3, "preference expiry does not prune listening data");
        check(profile(9001, NOW + WavePreferences.HISTORY_WINDOW_MS / 2).score("Fav", "fresh") < fav.score("Fav", "fresh"), "old positive affinity decays");
        for (String reason : Arrays.asList("error", "replaced", "queue_changed", "transition", "cancelled")) fact(9006, "Technical", reason, reason);
        check(!profile(9006, NOW).isEnabled() && profile(9006, NOW).score("Technical", "error") == 0, "technical endings are not dislikes");
        three(9007, "Starts", "start");
        check(!profile(9007, NOW).isEnabled() && profile(9007, NOW).score("Starts", "song0") == 0, "starts alone cannot create preferences");
        three(9010, "Other", "complete");
        check(profile(9010, NOW).choose(pool, Collections.emptyList(), 1) == 0 && fav.choose(pool, Collections.emptyList(), 1) == 1, "Telegram user IDs have independent preferences");

        List<InnerTubeClient.RawTrack> many = new ArrayList<>();
        for (int i = 0; i < 10; i++) many.add(song("Fav", "fav" + i));
        for (int i = 0; i < 12; i++) many.add(song("Discovery" + i, "new" + i));
        List<String> recent = new ArrayList<>();
        Set<String> delivered = new HashSet<>();
        int sequence = 1;
        while (!many.isEmpty()) {
            String last = recent.isEmpty() ? "" : recent.get(recent.size() - 1);
            boolean alternative = many.stream().anyMatch(t -> !WavePreferences.normalizeArtist(t.artist).equals(last));
            InnerTubeClient.RawTrack selected = many.remove(fav.choose(many, recent, sequence++));
            String artist = WavePreferences.normalizeArtist(selected.artist);
            check(!alternative || !artist.equals(last), "no adjacent artist repetition when another artist is available");
            check(delivered.add(selected.artist + "/" + selected.title), "candidate removed once, no endless replay");
            recent.add(artist);
            while (recent.size() > WavePreferences.ARTIST_WINDOW) recent.remove(0);
            if (sequence <= 13) check(Collections.frequency(recent, "fav") <= 2, "favorite artist limited to two of five while alternatives exist");
        }
        check(delivered.size() == 22, "finite pool drains completely without hard filtering");
        discoveryChecks(fav);
    }

    static void discoveryChecks(WavePreferences fav) {
        List<InnerTubeClient.RawTrack> tracks = Arrays.asList(song("Fav", "song0"), song("Fav", "fresh"));
        check(fav.choose(tracks, Collections.emptyList(), 1, Collections.emptySet(), true) == 1,
                "confirmed recent track loses priority even to a new track by the same artist");
        check(fav.choose(tracks, Collections.emptyList(), 1, Collections.emptySet(), false) == 0,
                "explicit artist and album modes can retain exact track preference");
        check(profile(9001, NOW + WavePreferences.RECENT_WINDOW_MS + 1).choose(
                tracks, Collections.emptyList(), 1, Collections.emptySet(), true) == 0,
                "recent suppression expires without permanent exclusion");
        Set<String> exposure = Collections.singleton(TrackSanitizer.generateHash("Fav", "fresh"));
        check(fav.choose(Collections.singletonList(tracks.get(1)), Arrays.asList("fav", "fav"), 1, exposure, true) == 0,
                "single recent exposed track remains eligible");
        check(fav.choose(Arrays.asList(song("Fav", "fresh"), song("Unknown", "new")),
                Collections.emptyList(), 4, Collections.emptySet(), true) == 1,
                "bounded exploration selects unfamiliar music over a positive known artist");
        WavePreferences cold = WavePreferences.empty();
        check(cold.choose(Arrays.asList(song("Same", "one"), song("Other", "two")),
                Collections.singletonList("same"), 1) == 1, "cold start still enforces artist diversity");
        check(cold.choose(Arrays.asList(song("Same", "one"), song("Other", "two")),
                Collections.emptyList(), 1, Collections.singleton(TrackSanitizer.generateHash("Same", "one")), true) == 1,
                "transient exposure also diversifies accounts without listening signals");
    }
}
