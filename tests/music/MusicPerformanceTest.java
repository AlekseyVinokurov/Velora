package soundgram.music;

import android.net.Uri;
import androidx.media3.datasource.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

/** Deterministic timings and controlled HTTP fixtures. No device performance assertions. */
public final class MusicPerformanceTest {
    private static int checks;
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
    private static String report() throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();
        MusicDiagnostics.export(result::complete);
        String text = result.get(5, TimeUnit.SECONDS);
        if (text == null) throw new AssertionError("Diagnostic export failed");
        return text;
    }
    private static void clear() throws Exception {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        MusicDiagnostics.clear(result::complete);
        check(result.get(5, TimeUnit.SECONDS), "diagnostic cleanup");
    }
    private static int count(String text, String event) { return text.split(event, -1).length - 1; }
    private static JSONObject song(String id, String title, String artist) {
        JSONArray columns = new JSONArray();
        for (String value : List.of(title, artist)) columns.put(new JSONObject().put("musicResponsiveListItemFlexColumnRenderer",
                new JSONObject().put("text", new JSONObject().put("runs", new JSONArray().put(new JSONObject().put("text", value))))));
        return new JSONObject().put("musicResponsiveListItemRenderer", new JSONObject()
                .put("playlistItemData", new JSONObject().put("videoId", id)).put("flexColumns", columns));
    }
    private static void startupTiming(File log) throws Exception {
        check(!MusicDiagnostics.enabled(), "diagnostics disabled by default");
        MusicDiagnostics.configure(log, false);
        MusicDiagnostics.record(MusicDiagnostics.Event.STARTUP, 0, 0);
        check(!report().contains(" STARTUP ") && !log.exists(), "disabled diagnostics never creates a log");
        MusicDiagnostics.configure(log, true);
        AtomicLong clock = new AtomicLong(100);
        MusicDiagnostics.Playback playback = new MusicDiagnostics.Playback(clock::get);
        clock.set(130); playback.buffering(true);
        clock.set(140); playback.connecting();
        clock.set(200); playback.connected();
        clock.set(240); playback.bytes(0); playback.bytes(-1); playback.bytes(32); playback.bytes(32);
        clock.set(300); playback.buffering(false); playback.advancing(); playback.advancing();
        playback.format("audio/mp4a-latm", 128000, MusicAudioQuality.Mode.MAXIMUM.ordinal());
        playback.format("https://user:password@example.test/audio?sig=secret&account=123", -1, 0);
        clock.set(400); playback.buffering(true);
        clock.set(450); playback.stop(); playback.stop(); playback.advancing(); playback.bytes(32);
        String text = report();
        check(text.contains("CONNECTION_RESPONSE_MS provider=OTHER id=") && text.contains("value=60 detail=0"), "connection timing");
        check(count(text, " FIRST_BYTES_MS ") == 1 && text.contains("value=140 detail=0"), "first bytes measured once");
        check(count(text, " FIRST_PLAYBACK_MS ") == 1 && text.contains("value=200 detail=0"), "selection to first playout");
        check(text.contains("value=170 detail=0") && text.contains("value=50 detail=1"), "initial and recovery buffering");
        check(count(text, " STOP ") == 1, "stop is idempotent");
        check(text.contains("value=128000 detail=21"), "actual codec bitrate and quality");
        for (String secret : List.of("password", "example.test", "sig=", "account=", "secret", "https://"))
            check(!text.contains(secret), "free text cannot enter diagnostics: " + secret);
        clear(); playback.format("audio/opus", 96000, 0);
        check(!report().contains(" FORMAT "), "cleanup invalidates an existing playback trace");
        AtomicInteger closes = new AtomicInteger();
        DataSpec spec = new DataSpec.Builder().setUri("https://private.test/song?token=secret").setPosition(128).setLength(256)
                .setHttpRequestHeaders(Map.of("Authorization", "Bearer private")).build();
        AtomicReference<IOException> failure = new AtomicReference<>();
        DataSource upstream = new DataSource() {
            public void addTransferListener(TransferListener listener) {}
            public long open(DataSpec actual) throws IOException { if (failure.get() != null) throw failure.get(); if (actual != spec) throw new AssertionError("Request mutated"); return 256; }
            public int read(byte[] bytes, int offset, int length) throws IOException { if (failure.get() != null) throw failure.get(); return Math.min(32, length); }
            public Uri getUri() { return spec.uri; }
            public void close() { closes.incrementAndGet(); }
        };
        MusicPlaybackDataSource source = new MusicPlaybackDataSource(upstream, new MusicDiagnostics.Playback(clock::get));
        check(source.open(spec) == 256 && source.read(new byte[64], 0, 64) == 32, "instrumented source preserves requests and bytes");
        source.close(); check(closes.get() == 1 && source.getUri() == spec.uri, "instrumented source delegates lifecycle");
        failure.set(new java.net.SocketTimeoutException("https://private.test/?token=secret"));
        try { source.open(spec); throw new AssertionError("Expected timeout"); }
        catch (IOException error) { check(error == failure.get(), "instrumentation preserves original open failure"); }
        failure.set(new InterruptedIOException("Bearer private"));
        try { source.read(new byte[64], 0, 64); throw new AssertionError("Expected cancellation"); }
        catch (IOException error) { check(error == failure.get(), "instrumentation preserves read cancellation"); }
        text = report();
        check(text.contains(" AUDIO_FAILURE ") && text.contains("value=1 detail=0") && text.contains("value=4 detail=0"),
                "audio failures use fixed categories");
        check(!text.contains("Authorization") && !text.contains("Bearer") && !text.contains("token=") && !text.contains("private.test"), "request secrets are absent");
    }
    private static void boundedLog(File log) throws Exception {
        clear();
        for (int batch = 0; batch < 20; batch++) {
            for (int i = 0; i < 80; i++) MusicDiagnostics.record(MusicDiagnostics.Event.CACHE_SIZE, i, batch);
            report();
        }
        check(log.length() <= MusicDiagnostics.MAX_BYTES, "file rotation is bounded");
        check(!report().contains("\nCACHE_SIZE"), "rotation retains complete lines");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1), done = new CountDownLatch(1);
        MusicDiagnostics.export(text -> {
            entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("writer gate"); }
            catch (InterruptedException e) { throw new AssertionError(e); }
            finally { done.countDown(); }
        });
        check(entered.await(3, TimeUnit.SECONDS), "writer blocked for queue bound test");
        for (int i = 0; i < 500; i++) MusicDiagnostics.record(MusicDiagnostics.Event.CACHE_HIT, i, 0);
        AtomicReference<Boolean> rejected = new AtomicReference<>();
        MusicDiagnostics.clear(rejected::set);
        check(Boolean.FALSE.equals(rejected.get()), "queue overflow reports cleanup failure without blocking caller");
        release.countDown(); check(done.await(3, TimeUnit.SECONDS), "writer released");
        String text = report();
        check(!text.contains("dropped=0"), "queue overflow counted");
        check(!text.contains(" CACHE_HIT "), "cleanup generation suppresses queued old events");
        clear(); check(!report().contains(" CACHE_SIZE "), "manual cleanup removes stored events");
        CompletableFuture<Boolean> disabled = new CompletableFuture<>();
        MusicDiagnostics.setEnabled(false, disabled::complete);
        check(disabled.get(3, TimeUnit.SECONDS) && !log.exists(), "disable clears events");
    }
    private static void providers() throws Exception {
        String host = "music.youtube.com";
        MusicNetworkState.response("unknown.example", 429, MusicNetworkState.epoch());
        check(MusicNetworkState.isAvailable("unrelated.example"), "unknown hosts do not share a provider cooldown");
        MusicNetworkState.update("performance-route", true);
        long epoch = MusicNetworkState.epoch();
        MusicNetworkState.response(host, 429, epoch);
        check(!MusicNetworkState.isAvailable(host), "single rate limit prevents repeated provider attempts");
        check(MusicNetworkState.isAvailable("api.audius.co"), "cooldown isolated by provider");
        MusicNetworkState.update("performance-vpn-route", true);
        check(MusicNetworkState.isAvailable(host), "route transition invalidates cooldown");
        MusicNetworkState.response(host, 503, epoch);
        check(MusicNetworkState.isAvailable(host), "late failure cannot poison new route");
        MusicNetworkState.response(host, 503, MusicNetworkState.epoch());
        check(!MusicNetworkState.isAvailable(host), "single unavailable response enables cooldown");
        MusicNetworkState.update("performance-proxy-route", true);
        MusicNetworkState.failure(host, new InterruptedIOException(), MusicNetworkState.epoch());
        check(MusicNetworkState.isAvailable(host), "cancellation never enables cooldown");
        MusicNetworkHelper.youtubeCode = 200; MusicNetworkHelper.routeByHost = true;
        MusicNetworkHelper.searchBody = new JSONObject().put("contents", new JSONArray().put(song("abcdefghijk", "Other", "Wrong"))
                .put(song("otherid1234", "Different", "Artist"))).toString();
        YouTubeMusicClient.clearCache();
        int before = MusicNetworkHelper.youtubeCalls;
        check(YouTubeMusicClient.searchMatch("Artist", "Song", 200) == null, "unrelated candidates rejected");
        check(MusicNetworkHelper.youtubeCalls == before + 1, "unrelated search performs zero player requests");
        MusicNetworkHelper.searchBody = new JSONObject().put("contents", new JSONArray().put(song("abcdefghijk", "Song", "Artist"))
                .put(song("otherid1234", "Song", "Other"))).toString();
        long now = System.currentTimeMillis();
        MusicNetworkHelper.playerBody = new JSONObject().put("playabilityStatus", new JSONObject().put("status", "OK"))
                .put("videoDetails", new JSONObject().put("videoId", "abcdefghijk").put("title", "Song").put("author", "Artist").put("lengthSeconds", "200"))
                .put("streamingData", new JSONObject().put("expiresInSeconds", "3600").put("adaptiveFormats", new JSONArray().put(new JSONObject()
                        .put("itag", 140).put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"").put("bitrate", 128000)
                        .put("contentLength", "3000000").put("approxDurationMs", "200000")
                        .put("url", "https://r1.example.googlevideo.com/videoplayback?expire=" + (now / 1000 + 3600) + "&sig=private")))).toString();
        before = MusicNetworkHelper.youtubeCalls;
        check(YouTubeMusicClient.searchMatch("Artist", "Song", 200) != null, "unknown catalog duration is verified against descriptor");
        check(MusicNetworkHelper.youtubeCalls == before + 2, "one search and only matching player request");
        check(YouTubeMusicClient.isPrepared("abcdefghijk"), "prepared descriptor reused");
        JSONObject wrongDuration = song("abcdefghijk", "Song", "Artist");
        wrongDuration.getJSONObject("musicResponsiveListItemRenderer").put("fixedColumns", new JSONArray().put(new JSONObject()
                .put("musicResponsiveListItemFixedColumnRenderer", new JSONObject().put("text", new JSONObject()
                        .put("runs", new JSONArray().put(new JSONObject().put("text", "9:00")))))));
        MusicNetworkHelper.searchBody = new JSONObject().put("contents", new JSONArray().put(wrongDuration)).toString();
        before = MusicNetworkHelper.youtubeCalls;
        check(YouTubeMusicClient.searchMatch("Artist", "Song", 200) == null && MusicNetworkHelper.youtubeCalls == before + 1,
                "known incompatible duration performs no player request");
        MusicNetworkState.update("performance-new-mobile", true);
        check(!YouTubeMusicClient.isPrepared("abcdefghijk"), "prepared descriptor invalidated by route");
        Thread.currentThread().interrupt(); before = MusicNetworkHelper.youtubeCalls;
        check(YouTubeMusicClient.searchMatch("Artist", "Song", 200) == null && MusicNetworkHelper.youtubeCalls == before, "cancelled lookup performs no requests");
        Thread.interrupted();
    }
    private static void cancelledResolution() throws Exception {
        MusicDiagnostics.configure(new File(System.getProperty("velora.music.fixture"), "music-performance.log"), true);
        CountDownLatch entered = new CountDownLatch(1), cancelled = new CountDownLatch(1);
        AtomicInteger deliveries = new AtomicInteger();
        MusicResolutionSession session = new MusicResolutionSession((request, flag) -> {
            entered.countDown();
            try { new CountDownLatch(1).await(); } catch (InterruptedException e) { cancelled.countDown(); Thread.currentThread().interrupt(); }
            return null;
        }, 1000);
        session.resolve(new MusicResolutionSession.Request("Private artist", "Private title", 200, "https://secret.test/?token=secret", Set.of(), false), result -> deliveries.incrementAndGet());
        check(entered.await(3, TimeUnit.SECONDS), "resolution started"); session.cancel();
        check(cancelled.await(3, TimeUnit.SECONDS), "resolution interrupted");
        String text = report();
        check(text.contains(" RESOLUTION_CANCEL ") && !text.contains("Private") && !text.contains("secret"), "resolution cancellation recorded without request data");
        check(deliveries.get() == 0, "cancelled request cannot deliver");
    }
    public static void main(String[] args) throws Exception {
        File log = new File(System.getProperty("velora.music.fixture"), "music-performance.log");
        startupTiming(log); boundedLog(log); providers(); cancelledResolution();
        CompletableFuture<Boolean> done = new CompletableFuture<>(); MusicDiagnostics.setEnabled(false, done::complete); done.get(3, TimeUnit.SECONDS);
        System.out.println("Music performance/diagnostics checks: " + checks + " PASS");
        System.exit(0);
    }
}
