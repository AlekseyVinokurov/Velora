package soundgram.music.wave;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/** Observed playback, independent of queue preparation and Android/player classes. */
public final class MusicPlaybackTracker {
    public static final long EARLY_SKIP_MS = 20_000;
    private static final long CHECKPOINT_MS = 5_000;
    private static final long MAX_SAMPLE_GAP_MS = 5_000;

    public static final class Track {
        public final int account;
        public final String key, hash, artist, title, source;
        public final long accountId, waveSessionId;

        public Track(int account, long accountId, String key, String hash, String artist, String title,
                     String source, long waveSessionId) {
            this.account = account;
            this.accountId = accountId;
            this.key = key;
            this.hash = hash;
            this.artist = artist;
            this.title = title;
            this.source = source;
            this.waveSessionId = waveSessionId;
        }

        private boolean samePlayback(Track other) {
            return accountId == other.accountId && account == other.account && key.equals(other.key)
                    && source.equals(other.source) && waveSessionId == other.waveSessionId;
        }
    }

    /** Immutable checkpoint, safe to enqueue for SQLite on a worker thread. */
    public static final class Snapshot {
        public final Track track;
        public final String attemptId, event, endReason;
        public final long startedAt, listenedAt, completedAt, skippedAt, endedAt;
        public final long listenedMs, coveredMs, durationMs;

        private Snapshot(Attempt a, String event) {
            track = a.track;
            attemptId = a.id;
            this.event = event;
            endReason = a.endReason;
            startedAt = a.startedAt;
            listenedAt = a.listenedAt;
            completedAt = a.completedAt;
            skippedAt = a.skippedAt;
            endedAt = a.endedAt;
            listenedMs = a.listenedMs;
            coveredMs = a.coveredMs;
            durationMs = a.durationMs;
        }
    }

    private static final class Attempt {
        final String id = UUID.randomUUID().toString();
        final Track track;
        final TreeMap<Long, Long> coverage = new TreeMap<>();
        Consumer<Snapshot> sink;
        long startedAt, listenedAt, completedAt, skippedAt, endedAt;
        long listenedMs, coveredMs, durationMs, checkpointMs;
        long lastPosition = -1, lastElapsed = -1;
        String endReason = "";

        Attempt(Track track, Consumer<Snapshot> sink) {
            this.track = track;
            this.sink = sink;
        }

        void emit(String event) {
            checkpointMs = listenedMs;
            sink.accept(new Snapshot(this, event));
        }

        void cover(long start, long end) {
            start = Math.max(0, start);
            if (durationMs > 0) end = Math.min(end, durationMs);
            if (end <= start) return;
            Map.Entry<Long, Long> lower = coverage.floorEntry(start);
            if (lower != null && lower.getValue() >= start) {
                start = lower.getKey();
                end = Math.max(end, lower.getValue());
                coveredMs -= lower.getValue() - lower.getKey();
                coverage.remove(lower.getKey());
            }
            Map.Entry<Long, Long> next;
            while ((next = coverage.ceilingEntry(start)) != null && next.getKey() <= end) {
                end = Math.max(end, next.getValue());
                coveredMs -= next.getValue() - next.getKey();
                coverage.remove(next.getKey());
            }
            coverage.put(start, end);
            coveredMs += end - start;
        }
    }

    private Attempt current;

    /** Actual player continuity wins over a changed queue label or an invalidated wave token. */
    public synchronized boolean isSelected(long accountId, String key) {
        return current != null && current.track.accountId == accountId && current.track.key.equals(key);
    }

    /** Selecting/queuing alone emits nothing. Internal player recreation keeps the attempt. */
    public synchronized void select(Track track, Consumer<Snapshot> sink, long wallMs) {
        if (current != null && current.track.samePlayback(track)) {
            current.sink = sink;
            suspend();
            return;
        }
        finish("replaced", wallMs);
        current = new Attempt(track, sink);
    }

    public static long listenedThresholdMs(long durationMs) {
        return durationMs > 0 ? Math.min(30_000, (durationMs + 1) / 2) : 30_000;
    }

    /** Only advancing READY playback counts. Position jumps and long UI stalls count zero. */
    public synchronized void sample(long positionMs, long durationMs, long elapsedMs,
                                    long wallMs, boolean playing, float speed) {
        Attempt a = current;
        if (a == null) return;
        if (durationMs > 0) a.durationMs = durationMs;
        if (!playing || positionMs < 0) {
            suspend();
            return;
        }
        if ((Float.isNaN(speed) || Float.isInfinite(speed)) || speed <= 0) speed = 1;
        long elapsed = elapsedMs - a.lastElapsed;
        long moved = positionMs - a.lastPosition;
        // Some players publish position in coarse steps. Keep the baseline until
        // advancement confirms that interval, rather than losing time on every flat tick.
        if (a.lastElapsed >= 0 && elapsed > 0 && elapsed <= MAX_SAMPLE_GAP_MS && moved == 0) return;
        if (a.lastElapsed >= 0 && elapsed > 0 && elapsed <= MAX_SAMPLE_GAP_MS
                && moved > 0 && moved <= elapsed * speed * 1.25 + 250) {
            long audible = Math.min(elapsed, Math.round(moved / (double) speed));
            if (audible > 0) {
                a.listenedMs += audible;
                a.cover(a.lastPosition, positionMs);
                if (a.startedAt == 0) {
                    a.startedAt = wallMs;
                    a.emit("started");
                }
                if (a.listenedAt == 0 && a.listenedMs >= listenedThresholdMs(a.durationMs)) {
                    a.listenedAt = wallMs;
                    a.emit("listened");
                } else if (a.listenedMs - a.checkpointMs >= CHECKPOINT_MS) {
                    a.emit("progress");
                }
            }
        }
        a.lastElapsed = elapsedMs;
        a.lastPosition = positionMs;
    }

    /** Pause/buffering/seek: flush a checkpoint, discard the sampling baseline, keep identity. */
    public synchronized void suspend() {
        if (current == null) return;
        current.lastElapsed = current.lastPosition = -1;
        if (current.startedAt != 0 && current.listenedMs != current.checkpointMs) {
            current.emit("progress");
        }
    }

    /** A seek to the end is not completion: at least 90% unique media coverage is required. */
    public synchronized void finish(String reason, long wallMs) {
        Attempt a = current;
        current = null;
        if (a == null || a.startedAt == 0) return;
        a.endReason = reason;
        a.endedAt = wallMs;
        String event = "ended";
        if (("natural".equals(reason) || "crossfade".equals(reason)) && a.durationMs > 0
                && a.coveredMs >= a.durationMs * 0.9) {
            a.completedAt = wallMs;
            if (a.listenedAt == 0) a.listenedAt = wallMs;
            event = "completed";
        } else if ("skip".equals(reason)) {
            a.skippedAt = wallMs;
            event = "skipped";
        }
        a.emit(event);
    }
}
