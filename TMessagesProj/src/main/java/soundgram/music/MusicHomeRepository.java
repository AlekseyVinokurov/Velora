package soundgram.music;

import org.json.JSONArray;
import org.json.JSONObject;

import soundgram.music.wave.InnerTubeClient;
import soundgram.music.wave.TrackSanitizer;
import soundgram.music.wave.WaveHistoryDao;
import soundgram.music.wave.WavePreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Read-only home queries. No queue changes, history writes or audio preloading. */
public final class MusicHomeRepository {
    public static final int LIMIT = 12;
    public enum Section { RECENT, RECOMMENDATIONS, RELEASES, POPULAR, ALBUMS, ARTISTS, PLAYLISTS }
    public enum Kind { TRACK, ALBUM, ARTIST, PLAYLIST }

    public static final class Item {
        public final Kind kind;
        public final String title, artist, cover, reference, videoId;
        public final int duration;

        public Item(Kind kind, String title, String artist, String cover, String reference,
                    String videoId, int duration) {
            this.kind = kind;
            this.title = title;
            this.artist = artist;
            this.cover = cover;
            this.reference = reference;
            this.videoId = videoId;
            this.duration = duration;
        }
    }

    private final long userId;
    private final File storage, playlists;

    public MusicHomeRepository(long userId, File storage, File playlists) {
        this.userId = userId;
        this.storage = storage;
        this.playlists = playlists;
    }

    public List<Item> load(Section section, AtomicBoolean cancelled) throws Exception {
        if (cancelled.get() || userId <= 0) return new ArrayList<>();
        switch (section) {
            case RECENT: return recent(history());
            case RECOMMENDATIONS: return recommendations(history(), cancelled);
            case ARTISTS: return artists(history());
            case ALBUMS: return albums();
            case PLAYLISTS: return playlists();
            case POPULAR:
                return parseCatalog(MusicWebSearcher.fetchHtml(
                        "https://api.deezer.com/chart/0/tracks?limit=12"), false, LocalDate.now());
            case RELEASES:
                return parseCatalog(MusicWebSearcher.fetchHtml(
                        "https://api.deezer.com/editorial/0/releases?limit=12"), true, LocalDate.now());
            default: throw new IllegalArgumentException("Unknown home section");
        }
    }

    private List<WaveHistoryDao.HistoryEntry> history() {
        return WaveHistoryDao.getInstance().readHistory(userId, WavePreferences.HISTORY_LIMIT);
    }

    static List<Item> recent(List<WaveHistoryDao.HistoryEntry> history) {
        List<Item> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WaveHistoryDao.HistoryEntry entry : history) {
            if (entry.startedAt <= 0 || !valid(entry.title, entry.artist) || !seen.add(entry.hash)) continue;
            items.add(new Item(Kind.TRACK, entry.title, entry.artist, "", "", "",
                    (int) Math.min(Integer.MAX_VALUE, Math.max(0, entry.durationMs / 1000))));
            if (items.size() == LIMIT) break;
        }
        return items;
    }

    static List<Item> artists(List<WaveHistoryDao.HistoryEntry> history) {
        List<Item> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Item track : recent(history)) {
            if (seen.add(WavePreferences.normalizeArtist(track.artist))) {
                items.add(new Item(Kind.ARTIST, track.artist, "", "", "", "", 0));
            }
        }
        return items;
    }

    private List<Item> recommendations(List<WaveHistoryDao.HistoryEntry> history,
                                       AtomicBoolean cancelled) {
        WavePreferences preferences = WavePreferences.fromHistory(history, System.currentTimeMillis());
        if (!preferences.isEnabled()) return new ArrayList<>();
        WaveHistoryDao.HistoryEntry seed = null;
        for (WaveHistoryDao.HistoryEntry entry : history) {
            if (!valid(entry.title, entry.artist) || (entry.listenedAt <= 0 && entry.completedAt <= 0)
                    || preferences.score(entry.artist, entry.title) <= 0) continue;
            if (seed == null || preferences.score(entry.artist, entry.title)
                    > preferences.score(seed.artist, seed.title)) seed = entry;
        }
        if (seed == null || cancelled.get()) return new ArrayList<>();
        List<InnerTubeClient.RawTrack> matches = InnerTubeClient.searchSongs(
                seed.artist + " " + seed.title, 5, cancelled);
        String seedHash = TrackSanitizer.generateHash(seed.artist, seed.title);
        for (InnerTubeClient.RawTrack match : matches) {
            // Do not turn an unrelated search hit into a personalized radio seed.
            if (cancelled.get()) break;
            if (match.videoId == null || match.videoId.isEmpty()
                    || !MusicSourceResolver.matches(seed.artist, seed.title, (int) (seed.durationMs / 1000),
                            match.artist, match.title, match.durationSec)) continue;
            return rankRecommendations(InnerTubeClient.fetchRadioBatch(match.videoId, null, cancelled).tracks,
                    preferences, seedHash);
        }
        return new ArrayList<>();
    }

    static List<Item> rankRecommendations(List<InnerTubeClient.RawTrack> candidates,
                                         WavePreferences preferences, String seedHash) {
        List<InnerTubeClient.RawTrack> ranked = new ArrayList<>(candidates);
        ranked.sort(Comparator.comparingDouble((InnerTubeClient.RawTrack t) ->
                preferences.score(t.artist, t.title)).reversed());
        List<Item> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        seen.add(seedHash);
        for (InnerTubeClient.RawTrack track : ranked) {
            if (!valid(track.title, track.artist)
                    || !seen.add(TrackSanitizer.generateHash(track.artist, track.title))) continue;
            items.add(new Item(Kind.TRACK, track.title, track.artist, track.coverUrl, "",
                    track.videoId, track.durationSec));
            if (items.size() == LIMIT) break;
        }
        return items;
    }

    /** Catalog order is provider order. Missing dates never become claimed new releases. */
    static List<Item> parseCatalog(String response, boolean releases, LocalDate today) throws Exception {
        JSONObject root = new JSONObject(response);
        if (root.has("error")) throw new IllegalStateException("Deezer catalog unavailable");
        JSONArray data = root.getJSONArray("data");
        List<Item> items = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < data.length() && items.size() < LIMIT; i++) {
            JSONObject value = data.optJSONObject(i);
            if (value == null) continue;
            JSONObject artist = value.optJSONObject("artist");
            String title = value.optString("title", "").trim();
            String name = artist == null ? "" : artist.optString("name", "").trim();
            long id = value.optLong("id");
            if (id <= 0 || !valid(title, name) || !seen.add(id)) continue;
            if (releases) {
                LocalDate date;
                try { date = LocalDate.parse(value.optString("release_date", "")); }
                catch (java.time.format.DateTimeParseException e) { continue; }
                if (date.isAfter(today) || date.isBefore(today.minusDays(90))) continue;
                items.add(new Item(Kind.ALBUM, title, name, image(value, "cover_medium"),
                        "SEARCH_ALBUM:" + title + "::::" + name, "", 0));
            } else {
                JSONObject album = value.optJSONObject("album");
                int duration = value.optInt("duration");
                if (duration <= 0) continue;
                items.add(new Item(Kind.TRACK, title, name, image(album, "cover_medium"), "deezer:" + id, "", duration));
            }
        }
        return items;
    }

    private List<Item> albums() throws Exception {
        List<Item> items = new ArrayList<>();
        if (storage == null) return items;
        File file = new File(storage, "saved_albums.txt");
        if (!file.exists()) return items;
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null && items.size() < LIMIT) {
                String[] parts = line.split("\\|\\|\\|", -1);
                if (parts.length >= 3 && !parts[0].trim().isEmpty() && !parts[1].trim().isEmpty()) {
                    items.add(new Item(Kind.ALBUM, parts[0], "", parts[2], parts[1], "", 0));
                }
            }
        }
        return items;
    }

    private List<Item> playlists() {
        List<Item> items = new ArrayList<>();
        File[] files = playlists == null ? null : playlists.listFiles((dir, name) -> name.endsWith(".txt"));
        if (files == null) return items;
        java.util.Arrays.sort(files, Comparator.comparing(File::getName));
        for (File file : files) {
            PlaylistSyncManager.PlaylistData data = PlaylistSyncManager.readPlaylistFile(file);
            if (!data.isDeleted && !data.title.trim().isEmpty()) {
                items.add(new Item(Kind.PLAYLIST, data.title, "", "", file.getAbsolutePath(), "", 0));
                if (items.size() == LIMIT) break;
            }
        }
        return items;
    }

    private static String image(JSONObject object, String key) {
        String url = object == null ? "" : object.optString(key, "");
        return url.startsWith("https://") ? url : "";
    }

    private static boolean valid(String title, String artist) {
        return title != null && !title.trim().isEmpty() && artist != null && !artist.trim().isEmpty();
    }
}
