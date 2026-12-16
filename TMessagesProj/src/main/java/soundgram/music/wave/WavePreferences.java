package soundgram.music.wave;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** A transient, deterministic view of account-scoped listening facts; never stores history. */
public final class WavePreferences {
    public static final int HISTORY_LIMIT = 500;
    public static final long HISTORY_WINDOW_MS = 90L * 24 * 60 * 60 * 1000;
    private static final int MIN_SIGNALS = 3;
    private static final double COMPLETED = 4, LISTENED = 1, REPLAY_BONUS = 2;
    private static final double EARLY_SKIP = 1, REPEATED_SKIP = 2, MAX_AFFINITY = 12;
    public static final int ARTIST_WINDOW = 5;
    private static final int EXPLORE_EVERY = 4;
    private static final double RECENT_PENALTY = 32;
    public static final long RECENT_WINDOW_MS = 2L * 60 * 60 * 1000;

    private final Map<String, Double> artists, tracks, artistSkips;
    private final int signals;
    private final Set<String> recentTracks;

    private WavePreferences(Map<String, Double> artists, Map<String, Double> tracks,
                            Map<String, Double> artistSkips, int signals, Set<String> recentTracks) {
        this.artists = artists;
        this.tracks = tracks;
        this.artistSkips = artistSkips;
        this.signals = signals;
        this.recentTracks = recentTracks;
    }

    public static WavePreferences empty() {
        return fromHistory(Collections.emptyList(), 0);
    }

    /** Caller reads one Telegram user ID through WaveHistoryDao; no global/account-slot cache. */
    public static WavePreferences fromHistory(List<WaveHistoryDao.HistoryEntry> history, long nowMs) {
        Map<String, Double> artists = new HashMap<>(), tracks = new HashMap<>(), skips = new HashMap<>();
        Set<String> seen = new HashSet<>(), qualified = new HashSet<>(), recent = new HashSet<>();
        for (WaveHistoryDao.HistoryEntry e : history) {
            if (e != null && e.startedAt > 0 && (e.completedAt > 0 || e.listenedAt > 0)
                    && Math.max(0, nowMs - Math.max(e.completedAt, e.listenedAt)) < HISTORY_WINDOW_MS) {
                qualified.add(e.attemptId);
                if (nowMs - Math.max(e.completedAt, e.listenedAt) < RECENT_WINDOW_MS && e.hash != null) {
                    recent.add(e.hash);
                }
            }
        }
        int signals = 0;
        for (WaveHistoryDao.HistoryEntry e : history) {
            if (e == null || e.startedAt <= 0 || !seen.add(e.attemptId)) continue;
            double points = e.completedAt > 0 ? COMPLETED : e.listenedAt > 0 ? LISTENED : 0;
            boolean earlySkip = points == 0 && e.skippedAt > 0 && "skip".equals(e.endReason)
                    && e.listenedMs < MusicPlaybackTracker.EARLY_SKIP_MS;
            if (points > 0 && qualified.contains(e.replayOf)) points += REPLAY_BONUS;
            if (earlySkip) points = -EARLY_SKIP;
            if (points == 0) continue; // Starts, errors and technical transitions are not dislikes.
            long eventAt = Math.max(e.completedAt, Math.max(e.listenedAt, e.skippedAt));
            long age = Math.max(0, nowMs - eventAt);
            if (age >= HISTORY_WINDOW_MS) continue;
            double weight = 1.0 - age / (double) HISTORY_WINDOW_MS;
            signals++;
            String artist = normalizeArtist(e.artist);
            if (!artist.isEmpty()) {
                artists.put(artist, artists.getOrDefault(artist, 0.0) + points * weight);
                if (earlySkip) skips.put(artist, skips.getOrDefault(artist, 0.0) + weight);
            }
            if (e.hash != null && !e.hash.isEmpty()) {
                tracks.put(e.hash, tracks.getOrDefault(e.hash, 0.0) + points * weight);
            }
        }
        return new WavePreferences(artists, tracks, skips, signals, recent);
    }

    public boolean isEnabled() {
        return signals >= MIN_SIGNALS;
    }

    public boolean supports(WaveRecommendationMode mode) {
        if (mode == WaveRecommendationMode.FAVORITES) return false;
        return mode != WaveRecommendationMode.FAMILIAR || isEnabled() && artists.values().stream().anyMatch(value -> value > 0);
    }

    public static String normalizeArtist(String artist) {
        return TrackSanitizer.cleanArtist(artist).trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static double bounded(double score) {
        return Math.max(-MAX_AFFINITY, Math.min(MAX_AFFINITY, score));
    }

    /** Completion replaces the moderate signal; artist and exact-track affinities are added. */
    public double score(String artist, String title) {
        String key = normalizeArtist(artist);
        double affinity = artists.getOrDefault(key, 0.0)
                - REPEATED_SKIP * Math.max(0, artistSkips.getOrDefault(key, 0.0) - 2);
        return bounded(affinity) + bounded(tracks.getOrDefault(TrackSanitizer.generateHash(artist, title), 0.0));
    }

    /** Rank only the genre-filtered pool. Ties preserve order; exploration favors unfamiliar artists. */
    public int choose(List<InnerTubeClient.RawTrack> candidates, List<String> recentArtists, int sequence) {
        return choose(candidates, recentArtists, sequence, Collections.emptySet(), false);
    }

    /** Soft recency penalties reorder candidates; even a singleton remains eligible. */
    public int choose(List<InnerTubeClient.RawTrack> candidates, List<String> recentArtists, int sequence,
                      Set<String> exposedTracks, boolean suppressRecent) {
        return choose(candidates, recentArtists, sequence, exposedTracks, suppressRecent, WaveRecommendationMode.MY_WAVE);
    }

    public int choose(List<InnerTubeClient.RawTrack> candidates, List<String> recentArtists, int sequence,
                      Set<String> exposedTracks, boolean suppressRecent, WaveRecommendationMode mode) {
        if (candidates.isEmpty()) return -1;
        if (!supports(mode)) mode = WaveRecommendationMode.MY_WAVE;
        boolean explore = sequence % EXPLORE_EVERY == 0;
        String last = recentArtists.isEmpty() ? "" : recentArtists.get(recentArtists.size() - 1);
        Map<String, Integer> counts = new HashMap<>();
        for (String artist : recentArtists) counts.put(artist, counts.getOrDefault(artist, 0) + 1);
        // Prefer <=2/5 and no adjacent repeats; relax only when the pool cannot satisfy that.
        for (int pass = 0; pass < 3; pass++) {
            int best = -1;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < candidates.size(); i++) {
                InnerTubeClient.RawTrack candidate = candidates.get(i);
                String artist = normalizeArtist(candidate.artist);
                if (!artist.isEmpty()) {
                    if (pass < 2 && artist.equals(last)) continue;
                    if (pass == 0 && counts.getOrDefault(artist, 0) >= mode.artistLimit) continue;
                }
                double value = !isEnabled() ? 0 : explore
                        ? (artists.containsKey(artist) ? 0 : 1) : score(candidate.artist, candidate.title);
                if (mode != WaveRecommendationMode.MY_WAVE) {
                    value = (isEnabled() ? score(candidate.artist, candidate.title) : 0) * mode.affinity
                            + (artists.containsKey(artist) ? 0 : mode.novelty)
                            - counts.getOrDefault(artist, 0) * mode.diversity;
                }
                String hash = TrackSanitizer.generateHash(candidate.artist, candidate.title);
                if (suppressRecent && (recentTracks.contains(hash) || exposedTracks.contains(hash))) value -= RECENT_PENALTY * mode.repetition;
                if (best == -1 || value > bestScore) {
                    best = i;
                    bestScore = value;
                }
            }
            if (best != -1) return best;
        }
        return 0;
    }
}
