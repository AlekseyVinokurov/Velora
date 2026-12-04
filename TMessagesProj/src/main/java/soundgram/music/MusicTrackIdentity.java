package soundgram.music;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Provider identity takes precedence over names; versions and signed URL queries stay distinct. */
public final class MusicTrackIdentity {
    private MusicTrackIdentity() {}

    public static String key(MusicWebSearcher.WebTrack track) {
        if (track == null) return null;
        String id = YouTubeMusicClient.videoId(track.downloadUrl);
        if (id != null) return "youtube:" + id;
        if (track.downloadUrl != null && !track.downloadUrl.isEmpty()) {
            try {
                URI uri = new URI(track.downloadUrl);
                if (uri.getHost() != null && ("http".equalsIgnoreCase(uri.getScheme())
                        || "https".equalsIgnoreCase(uri.getScheme()))) {
                    return uri.getScheme().toLowerCase(Locale.ROOT) + "://"
                            + uri.getRawAuthority().toLowerCase(Locale.ROOT) + uri.getRawPath()
                            + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
                }
            } catch (java.net.URISyntaxException ignored) {
                return null;
            }
        }
        return track.catalogId == null || track.catalogId.isEmpty() ? null : track.catalogId;
    }

    public static ArrayList<MusicWebSearcher.WebTrack> unique(List<MusicWebSearcher.WebTrack> tracks) {
        ArrayList<MusicWebSearcher.WebTrack> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (tracks == null) return result;
        for (MusicWebSearcher.WebTrack track : tracks) {
            if (track == null) continue;
            String key = key(track);
            // Missing identity is insufficient evidence to discard a catalog entry.
            if (key == null || seen.add(key)) result.add(track);
        }
        return result;
    }

    public static boolean matchesPrepared(String reference, String artist, String title, int duration,
                                          MusicWebSearcher.WebTrack candidate) {
        if (candidate == null) return false;
        if (reference != null && !reference.isEmpty()) return reference.equals(candidate.downloadUrl);
        return MusicSourceResolver.matches(artist, title, duration, candidate.artist, candidate.title,
                ChannelMusicFragment.parseDuration(candidate.duration));
    }

    public static long messageId(MusicWebSearcher.WebTrack track) {
        String key = key(track);
        if (key == null) key = track.artist + "\n" + track.title + "\n" + track.duration;
        long id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        return id == Long.MIN_VALUE ? -1 : -Math.max(1, Math.abs(id));
    }
}
