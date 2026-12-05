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
        request = worker.submit(loader);
    }

    public synchronized void cancel() {
        if (request != null) request.cancel(true);
        request = null;
        worker.getQueue().clear();
    }
}
