package soundgram.music;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Opt-in numeric diagnostics. Free text, endpoints and track/account identities have no input API. */
public final class MusicDiagnostics {
    public enum Provider { HITMOS, DEEZER, YOUTUBE, AUDIUS, COFFEE, DUCKS, OTHER }
    public enum Event {
        NETWORK, ROUTE, PROVIDER_SELECTED, PROVIDER_ATTEMPT, PROVIDER_RESULT, HTTP_STATUS, TRANSPORT_FAILURE, COOLDOWN, COOLDOWN_SKIP,
        CATALOG_MS, CATALOG_LOOKUP_MS, RESOLUTION_MS, RESOLUTION_CANCEL, RESOLUTION_TIMEOUT, RECOVERY,
        WAVE_CANDIDATES_MS, WAVE_FIRST_READY_MS, STARTUP, CONNECTION_RESPONSE_MS, FIRST_BYTES_MS, FIRST_PLAYBACK_MS, BUFFER_MS, FORMAT, AUDIO_FAILURE, STOP,
        CACHE_HIT, CACHE_MISS, CACHE_SIZE, CACHE_EVICT, PREPARE, PREPARE_CANCEL, PREPARE_DONE
    }
    public static final int MAX_BYTES = 64 * 1024;
    private static final AtomicLong ids = new AtomicLong(), dropped = new AtomicLong();
    private static final ThreadPoolExecutor writer = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(128), task -> {
                Thread thread = new Thread(task, "music-diagnostics"); thread.setDaemon(true); return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    private static volatile boolean enabled;
    private static volatile long generation;
    private static volatile File file;
    static { writer.allowCoreThreadTimeOut(true); }
    private MusicDiagnostics() {}

    public static boolean enabled() { return enabled; }
    public static long now() { return System.nanoTime() / 1_000_000; }

    /** Configure once at application startup. No filesystem work runs on the caller. */
    public static synchronized void configure(File destination, boolean value) {
        if (destination.equals(file) && enabled == value) return;
        file = destination; generation++; enabled = value;
    }

    public static synchronized void setEnabled(boolean value, Consumer<Boolean> complete) {
        enabled = value;
        clear(complete);
    }

    public static synchronized void clear(Consumer<Boolean> complete) {
        generation++;
        File target = file;
        submit(() -> {
            boolean success;
            try { success = target == null || !target.exists() || target.delete(); }
            catch (RuntimeException error) { success = false; }
            complete.accept(success);
        }, complete);
    }

    private static void submit(Runnable task, Consumer<Boolean> rejected) {
        try { writer.execute(task); }
        catch (RejectedExecutionException e) { dropped.incrementAndGet(); rejected.accept(false); }
    }

    public static void record(Event event, Provider provider, long id, long value, long detail) {
        enqueue(event, provider, id, value, detail, generation);
    }

    private static void enqueue(Event event, Provider provider, long id, long value, long detail, long expected) {
        if (!enabled || expected != generation || event == null || provider == null) return;
        long monotonic = now(), utc = System.currentTimeMillis();
        submit(() -> {
            File target = file;
            if (!enabled || expected != generation || target == null) return;
            String line = utc + " t=" + monotonic + " " + event + " provider=" + provider
                    + " id=" + Math.max(0, id) + " value=" + value + " detail=" + detail + "\n";
            try { append(target, line); } catch (IOException | RuntimeException e) { dropped.incrementAndGet(); }
        }, ignored -> {});
    }

    public static void record(Event event, long value, long detail) {
        record(event, Provider.OTHER, 0, value, detail);
    }

    private static void append(File file, String line) throws IOException {
        byte[] bytes = line.getBytes(StandardCharsets.US_ASCII);
        if (file.length() + bytes.length > MAX_BYTES) {
            byte[] previous = read(file);
            int start = previous.length / 2;
            while (start < previous.length && previous[start++] != '\n') {}
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(previous, start, previous.length - start);
            }
        }
        try (FileOutputStream output = new FileOutputStream(file, true)) { output.write(bytes); }
    }

    private static byte[] read(File file) throws IOException {
        if (file == null || !file.isFile()) return new byte[0];
        try (InputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096]; int count;
            while (output.size() < MAX_BYTES && (count = input.read(buffer, 0, Math.min(buffer.length, MAX_BYTES - output.size()))) > 0)
                output.write(buffer, 0, count);
            return output.toByteArray();
        }
    }

    /** Runs after earlier accepted events. The consumer owns destination I/O and runs on the writer. */
    public static void export(Consumer<String> complete) {
        submit(() -> {
            String report;
            try {
                report = "Velora music diagnostics v1\nenabled=" + enabled + " dropped=" + dropped.get()
                        + "\nUTC milliseconds; t=monotonic milliseconds; id=ephemeral playback attempt.\n"
                        + "Durations in ms. No endpoints or track/account identities.\n"
                        + "FIRST_PLAYBACK_MS=first audio position advance; FIRST_BYTES_MS=first HTTP bytes, both since STARTUP.\n"
                        + "CONNECTION_RESPONSE_MS=HTTP open including DNS/TCP/TLS/headers; BUFFER_MS detail: initial=0, after playout=1.\n"
                        + "ROUTE value bits: wifi=1 cellular=2 vpn=4; detail: off=0 socks=1 ws=2 mtproto=3 plus system proxy bit=4.\n"
                        + "FORMAT value=nominal bitrate (-1 unknown), detail=codec*10+quality; codecs unknown/opus/aac/mp3/flac=0/1/2/3/4.\n"
                        + "Quality auto/maximum/data_saver=0/1/2. Failure value: timeout=1 io=2 tls=3 cancelled=4.\n"
                        + "RESOLUTION_MS detail: ready=1 unavailable=0; COOLDOWN value=ms, detail=cause; PREPARE_DONE is not playback success.\n"
                        + new String(read(file), StandardCharsets.US_ASCII);
            } catch (IOException | RuntimeException e) { report = null; }
            complete.accept(report);
        }, ignored -> complete.accept(null));
    }

    /** Measures one startup/recovery attempt, including source resolution before player creation. */
    public static final class Playback {
        private final LongSupplier clock;
        private final long id = ids.incrementAndGet(), session = generation, started;
        private long connection, buffering = -1;
        private volatile Provider provider = Provider.OTHER;
        private boolean firstBytes, played, stopped;
        public Playback() { this(MusicDiagnostics::now); }
        Playback(LongSupplier clock) { this.clock = clock; started = clock.getAsLong(); emit(Event.STARTUP, 0, 0); }
        private synchronized void emit(Event event, long value, long detail) {
            if (!stopped) enqueue(event, provider, id, value, detail, session);
        }
        public void selected(Provider provider) {
            this.provider = provider; emit(Event.PROVIDER_SELECTED, 0, 0);
        }
        public synchronized void connecting() { connection = clock.getAsLong(); }
        public synchronized void connected() { if (!stopped) emit(Event.CONNECTION_RESPONSE_MS, clock.getAsLong() - connection, 0); }
        public synchronized void bytes(int count) {
            if (count > 0 && !stopped && !firstBytes) {
                firstBytes = true; emit(Event.FIRST_BYTES_MS, clock.getAsLong() - started, 0);
            }
        }
        public synchronized void buffering(boolean active) {
            if (stopped) return;
            if (active && buffering < 0) buffering = clock.getAsLong();
            if (!active && buffering >= 0) {
                emit(Event.BUFFER_MS, clock.getAsLong() - buffering, played ? 1 : 0); buffering = -1;
            }
        }
        public synchronized void advancing() {
            if (!stopped && !played) { played = true; emit(Event.FIRST_PLAYBACK_MS, clock.getAsLong() - started, 0); }
        }
        public void format(String mime, int bitrate, int mode) {
            // Unknown MIME/codec strings never enter the log.
            int codec = "audio/opus".equals(mime) ? 1 : "audio/mp4a-latm".equals(mime) ? 2
                    : "audio/mpeg".equals(mime) ? 3 : "audio/flac".equals(mime) ? 4 : 0;
            emit(Event.FORMAT, Math.max(-1, bitrate), codec * 10L + mode);
        }
        public void failure(IOException error) {
            emit(Event.AUDIO_FAILURE, error instanceof javax.net.ssl.SSLException ? 3
                    : error instanceof java.net.SocketTimeoutException ? 1
                    : error instanceof InterruptedIOException ? 4 : 2, 0);
        }
        public synchronized void stop() {
            if (stopped) return;
            buffering(false); emit(Event.STOP, clock.getAsLong() - started, played ? 1 : 0); stopped = true;
        }
    }
}
