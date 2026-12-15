package soundgram.music;

import org.telegram.messenger.FileLog;

import org.json.JSONArray;
import org.json.JSONObject;

import soundgram.music.wave.InnerTubeClient;
import soundgram.music.wave.TrackSanitizer;
import soundgram.music.wave.WaveHistoryDao;
import soundgram.music.wave.WavePreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Home metadata queries. No queue changes, history writes or audio preloading. */
public final class MusicHomeRepository {
    public static final int LIMIT = 12;
    public enum Section { RECENT, RECOMMENDATIONS, RELEASES, POPULAR, ALBUMS, ARTISTS, SIMILAR_ARTISTS, PLAYLISTS }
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

    private final MusicMetadataCache cache;
    private final long userId;
    private final File storage, playlists;
    private final java.util.concurrent.ConcurrentHashMap<Section, AtomicInteger> sectionRequests = new java.util.concurrent.ConcurrentHashMap<>();
    private final AtomicInteger recommendationRequest = new AtomicInteger();
    private Set<String> previousRecommendations = Collections.emptySet();
    private List<Item> previousRecommendationItems = Collections.emptyList();

    public MusicHomeRepository(long userId, File storage, File playlists) {
        this(userId, storage, playlists, new File(storage, "music_home_cache_v1"));
    }

    public MusicHomeRepository(long userId, File storage, File playlists, File cacheDirectory) {
        this.cache = new MusicMetadataCache(cacheDirectory, 2 * 1024 * 1024, 32);
        this.userId = userId;
        this.storage = storage;
        this.playlists = playlists;
    }

    public static boolean clearCache(File cacheDirectory) {
        return new MusicMetadataCache(cacheDirectory, 2 * 1024 * 1024, 32).clear();
    }

    static boolean isRemote(Section section) {
        return section == Section.RECOMMENDATIONS || section == Section.POPULAR
                || section == Section.RELEASES || section == Section.SIMILAR_ARTISTS;
    }

    public List<Item> cached(Section section) {
        if (userId <= 0 || !isRemote(section)) return Collections.emptyList();
        String payload = cache.get(userId + ":" + section, 6 * 60 * 60_000L);
        if (payload == null) return Collections.emptyList();
        try {
            JSONArray array = new JSONArray(payload);
            List<Item> items = new ArrayList<>();
            for (int i = 0; i < Math.min(array.length(), LIMIT); i++) {
                JSONObject item = array.getJSONObject(i);
                String reference = item.optString("reference");
                if (!reference.isEmpty() && !reference.startsWith("deezer:") && !reference.startsWith("SEARCH_ALBUM:")) continue;
                items.add(new Item(Kind.valueOf(item.getString("kind")), item.getString("title"),
                        item.optString("artist"), item.optString("cover"), reference,
                        item.optString("videoId"), Math.max(0, item.optInt("duration"))));
            }
            return items;
        } catch (Exception e) {
            cache.clear();
            FileLog.e("Invalid music home cache", e);
            return Collections.emptyList();
        }
    }

    public List<Item> load(Section section, AtomicBoolean cancelled) throws Exception {
        AtomicInteger sectionRequest = sectionRequests.computeIfAbsent(section, key -> new AtomicInteger());
        int request = sectionRequest.incrementAndGet();
        long cacheGeneration = MusicMetadataCache.generation();
        List<Item> result = query(section, cancelled);
        if (isRemote(section) && !result.isEmpty() && !cancelled.get() && !Thread.currentThread().isInterrupted()) {
            JSONArray array = new JSONArray();
            for (Item item : result) {
                JSONObject value = new JSONObject();
                value.put("kind", item.kind.name()); value.put("title", item.title);
                value.put("artist", item.artist); value.put("cover", item.cover);
                value.put("reference", item.reference); value.put("videoId", item.videoId);
                value.put("duration", item.duration); array.put(value);
            }
            synchronized (sectionRequest) {
                if (request == sectionRequest.get()) cache.put(userId + ":" + section, array.toString(), cacheGeneration);
            }
        }
        return result;
    }

    private List<Item> query(Section section, AtomicBoolean cancelled) throws Exception {
        if (cancelled.get() || userId <= 0) return new ArrayList<>();
        switch (section) {
            case RECENT: return recent(history());
            case RECOMMENDATIONS: return recommendations(history(), cancelled);
            case ARTISTS: return artists(history());
            case SIMILAR_ARTISTS: return discoverArtists(history(), cancelled);
            case ALBUMS: return albums();
            case PLAYLISTS: return playlists();
            case POPULAR:
                return parseCatalog(MusicWebSearcher.fetchHtml(
                        "https://api.deezer.com/chart/0/tracks?limit=12"), false, LocalDate.now());
            case RELEASES:
                return releases(history(), cancelled);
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
            items.add(new Item(Kind.TRACK, entry.title, entry.artist,
                    org.telegram.messenger.MessageObject.getArtworkUrl(entry.artist, entry.title, true), "", "",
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

    private List<WaveHistoryDao.HistoryEntry> preferredSeeds(List<WaveHistoryDao.HistoryEntry> history) {
        WavePreferences preferences = WavePreferences.fromHistory(history, System.currentTimeMillis());
        List<WaveHistoryDao.HistoryEntry> seeds = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WaveHistoryDao.HistoryEntry entry : history) {
            if (entry.startedAt > 0 && valid(entry.title, entry.artist)
                    && (entry.listenedAt > 0 || entry.completedAt > 0)
                    && preferences.score(entry.artist, entry.title) > 0 && seen.add(entry.hash)) seeds.add(entry);
        }
        seeds.sort(Comparator.comparingDouble((WaveHistoryDao.HistoryEntry e) ->
                preferences.score(e.artist, e.title)).reversed());
        return new ArrayList<>(seeds.subList(0, Math.min(6, seeds.size())));
    }

    private List<Item> recommendations(List<WaveHistoryDao.HistoryEntry> history, AtomicBoolean cancelled) {
        int request = recommendationRequest.incrementAndGet();
        WavePreferences preferences = WavePreferences.fromHistory(history, System.currentTimeMillis());
        List<WaveHistoryDao.HistoryEntry> seeds = preferredSeeds(history);
        Collections.rotate(seeds, -(request - 1));
        List<InnerTubeClient.RawTrack> candidates = radioCandidates(seeds, cancelled);
        Map<String, Item> catalogItems = new HashMap<>();
        if (candidates.isEmpty() && !cancelled.get()) {
            try {
                for (Item item : parseCatalog(MusicWebSearcher.fetchHtml(
                        "https://api.deezer.com/chart/0/tracks?limit=48"), false, LocalDate.now(), 48)) {
                    candidates.add(new InnerTubeClient.RawTrack(null, item.title, item.artist, item.duration,
                            null, item.cover));
                    catalogItems.put(TrackSanitizer.generateHash(item.artist, item.title), item);
                }
            } catch (Exception e) { FileLog.e("Music recommendation fallback unavailable", e); }
        }
        Set<String> previous;
        synchronized (this) { previous = new HashSet<>(previousRecommendations); }
        Collections.rotate(candidates, -(request - 1) * 3);
        List<Item> items = rankRecommendations(candidates, preferences, "", previous);
        return acceptRecommendations(items, catalogItems, request, cancelled);
    }

    private List<InnerTubeClient.RawTrack> radioCandidates(List<WaveHistoryDao.HistoryEntry> seeds,
                                                          AtomicBoolean cancelled) {
        List<InnerTubeClient.RawTrack> candidates = new ArrayList<>();
        for (int i = 0; i < Math.min(2, seeds.size()) && !cancelled.get(); i++) {
            WaveHistoryDao.HistoryEntry seed = seeds.get(i);
            for (InnerTubeClient.RawTrack match : InnerTubeClient.searchSongs(
                    seed.artist + " " + seed.title, 5, cancelled)) {
                if (cancelled.get()) return new ArrayList<>();
                if (match == null || match.videoId == null || match.videoId.isEmpty()
                        || !MusicSourceResolver.matches(seed.artist, seed.title, (int) (seed.durationMs / 1000),
                                match.artist, match.title, match.durationSec)) continue;
                candidates.addAll(InnerTubeClient.fetchRadioBatch(match.videoId, null, cancelled).tracks);
                break;
            }
        }
        return candidates;
    }

    private synchronized List<Item> acceptRecommendations(List<Item> items, Map<String, Item> catalogItems,
                                                          int request, AtomicBoolean cancelled) {
        if (cancelled.get() || request != recommendationRequest.get()) return new ArrayList<>();
        if (items.isEmpty()) return new ArrayList<>(previousRecommendationItems);
        Set<String> hashes = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            String hash = TrackSanitizer.generateHash(item.artist, item.title);
            hashes.add(hash);
            if (catalogItems.containsKey(hash)) items.set(i, catalogItems.get(hash));
        }
        previousRecommendations = hashes;
        previousRecommendationItems = new ArrayList<>(items);
        return items;
    }

    static List<Item> rankRecommendations(List<InnerTubeClient.RawTrack> candidates,
                                         WavePreferences preferences, String seedHash) {
        return rankRecommendations(candidates, preferences, seedHash, Collections.emptySet());
    }

    static List<Item> rankRecommendations(List<InnerTubeClient.RawTrack> candidates,
                                         WavePreferences preferences, String seedHash, Set<String> previous) {
        List<InnerTubeClient.RawTrack> remaining = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        seen.add(seedHash);
        for (InnerTubeClient.RawTrack track : candidates) {
            if (track != null && valid(track.title, track.artist)
                    && seen.add(TrackSanitizer.generateHash(track.artist, track.title))) remaining.add(track);
        }
        List<Item> items = new ArrayList<>();
        List<String> artists = new ArrayList<>();
        while (!remaining.isEmpty() && items.size() < LIMIT) {
            InnerTubeClient.RawTrack track = remaining.remove(preferences.choose(
                    remaining, artists, items.size() + 1, previous, true));
            items.add(new Item(Kind.TRACK, track.title, track.artist, track.coverUrl, "",
                    track.videoId, track.durationSec));
            artists.add(WavePreferences.normalizeArtist(track.artist));
            if (artists.size() > WavePreferences.ARTIST_WINDOW) artists.remove(0);
        }
        return items;
    }

    private List<Item> discoverArtists(List<WaveHistoryDao.HistoryEntry> history, AtomicBoolean cancelled) {
        List<Item> items = new ArrayList<>();
        List<WaveHistoryDao.HistoryEntry> seeds = preferredSeeds(history);
        Set<String> seen = new HashSet<>();
        for (Item item : artists(history)) seen.add(WavePreferences.normalizeArtist(item.title));
        for (String name : preferredArtistNames(seeds)) {
            if (cancelled.get()) return new ArrayList<>();
            try {
                long id = artistId(name);
                if (id <= 0 || cancelled.get()) continue;
                JSONArray data = new JSONObject(MusicWebSearcher.fetchHtml(
                        "https://api.deezer.com/artist/" + id + "/related?limit=6")).getJSONArray("data");
                for (int i = 0; i < data.length() && items.size() < LIMIT; i++) {
                    JSONObject artist = data.optJSONObject(i);
                    String related = artist == null ? "" : artist.optString("name", "").trim();
                    if (!related.isEmpty() && seen.add(WavePreferences.normalizeArtist(related))) {
                        items.add(new Item(Kind.ARTIST, related, "", image(artist, "picture_medium"), "", "", 0));
                    }
                }
            } catch (Exception e) { FileLog.e("Similar artists unavailable", e); }
        }
        return cancelled.get() ? new ArrayList<>() : items;
    }

    private List<Item> releases(List<WaveHistoryDao.HistoryEntry> history, AtomicBoolean cancelled) throws Exception {
        List<Item> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String name : preferredArtistNames(preferredSeeds(history))) {
            if (cancelled.get()) return new ArrayList<>();
            try {
                long id = artistId(name);
                if (id <= 0 || cancelled.get()) continue;
                JSONObject response = new JSONObject(MusicWebSearcher.fetchHtml(
                        "https://api.deezer.com/artist/" + id + "/albums?limit=24"));
                JSONArray data = response.getJSONArray("data");
                // Artist album listings may omit the artist object. The verified endpoint supplies it.
                for (int i = 0; i < data.length(); i++) {
                    JSONObject album = data.optJSONObject(i);
                    if (album != null && !album.has("artist")) album.put("artist", new JSONObject().put("name", name));
                }
                List<Item> albums = parseCatalog(response.toString(), true, LocalDate.now(), 24);
                for (Item album : albums) {
                    if (WavePreferences.normalizeArtist(album.artist).equals(WavePreferences.normalizeArtist(name))
                            && seen.add(album.reference) && items.size() < LIMIT) items.add(album);
                }
            } catch (Exception e) { FileLog.e("Preferred artist releases unavailable", e); }
        }
        if (!items.isEmpty() || cancelled.get()) return items;
        return parseCatalog(MusicWebSearcher.fetchHtml(
                "https://api.deezer.com/editorial/0/releases?limit=12"), true, LocalDate.now());
    }

    private static List<String> preferredArtistNames(List<WaveHistoryDao.HistoryEntry> seeds) {
        List<String> names = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WaveHistoryDao.HistoryEntry seed : seeds) {
            if (seen.add(WavePreferences.normalizeArtist(seed.artist))) names.add(seed.artist);
            if (names.size() == 2) break;
        }
        return names;
    }

    private static long artistId(String name) throws Exception {
        JSONArray data = new JSONObject(MusicWebSearcher.fetchHtml(
                "https://api.deezer.com/search/artist?q=" + URLEncoder.encode(name, "UTF-8") + "&limit=5"))
                .getJSONArray("data");
        for (int i = 0; i < data.length(); i++) {
            JSONObject artist = data.optJSONObject(i);
            if (artist != null && WavePreferences.normalizeArtist(name).equals(
                    WavePreferences.normalizeArtist(artist.optString("name", "")))) return artist.optLong("id");
        }
        return 0;
    }

    /** Catalog order is provider order. Missing dates never become claimed new releases. */
    static List<Item> parseCatalog(String response, boolean releases, LocalDate today) throws Exception {
        return parseCatalog(response, releases, today, LIMIT);
    }

    private static List<Item> parseCatalog(String response, boolean releases, LocalDate today, int limit) throws Exception {
        JSONObject root = new JSONObject(response);
        if (root.has("error")) throw new IllegalStateException("Deezer catalog unavailable");
        JSONArray data = root.getJSONArray("data");
        List<Item> items = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < data.length() && items.size() < limit; i++) {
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
