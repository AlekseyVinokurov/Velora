package soundgram.music;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** Small pre-playback extension point; never edits stored tracks or running playback. */
public final class MusicSourceResolver {
    interface Source {
        MusicWebSearcher.WebTrack find();
    }

    private MusicSourceResolver() {}

    /** Strict, bounded source fallback for user-selected catalog tracks. Wave recovery uses the same bounded path. */
    static MusicWebSearcher.WebTrack resolveRequest(MusicResolutionSession.Request request,
                                                   java.util.function.BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) return null;
        if (request.retryReference && request.reference != null
                && !YouTubeMusicClient.isReference(request.reference)
                && (request.reference.startsWith("https://") || request.reference.startsWith("http://"))) {
            return new MusicWebSearcher.WebTrack(request.title, request.artist, request.reference,
                    String.format(Locale.US, "%d:%02d", request.duration / 60, request.duration % 60), "");
        }
        if (YouTubeMusicClient.isReference(request.reference) && !request.excluded.contains(request.reference)) {
            long started = MusicDiagnostics.now();
            MusicDiagnostics.record(MusicDiagnostics.Event.PROVIDER_ATTEMPT, MusicDiagnostics.Provider.YOUTUBE, 0, -1, 0);
            if (request.refreshYouTube) YouTubeMusicClient.invalidate(request.reference);
            MusicWebSearcher.WebTrack direct = resolveYouTubeCandidate(new soundgram.music.wave.InnerTubeClient.RawTrack(
                    YouTubeMusicClient.videoId(request.reference), request.title, request.artist, request.duration));
            MusicDiagnostics.record(MusicDiagnostics.Event.PROVIDER_RESULT, MusicDiagnostics.Provider.YOUTUBE, 0,
                    MusicDiagnostics.now() - started, direct == null ? 0 : 1);
            if (direct != null && !cancelled.getAsBoolean()) return direct;
        }
        if (request.duration <= 0 || normalize(request.artist).isEmpty() || normalize(request.title).isEmpty()) return null;
        Source[] sources = {
                () -> MusicWebSearcher.searchTrackStrict(request.artist, request.title, request.duration),
                () -> resolveAudius(request.artist, request.title, request.duration),
                () -> resolveYouTubeMatch(request.artist, request.title, request.duration)
        };
        for (int i = 0; i < sources.length; i++) {
            if (cancelled.getAsBoolean()) return null;
            // A failed upload must not select itself again through a different catalog query.
            final int source = i;
            boolean excludedSource = request.excluded.stream().anyMatch(url -> source == 1 ? AudiusClient.isStreamUrl(url)
                    : source == 2 ? YouTubeMusicClient.isReference(url)
                    : !AudiusClient.isStreamUrl(url) && !YouTubeMusicClient.isReference(url));
            if (excludedSource) continue;
            MusicDiagnostics.Provider provider = i == 0 ? MusicDiagnostics.Provider.HITMOS
                    : i == 1 ? MusicDiagnostics.Provider.AUDIUS : MusicDiagnostics.Provider.YOUTUBE;
            long started = MusicDiagnostics.now();
            MusicDiagnostics.record(MusicDiagnostics.Event.PROVIDER_ATTEMPT, provider, 0, i, 0);
            try {
                MusicWebSearcher.WebTrack track = sources[i].find();
                MusicDiagnostics.record(MusicDiagnostics.Event.PROVIDER_RESULT, provider, 0,
                        MusicDiagnostics.now() - started, track == null ? 0 : 1);
                if (!cancelled.getAsBoolean() && track != null && track.downloadUrl != null
                        && !track.downloadUrl.isEmpty() && !request.excluded.contains(track.downloadUrl)
                        && matches(request.artist, request.title, request.duration, track.artist, track.title,
                                ChannelMusicFragment.parseDuration(track.duration))) return track;
            } catch (RuntimeException e) {
                org.telegram.messenger.FileLog.e("Music source resolution failed: " + e.getClass().getSimpleName());
            }
        }
        return null;
    }

    public static MusicWebSearcher.WebTrack resolve(String artist, String title, int duration) {
        return choose(() -> {
            MusicWebSearcher.WebTrack track = MusicWebSearcher.searchTrackStrict(artist, title, duration);
            if (track == null || track.downloadUrl == null || track.downloadUrl.isEmpty()) {
                track = MusicWebSearcher.resolveHitmosSync(title, artist);
            }
            return track;
        }, () -> choose(() -> resolveAudius(artist, title, duration),
                () -> resolveYouTubeMatch(artist, title, duration)));
    }

    /** For an existing InnerTube candidate the video ID identifies the recording; no fuzzy substitution. */
    public static MusicWebSearcher.WebTrack resolveYouTubeCandidate(soundgram.music.wave.InnerTubeClient.RawTrack candidate) {
        return YouTubeMusicClient.candidate(candidate);
    }

    private static MusicWebSearcher.WebTrack resolveYouTubeMatch(String artist, String title, int duration) {
        if (duration <= 0 || normalize(artist).isEmpty() || normalize(title).isEmpty()) return null;
        return YouTubeMusicClient.searchMatch(artist, title, duration);
    }

    /** M1/M2 stream-only sources must never enter legacy offline/export or name-based matching paths. */
    public static boolean isStreamingOnlyUrl(String value) {
        return AudiusClient.isStreamUrl(value) || YouTubeMusicClient.isReference(value);
    }

    /** Match original metadata, never stripped version/featured-artist qualifiers. */
    public static MusicWebSearcher.WebTrack resolveAudius(String artist, String title, int duration) {
        if (duration <= 0 || normalize(artist).isEmpty() || normalize(title).isEmpty()) return null;
        List<AudiusClient.Track> candidates = AudiusClient.search(artist + " " + title, 1);
        return findMatch(artist, title, duration, candidates);
    }

    static MusicWebSearcher.WebTrack findMatch(String artist, String title, int duration,
                                              List<AudiusClient.Track> candidates) {
        AudiusClient.Track match = null;
        for (AudiusClient.Track candidate : candidates) {
            if (!matches(artist, title, duration, candidate.artist, candidate.title, candidate.duration)) continue;
            if (match != null) return null;
            match = candidate;
        }
        return match == null ? null : toWebTrack(match);
    }

    static MusicWebSearcher.WebTrack choose(Source primary, Source fallback) {
        MusicWebSearcher.WebTrack track = null;
        try { track = primary.find(); } catch (Exception ignored) {}
        if (track != null && track.downloadUrl != null && !track.downloadUrl.isEmpty()) return track;
        try { return fallback.find(); } catch (Exception ignored) { return null; }
    }

    static MusicWebSearcher.WebTrack toWebTrack(AudiusClient.Track track) {
        MusicWebSearcher.WebTrack result = new MusicWebSearcher.WebTrack(track.title, track.artist,
                track.streamUrl, String.format(Locale.US, "%d:%02d", track.duration / 60,
                track.duration % 60), track.artwork);
        // The legacy constructor URL-decodes metadata; Audius JSON is already decoded.
        result.title = track.title;
        result.artist = track.artist;
        return result;
    }

    static boolean matches(String artist, String title, int duration,
                           String otherArtist, String otherTitle, int otherDuration) {
        String normalizedArtist = normalize(artist), normalizedTitle = normalize(title);
        return !normalizedArtist.isEmpty() && !normalizedTitle.isEmpty()
                && normalizedArtist.equals(normalize(otherArtist))
                && normalizedTitle.equals(normalize(otherTitle))
                && duration > 0 && otherDuration > 0
                && Math.abs((long) duration - otherDuration) <= Math.min(3, Math.max(1, duration / 100));
    }

    private static String normalize(String value) {
        // Preserve version qualifiers, punctuation, accents and featured artists.
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFC)
                .trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
