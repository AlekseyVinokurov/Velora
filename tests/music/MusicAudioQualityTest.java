package soundgram.music;

import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.UserConfig;

/** Real selection, representation pinning, adaptive recovery, and persisted settings across JVMs. */
public final class MusicAudioQualityTest {
    static final String ID = "quality1234";
    static int checks;
    static void check(boolean ok, String why) { checks++; if (!ok) throw new AssertionError(why); }
    static MusicAudioQuality.Representation audio(MusicAudioQuality.Codec codec, int bitrate) {
        return new MusicAudioQuality.Representation(codec, bitrate, 48000, 2, 2);
    }
    static JSONObject format(long now, int itag, int bitrate, String mime) {
        return new JSONObject().put("itag", itag).put("bitrate", bitrate).put("mimeType", mime)
                .put("audioSampleRate", "48000").put("audioChannels", 2).put("audioQuality", "AUDIO_QUALITY_MEDIUM")
                .put("contentLength", "3000000").put("approxDurationMs", "200000")
                .put("url", "https://r.example.googlevideo.com/videoplayback?expire=" + (now / 1000 + 3600) + "&itag=" + itag);
    }
    static String player(long now) {
        return new JSONObject().put("playabilityStatus", new JSONObject().put("status", "OK"))
                .put("videoDetails", new JSONObject().put("videoId", ID).put("title", "Song").put("author", "Artist").put("lengthSeconds", "200"))
                .put("streamingData", new JSONObject().put("expiresInSeconds", "3600").put("adaptiveFormats", new JSONArray()
                        .put(format(now, 139, 64000, "audio/mp4; codecs=\"mp4a.40.2\""))
                        .put(format(now, 140, 128000, "audio/mp4; codecs=\"mp4a.40.2\""))
                        .put(format(now, 251, 112000, "audio/webm; codecs=\"opus\"")))).toString();
    }
    public static void main(String[] args) throws Exception {
        SoundGramConfig.load();
        if (args.length > 0) {
            check(MusicAudioQuality.mode() == MusicAudioQuality.Mode.DATA_SAVER, "new JVM restores persisted quality mode");
            check(SoundGramConfig.crossfadeDurationSec == 4, "quality preference preserves existing playback settings");
        } else {
            check(MusicAudioQuality.mode() == MusicAudioQuality.Mode.AUTO, "new installation defaults to Auto");
            selection(); adaptation(); representations(); buffering(); persistence();
        }
        System.out.println("Music audio quality checks: " + checks + " PASS" + (args.length > 0 ? " (restore)" : ""));
    }
    static void selection() {
        List<MusicAudioQuality.Representation> formats = List.of(audio(MusicAudioQuality.Codec.AAC, 128000), audio(MusicAudioQuality.Codec.OPUS, 112000));
        check(MusicAudioQuality.select(formats, MusicAudioQuality.Mode.MAXIMUM, Long.MAX_VALUE) == 1, "codec efficiency participates in quality ordering");
        check(MusicAudioQuality.select(formats, MusicAudioQuality.Mode.DATA_SAVER, Long.MAX_VALUE) == 1, "saver selects lower original bitrate");
        check(MusicAudioQuality.select(formats, MusicAudioQuality.Mode.AUTO, 100000) == 1, "limited budget still permits a playable original representation");
        check(MusicAudioQuality.select(List.of(formats.get(0)), MusicAudioQuality.Mode.DATA_SAVER, 1) == 0, "single-representation source remains usable");
        check(MusicAudioQuality.select(List.of(), MusicAudioQuality.Mode.AUTO, 1) == -1, "empty provider formats do not recurse or invent a stream");
        check(MusicAudioQuality.select(List.of(audio(MusicAudioQuality.Codec.AAC, 256000), audio(MusicAudioQuality.Codec.OPUS, 160000)),
                MusicAudioQuality.Mode.MAXIMUM, 64000) == 0, "Maximum ignores adaptive bandwidth limits");
        check(MusicAudioQuality.select(List.of(new MusicAudioQuality.Representation(MusicAudioQuality.Codec.AAC, 128000, 48000, 2, 3),
                audio(MusicAudioQuality.Codec.OPUS, 160000)), MusicAudioQuality.Mode.MAXIMUM, Long.MAX_VALUE) == 0,
                "provider quality tier takes precedence over heuristic codec ordering");
        check(MusicAudioQuality.select(List.of(formats.get(0), new MusicAudioQuality.Representation(
                MusicAudioQuality.Codec.OPUS, 0, 0, 0, 3)), MusicAudioQuality.Mode.MAXIMUM, 1) == 1,
                "Maximum can honor a provider high-quality tier without inventing its missing bitrate");
        check(MusicAudioQuality.select(List.of(audio(MusicAudioQuality.Codec.AAC, 128000), audio(MusicAudioQuality.Codec.OPUS, 0)),
                MusicAudioQuality.Mode.AUTO, 64000) == 0, "unknown bitrate does not masquerade as a low-bandwidth representation");
        check(MusicAudioQuality.describe("audio/opus", 112000, 48000, "kbps").equals("Opus · 112 kbps · 48.0 kHz"), "quality label uses supplied metadata");
        check(MusicAudioQuality.describe("audio/mpeg", -1, -1, "kbps").equals("MP3"), "unknown bitrate and sample rate stay unknown");
        check(MusicAudioQuality.describe(null, 320000, 96000, "kbps").isEmpty(), "unknown codec does not become an invented quality label");
    }
    static void adaptation() {
        AtomicLong clock = new AtomicLong(1000);
        MusicAudioQuality.Adaptation state = new MusicAudioQuality.Adaptation(clock::get);
        check(state.budget() == Long.MAX_VALUE, "Auto starts with high-quality preference before measurements");
        state.sample(40000, 2000);check(state.budget() == Long.MAX_VALUE, "one sample does not downgrade quality");
        state.sample(40000, 2000);long low = state.budget();
        check(low == 104000, "measured throughput receives a safety margin");
        for (int i = 0; i < 10; i++) state.sample(400000, 1000);
        check(state.budget() == low, "short fast burst cannot immediately upgrade quality");
        clock.addAndGet(91000);state.sample(400000, 1000);
        check(state.budget() > low, "sustained healthy samples permit a delayed upgrade");
        state.instability();state.instability();
        check(state.budget() <= 96000, "repeated buffering or failures reduce Auto budget");
        for (int i = 0; i < 5; i++) state.sample(800000, 1000);
        check(state.budget() <= 96000, "instability hold prevents quality oscillation");
        clock.addAndGet(91000);state.sample(800000, 1000);
        check(state.budget() > 96000, "quality can recover after hysteresis expires");
        MusicNetworkState.update("quality-route", true);long old = MusicNetworkState.epoch();
        MusicNetworkState.update("quality-route-next", true);
        MusicAudioQuality.instability(old);MusicAudioQuality.instability(old);
        check(MusicAudioQuality.budget() == Long.MAX_VALUE, "old-route failures do not degrade the new route");
    }
    static void representations() throws Exception {
        long now = System.currentTimeMillis();
        AtomicInteger calls = new AtomicInteger();
        YouTubeMusicClient.Cache cache = new YouTubeMusicClient.Cache(id -> {calls.incrementAndGet();return player(now);}, () -> now);
        MusicAudioQuality.setMode(MusicAudioQuality.Mode.MAXIMUM);
        YouTubeMusicClient.Stream high = cache.resolve(ID);
        check(high.itag == 251 && high.audio.bitrate == 112000 && high.audio.sampleRate == 48000, "actual Opus metadata survives parsing");
        MusicAudioQuality.setMode(MusicAudioQuality.Mode.DATA_SAVER);
        check(cache.resolve(ID).itag == 139 && calls.get() == 1, "mode changes choose cached original formats without another request");
        check(cache.resolve(ID, high).itag == high.itag, "open recording remains pinned after a preference change");
        androidx.media3.datasource.DataSpec bytes = new androidx.media3.datasource.DataSpec.Builder()
                .setUri(YouTubeMusicClient.reference(ID)).setPosition(4096).build();
        boolean rejected = false;
        try { YouTubeMusicDataSource.resolveRequest(bytes, cache.resolve(ID), high); } catch (java.io.IOException expected) { rejected = true; }
        check(rejected, "quality changes cannot apply offsets from a different encoded stream");
        JSONObject unknown = new JSONObject(player(now));
        unknown.getJSONObject("streamingData").put("adaptiveFormats", new JSONArray().put(format(now, 140, 0, "audio/mp4; codecs=\"mp4a.40.2\"")));
        check(YouTubeMusicClient.parsePlayer(unknown.toString(), ID, now).audio.bitrate == 0, "missing bitrate is not estimated or fabricated");
    }
    static void buffering() throws Exception {
        MusicNetworkState.update("buffering-quality-route", true);MusicAudioQuality.setMode(MusicAudioQuality.Mode.AUTO);
        MusicNetworkHelper.playerBody = player(System.currentTimeMillis());MusicNetworkHelper.youtubeCode = 200;
        YouTubeMusicClient.Stream current = YouTubeMusicClient.resolve(ID);
        MediaResolutionHarness media = new MediaResolutionHarness((r,c) -> new MusicWebSearcher.WebTrack("Song", "Artist", r.reference, "3:20", ""));
        org.telegram.messenger.MessageObject message = ChannelMusicFragment.createCatalogMessage(0,
                new MusicWebSearcher.WebTrack("Song", "Artist", YouTubeMusicClient.reference(ID), "3:20", ""));
        media.playingMessageObject = message;message.audioProgress = .4f;
        media.audioPlayer = new MediaResolutionHarness.VideoPlayer();media.audioPlayer.stream = current;media.audioPlayer.state = 2;
        media.musicPlaybackNetworkEpoch = MusicNetworkState.epoch();media.played = new CountDownLatch(1);
        media.isStreamingCurrentAudio = false;
        media.updateMusicBuffering(media.audioPlayer, message, true, 2);
        check(media.musicQualityRecovery == null, "local playback buffering cannot trigger network quality adaptation");
        media.isStreamingCurrentAudio = true;
        media.updateMusicBuffering(media.audioPlayer, message, true, 2);AndroidUtilities.drainDelayed();
        check(media.played.await(2, TimeUnit.SECONDS), "sustained buffering reuses bounded M04 recovery");
        check(media.started == message && Math.abs(message.audioProgress - .4f) < .001, "adaptive recovery preserves recording and time position");
        check(YouTubeMusicClient.resolve(ID).itag == 139, "reopened Auto recording can select a lower original representation");
        check(media.musicRecoveryAttempts == 1 && media.historyEnds == 0, "adaptive recovery shares the existing limit without fake listening events");
        media.audioPlayer.stream = current;media.started = null;media.isPaused = false;
        media.updateMusicBuffering(media.audioPlayer, message, true, 2);UserConfig.userId = 202;AndroidUtilities.drainDelayed();
        check(media.started == null, "late quality recovery cannot cross accounts");UserConfig.userId = 101;
        media.audioPlayer.format = new androidx.media3.common.Format();
        media.audioPlayer.format.sampleMimeType = "audio/mpeg";
        check(media.getMusicPlaybackQuality().equals("MP3"), "different decoder codec cannot inherit YouTube bitrate metadata");
        media.audioPlayer.format.sampleMimeType = "audio/opus";media.audioPlayer.format.sampleRate = 48000;
        check(media.getMusicPlaybackQuality().contains("112"), "actual selected stream can supply missing decoder bitrate");
        media.cancelMusicResolution();
    }
    static void persistence() {
        SoundGramConfig.setAudioQualityMode(MusicAudioQuality.Mode.MAXIMUM);MusicAudioQuality.setMode(MusicAudioQuality.Mode.AUTO);SoundGramConfig.load();
        check(MusicAudioQuality.mode() == MusicAudioQuality.Mode.MAXIMUM, "existing preference storage restores selected mode");
        ApplicationLoader.applicationContext.getSharedPreferences(SoundGramConfig.KEY, 0).edit().putInt("audio_quality_mode", 999).apply();SoundGramConfig.load();
        check(MusicAudioQuality.mode() == MusicAudioQuality.Mode.AUTO, "invalid stored mode safely defaults to Auto");
        SoundGramConfig.setAudioQualityMode(MusicAudioQuality.Mode.DATA_SAVER);SoundGramConfig.crossfadeDurationSec = 4;SoundGramConfig.save();
    }
}
