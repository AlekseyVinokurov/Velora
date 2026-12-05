package soundgram.music;

import org.json.JSONArray;
import org.json.JSONObject;
import soundgram.music.wave.InnerTubeClient;

import java.net.URI;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/** Small anonymous AAC-LC/Opus subset, not a cipher solver or SABR implementation.
 * Design references and pinned upstream revisions are recorded in docs/MUSIC_SOURCES.ru.md.
 * Implemented locally; no Metrolist/InnerTubeX/QuackJS source is vendored.
 */
public final class YouTubeMusicClient {
    private static final String PREFIX = "https://music.youtube.com/watch?v=";
    private static final long EXPIRY_MARGIN_MS = 30_000;
    private static final Cache CACHE = new Cache(InnerTubeClient::requestAudioPlayer, System::currentTimeMillis);

    public static final class Stream {
        public final String videoId, url, title, artist, artwork;
        public final int duration, itag;
        public final long expiresAtMs, contentLength;
        public final Map<String, String> headers;
        public final MusicAudioQuality.Representation audio;

        private Stream(String id, String url, String title, String artist, String artwork,
                       int duration, long expiresAtMs, int itag, long contentLength,
                       MusicAudioQuality.Representation audio) {
            this.videoId = id;
            this.url = url;
            this.title = title;
            this.artist = artist;
            this.artwork = artwork;
            this.duration = duration;
            this.expiresAtMs = expiresAtMs;
            this.itag = itag;
            this.contentLength = contentLength;
            this.audio = audio;
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("User-Agent", InnerTubeClient.AUDIO_USER_AGENT);
            headers.put("Origin", "https://music.youtube.com");
            headers.put("Referer", "https://music.youtube.com/");
            headers.put("Accept", audio.codec == MusicAudioQuality.Codec.OPUS ? "audio/webm" : "audio/mp4");
            headers.put("Accept-Encoding", "identity");
            this.headers = Collections.unmodifiableMap(headers);
        }
    }

    interface PlayerLoader { String load(String videoId); }

    static final class Cache {
        private final PlayerLoader loader;
        private final LongSupplier clock;
        private long networkEpoch = MusicNetworkState.epoch();
        private final java.util.Map<String, java.util.concurrent.FutureTask<List<Stream>>> requests = new java.util.HashMap<>();
        private long revision;
        private final LinkedHashMap<String, List<Stream>> entries = new LinkedHashMap<>();
        Cache(PlayerLoader loader, LongSupplier clock) { this.loader = loader; this.clock = clock; }
        void invalidate(String videoId) { synchronized (entries) { entries.remove(videoId); requests.remove(videoId); revision++; } }
        void clear() { synchronized (entries) { entries.clear(); requests.clear(); revision++; } }
        Stream resolve(String videoId) { return resolve(videoId, null); }
        Stream resolve(String videoId, Stream locked) { return resolve(videoId, locked, true); }
        private Stream resolve(String videoId, Stream locked, boolean retryCancelled) {
            if (!validId(videoId)) return null;
            long requestEpoch = MusicNetworkState.epoch();
            long expectedRevision;
            java.util.concurrent.FutureTask<List<Stream>> task;
            boolean owner;
            synchronized (entries) {
                if (networkEpoch != requestEpoch) { entries.clear(); requests.clear(); networkEpoch = requestEpoch; revision++; }
                Stream cached = selectStream(entries.get(videoId), locked, clock.getAsLong());
                if (cached != null) {
                    MusicDiagnostics.record(MusicDiagnostics.Event.CACHE_HIT, MusicDiagnostics.Provider.YOUTUBE, 0, entries.size(), 0);
                    return cached;
                }
                MusicDiagnostics.record(MusicDiagnostics.Event.CACHE_MISS, MusicDiagnostics.Provider.YOUTUBE, 0, entries.size(), 0);
                expectedRevision = revision;
                task = requests.get(videoId);
                owner = task == null;
                if (owner) {
                    task = new java.util.concurrent.FutureTask<>(() -> {
                        String response = loader.load(videoId);
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Player metadata cancelled");
                        return parseRepresentations(response, videoId, clock.getAsLong());
                    });
                    requests.put(videoId, task);
                }
            }
            if (owner) task.run();
            try {
                List<Stream> loaded = task.get();
                synchronized (entries) {
                    if (requestEpoch != MusicNetworkState.epoch() || expectedRevision != revision
                            || Thread.currentThread().isInterrupted()) return null;
                    if (!loaded.isEmpty()) {
                        if (!entries.containsKey(videoId) && entries.size() >= 32) {
                            entries.remove(entries.keySet().iterator().next());
                            MusicDiagnostics.record(MusicDiagnostics.Event.CACHE_EVICT, MusicDiagnostics.Provider.YOUTUBE, 0, 1, 0);
                        }
                        entries.put(videoId, loaded);
                    }
                }
                return selectStream(loaded, locked, clock.getAsLong());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (java.util.concurrent.ExecutionException e) {
                if (retryCancelled && e.getCause() instanceof InterruptedException && !Thread.currentThread().isInterrupted()
                        && requestEpoch == MusicNetworkState.epoch()) {
                    synchronized (entries) { if (requests.get(videoId) == task) requests.remove(videoId); }
                    return resolve(videoId, locked, false);
                }
                return null;
            }
            finally {
                if (owner) synchronized (entries) { if (requests.get(videoId) == task) requests.remove(videoId); }
            }
        }
        boolean has(String videoId) {
            synchronized (entries) {
                return networkEpoch == MusicNetworkState.epoch()
                        && selectStream(entries.get(videoId), null, clock.getAsLong()) != null;
            }
        }
        boolean canDowngrade(Stream current) {
            synchronized (entries) {
                if (networkEpoch != MusicNetworkState.epoch()) return false;
                Stream next = selectStream(entries.get(current.videoId), null, clock.getAsLong());
                return next != null && next.itag != current.itag && next.audio.bitrate > 0
                        && next.audio.bitrate < current.audio.bitrate;
            }
        }
    }

    private static Stream selectStream(List<Stream> streams, Stream locked, long now) {
        if (streams == null) return null;
        List<Stream> fresh = new ArrayList<>();
        List<MusicAudioQuality.Representation> formats = new ArrayList<>();
        for (Stream stream : streams) {
            if (stream.expiresAtMs <= now + EXPIRY_MARGIN_MS) continue;
            if (locked != null) {
                if (stream.videoId.equals(locked.videoId) && stream.itag == locked.itag
                        && stream.audio.codec == locked.audio.codec && stream.contentLength == locked.contentLength) return stream;
            } else { fresh.add(stream); formats.add(stream.audio); }
        }
        if (locked != null) return null;
        int selected = MusicAudioQuality.select(formats, MusicAudioQuality.mode(), MusicAudioQuality.budget());
        return selected < 0 ? null : fresh.get(selected);
    }

    private YouTubeMusicClient() {}

    public static Stream resolve(String videoId) { return CACHE.resolve(videoId); }
    static Stream resolve(String videoId, Stream locked) { return CACHE.resolve(videoId, locked); }
    public static boolean canDowngrade(Stream current) {
        return current != null && MusicAudioQuality.mode() == MusicAudioQuality.Mode.AUTO && CACHE.canDowngrade(current);
    }

    public static boolean isPrepared(String videoId) { return CACHE.has(videoId); }

    public static void clearCache() { CACHE.clear(); }

    public static void invalidate(String reference) { CACHE.invalidate(videoId(reference)); }

    public static String reference(String videoId) { return validId(videoId) ? PREFIX + videoId : null; }

    public static String videoId(String reference) {
        if (reference == null || !reference.startsWith(PREFIX)) return null;
        String id = reference.substring(PREFIX.length());
        return validId(id) ? id : null;
    }

    public static boolean isReference(String value) { return videoId(value) != null; }

    private static boolean validId(String id) { return id != null && id.matches("[A-Za-z0-9_-]{11}"); }

    /** Resolve a catalog candidate only after confirming a compatible full audio-only format. */
    public static MusicWebSearcher.WebTrack candidate(InnerTubeClient.RawTrack candidate) {
        if (candidate == null) return null;
        Stream stream = resolve(candidate.videoId);
        if (stream == null) return null;
        String title = safeText(candidate.title) ? candidate.title : stream.title;
        String artist = safeText(candidate.artist) ? candidate.artist : stream.artist;
        if (!safeText(title) || !safeText(artist)) return null;
        MusicWebSearcher.WebTrack track = new MusicWebSearcher.WebTrack(title, artist, reference(stream.videoId),
                String.format(Locale.US, "%d:%02d", stream.duration / 60, stream.duration % 60), stream.artwork);
        track.title = title;
        track.artist = artist;
        return track;
    }

    public static List<MusicWebSearcher.WebTrack> search(String query) {
        List<MusicWebSearcher.WebTrack> results = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        long deadline = System.nanoTime() + 8_000_000_000L;
        for (InnerTubeClient.RawTrack candidate : InnerTubeClient.searchSongsForPlayback(query, 3)) {
            if (System.nanoTime() >= deadline) break;
            if (!seen.add(candidate.videoId)) continue;
            MusicWebSearcher.WebTrack track = candidate(candidate);
            if (track != null) results.add(track);
        }
        return results;
    }

    /** Reject unrelated catalog candidates before requesting full audio descriptors. */
    static MusicWebSearcher.WebTrack searchMatch(String artist, String title, int duration) {
        MusicWebSearcher.WebTrack match = null;
        java.util.Set<String> seen = new java.util.HashSet<>();
        long deadline = System.nanoTime() + 8_000_000_000L;
        for (InnerTubeClient.RawTrack candidate : InnerTubeClient.searchSongsForPlayback(artist + " " + title, 3)) {
            if (Thread.currentThread().isInterrupted() || System.nanoTime() >= deadline) return null;
            if (!seen.add(candidate.videoId) || !MusicSourceResolver.matches(artist, title, duration,
                    candidate.artist, candidate.title, candidate.durationSec > 0 ? candidate.durationSec : duration)) continue;
            MusicWebSearcher.WebTrack track = candidate(candidate);
            if (track == null || !MusicSourceResolver.matches(artist, title, duration, track.artist, track.title,
                    ChannelMusicFragment.parseDuration(track.duration))) continue;
            if (match != null) return null;
            match = track;
        }
        return Thread.currentThread().isInterrupted() ? null : match;
    }

    static Stream parsePlayer(String body, String requestedId, long nowMs) {
        return selectStream(parseRepresentations(body, requestedId, nowMs), null, nowMs);
    }

    private static List<Stream> parseRepresentations(String body, String requestedId, long nowMs) {
        if (!validId(requestedId)) return Collections.emptyList();
        try {
            JSONObject root = new JSONObject(body);
            JSONObject status = root.optJSONObject("playabilityStatus");
            JSONObject details = root.optJSONObject("videoDetails");
            JSONObject data = root.optJSONObject("streamingData");
            if (status == null || !"OK".equals(status.optString("status")) || details == null || data == null
                    || !requestedId.equals(details.optString("videoId"))
                    || details.optBoolean("isLiveContent", false) || details.optBoolean("isUpcoming", false)
                    || hasProtection(root, "licenseInfos") || hasProtection(root, "drmFamilies")
                    || hasProtection(data, "licenseInfos") || hasProtection(data, "drmFamilies")) return Collections.emptyList();
            int duration = details.optInt("lengthSeconds", 0);
            if (duration <= 0) return Collections.emptyList();
            long lifetime = data.optLong("expiresInSeconds", 0);
            if (lifetime <= 0 || lifetime > Long.MAX_VALUE / 1000 - nowMs / 1000) return Collections.emptyList();
            long responseExpiry = nowMs + lifetime * 1000;
            JSONArray formats = data.optJSONArray("adaptiveFormats");
            if (formats == null) return Collections.emptyList();
            String cover = "";
            JSONObject thumbnail = details.optJSONObject("thumbnail");
            JSONArray images = thumbnail == null ? null : thumbnail.optJSONArray("thumbnails");
            if (images != null && images.length() > 0) {
                JSONObject image = images.optJSONObject(images.length() - 1);
                String value = image == null ? "" : image.optString("url", "");
                if (value.startsWith("https://") && safeText(value)) cover = value;
            }
            List<Stream> streams = new ArrayList<>();
            for (int i = 0; i < Math.min(formats.length(), 100); i++) {
                JSONObject format = formats.optJSONObject(i);
                if (format == null) continue;
                String mime = format.optString("mimeType", "");
                MusicAudioQuality.Codec codec = mime.matches("audio/mp4;\\s*codecs=\"mp4a\\.40\\.2\"")
                        ? MusicAudioQuality.Codec.AAC : mime.matches("audio/webm;\\s*codecs=\"opus\"")
                        ? MusicAudioQuality.Codec.OPUS : null;
                if (codec == null
                        || format.has("width") || format.has("height")
                        || !format.optString("signatureCipher", "").isEmpty()
                        || !format.optString("cipher", "").isEmpty()
                        || hasProtection(format, "drmFamilies") || hasProtection(format, "drmTrackType")
                        || format.optLong("contentLength", 0) <= 0 || format.optInt("itag", -1) < 0) continue;
                JSONObject audioTrack = format.optJSONObject("audioTrack");
                if (audioTrack != null && !audioTrack.optBoolean("audioIsDefault", false)) continue;
                long formatDuration = format.optLong("approxDurationMs", 0);
                if (formatDuration <= 0 || Math.abs(formatDuration - duration * 1000L) > 3000) continue;
                String url = format.optString("url", "");
                long urlExpiry = mediaUrlExpiry(url);
                long expiry = Math.min(responseExpiry, urlExpiry);
                if (expiry <= nowMs + EXPIRY_MARGIN_MS) continue;
                int bitrate = format.optInt("averageBitrate", 0);
                if (bitrate <= 0) bitrate = format.optInt("bitrate", 0);
                String quality = format.optString("audioQuality", "");
                int tier = "AUDIO_QUALITY_HIGH".equals(quality) ? 3 : "AUDIO_QUALITY_MEDIUM".equals(quality)
                        ? 2 : "AUDIO_QUALITY_LOW".equals(quality) ? 1 : 0;
                MusicAudioQuality.Representation audio = new MusicAudioQuality.Representation(codec, bitrate,
                        format.optInt("audioSampleRate", 0), format.optInt("audioChannels", 0), tier);
                streams.add(new Stream(requestedId, url, details.optString("title", ""), details.optString("author", ""),
                        cover, duration, expiry, format.getInt("itag"), format.getLong("contentLength"), audio));
            }
            return streams;
        } catch (Exception ignored) { return Collections.emptyList(); }
    }

    private static long mediaUrlExpiry(String value) {
        try {
            URI uri = new URI(value);
            String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || host == null
                    || !(host.equals("googlevideo.com") || host.endsWith(".googlevideo.com"))
                    || uri.getUserInfo() != null || uri.getFragment() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !"/videoplayback".equals(uri.getPath()) || uri.getRawQuery() == null) return 0;
            long expiry = 0;
            for (String pair : uri.getRawQuery().split("&")) {
                String[] kv = pair.split("=", 2);
                String key = URLDecoder.decode(kv[0], "UTF-8");
                // This subset never returns an untransformed challenge or a token-gated URL.
                if (key.equals("n") || key.equals("s") || key.equals("pot")) return 0;
                if (key.equals("expire")) {
                    if (expiry != 0 || kv.length != 2) return 0;
                    long seconds = Long.parseLong(URLDecoder.decode(kv[1], "UTF-8"));
                    if (seconds <= 0 || seconds > Long.MAX_VALUE / 1000) return 0;
                    expiry = seconds * 1000;
                }
            }
            return expiry;
        } catch (Exception ignored) { return 0; }
    }

    private static boolean hasProtection(JSONObject object, String key) {
        Object value = object.opt(key);
        if (value == null || value == JSONObject.NULL) return false;
        if (value instanceof JSONArray) return ((JSONArray) value).length() > 0;
        return true;
    }

    private static boolean safeText(String value) {
        return value != null && !value.trim().isEmpty() && !value.contains("|||")
                && value.indexOf('\n') < 0 && value.indexOf('\r') < 0;
    }
}
