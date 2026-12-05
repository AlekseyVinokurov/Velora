package soundgram.music;

import java.util.concurrent.*;

/** One cancellable metadata preparation. No audio bytes are fetched. */
public final class MusicNextTrackPreparation {
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), runnable -> {
                Thread thread = new Thread(runnable, "music-next-metadata");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.DiscardPolicy());
    private Future<?> request;

    public MusicNextTrackPreparation() { worker.allowCoreThreadTimeOut(true); }

    public synchronized void prepare(Runnable loader) {
        cancel();
        MusicDiagnostics.record(MusicDiagnostics.Event.PREPARE, 0, 0);
        request = worker.submit(() -> {
            long started = MusicDiagnostics.now();
            try { loader.run(); }
            finally { MusicDiagnostics.record(MusicDiagnostics.Event.PREPARE_DONE, MusicDiagnostics.now() - started,
                    Thread.currentThread().isInterrupted() ? 0 : 1); }
        });
    }

    public synchronized void cancel() {
        if (request != null && !request.isDone()) {
            request.cancel(true);
            MusicDiagnostics.record(MusicDiagnostics.Event.PREPARE_CANCEL, 0, 0);
        }
        request = null;
        worker.getQueue().clear();
    }
}
