package soundgram.music;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A cancellable selection with one deadline. Delivery runs on a worker, never on the caller's UI. */
public final class MusicResolutionSession {
    public enum Status { READY, UNAVAILABLE, TIMEOUT }
    public static final class Request {
        public final String artist, title, reference;
        public final int duration;
        public final Set<String> excluded;
        public final boolean refreshYouTube, retryReference;
        public Request(String artist, String title, int duration, String reference,
                       Set<String> excluded, boolean refreshYouTube) {
            this(artist, title, duration, reference, excluded, refreshYouTube, false);
        }
        public Request(String artist, String title, int duration, String reference,
                       Set<String> excluded, boolean refreshYouTube, boolean retryReference) {
            this.artist = artist;
            this.title = title;
            this.duration = duration;
            this.reference = reference;
            this.excluded = Collections.unmodifiableSet(new HashSet<>(excluded));
            this.refreshYouTube = refreshYouTube;
            this.retryReference = retryReference;
        }
    }
    public static final class Result {
        public final Status status;
        public final MusicWebSearcher.WebTrack track;
        Result(Status status, MusicWebSearcher.WebTrack track) { this.status = status; this.track = track; }
    }
    interface Resolver {
        MusicWebSearcher.WebTrack resolve(Request request, BooleanSupplier cancelled);
    }
    private static final ThreadFactory THREADS = task -> {
        Thread thread = new Thread(task, "VeloraMusicResolution");
        thread.setDaemon(true);
        return thread;
    };
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), THREADS, new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1, THREADS);
    private final Resolver resolver;
    private final long timeoutMs;
    private Ticket current;

    public MusicResolutionSession() { this(MusicSourceResolver::resolveRequest, 45000); }
    MusicResolutionSession(Resolver resolver, long timeoutMs) {
        this.resolver = resolver;
        this.timeoutMs = timeoutMs;
        timer.setRemoveOnCancelPolicy(true);
        workers.allowCoreThreadTimeOut(true);
    }

    private static final class Ticket {
        final long started = MusicDiagnostics.now();
        final AtomicBoolean done = new AtomicBoolean();
        final long networkEpoch = MusicNetworkState.epoch();
        volatile Future<?> task, deadline;
        void cancel() {
            if (done.compareAndSet(false, true)) MusicDiagnostics.record(MusicDiagnostics.Event.RESOLUTION_CANCEL,
                    MusicDiagnostics.now() - started, 0);
            if (task != null) task.cancel(true);
            if (deadline != null) deadline.cancel(false);
        }
    }

    public synchronized void cancel() {
        if (current != null) current.cancel();
        current = null;
        workers.purge();
    }

    public synchronized void resolve(Request request, Consumer<Result> callback) {
        cancel();
        Ticket ticket = current = new Ticket();
        ticket.deadline = timer.schedule(() -> {
            if (ticket.networkEpoch != MusicNetworkState.epoch()) { ticket.cancel(); return; }
            if (!ticket.done.compareAndSet(false, true)) return;
            if (ticket.task != null) ticket.task.cancel(true);
            MusicDiagnostics.record(MusicDiagnostics.Event.RESOLUTION_TIMEOUT, MusicDiagnostics.now() - ticket.started, 0);
            callback.accept(new Result(Status.TIMEOUT, null));
        }, timeoutMs, TimeUnit.MILLISECONDS);
        try {
            ticket.task = workers.submit(() -> {
                MusicWebSearcher.WebTrack track;
                try { track = resolver.resolve(request, () -> ticket.done.get() || ticket.networkEpoch != MusicNetworkState.epoch()
                        || Thread.currentThread().isInterrupted()); }
                catch (RuntimeException e) { track = null; }
                if (ticket.networkEpoch != MusicNetworkState.epoch()) { ticket.cancel(); return; }
                if (!ticket.done.compareAndSet(false, true)) return;
                ticket.deadline.cancel(false);
                MusicDiagnostics.record(MusicDiagnostics.Event.RESOLUTION_MS, MusicDiagnostics.now() - ticket.started, track == null ? 0 : 1);
                callback.accept(new Result(track == null ? Status.UNAVAILABLE : Status.READY, track));
            });
            if (ticket.done.get()) ticket.task.cancel(true);
        } catch (RejectedExecutionException e) {
            if (ticket.done.compareAndSet(false, true)) {
                ticket.deadline.cancel(false);
                callback.accept(new Result(Status.TIMEOUT, null));
            }
        }
    }
}
