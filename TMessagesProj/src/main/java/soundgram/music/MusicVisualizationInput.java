package soundgram.music;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/** Bounded, disposable PCM tap. Decoder callbacks never wait for analysis or retain playback buffers. */
public final class MusicVisualizationInput implements AutoCloseable {
    public final MusicVisualizationSignal signal;
    private final ReentrantLock lock = new ReentrantLock();
    private final ByteBuffer pcm = ByteBuffer.allocate(512 * 8 * 4);
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread thread = new Thread(task, "music-pcm-analysis");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            });
    private final Runnable analysis = this::analyze;
    private volatile boolean closed;
    private boolean pending;
    private int rate, channels, encoding;
    private long timestamp, revision, lastOffer = Long.MIN_VALUE / 2;

    public MusicVisualizationInput(MusicVisualizationSignal signal) {
        this.signal = signal;
        // Create the thread on the UI owner, never on the first decoder callback.
        worker.prestartCoreThread();
    }

    public void offer(ByteBuffer input, int rate, int channels, int encoding, long now) {
        if (closed || !lock.tryLock()) return;
        try {
            if (closed || pending || now - lastOffer < MusicVisualizationSignal.FRAME_MS) return;
            int bytes = encoding == 2 ? 2 : encoding == 4 ? 4 : 0;
            if (rate <= 0 || channels < 1 || channels > 8 || bytes == 0) { clear(); return; }
            int size = Math.min(input.remaining(), 512 * channels * bytes);
            size -= size % (channels * bytes);
            if (size == 0) return;
            pcm.clear();
            for (int i = 0; i < size; i++) pcm.put(input.get(input.position() + i));
            pcm.flip();
            this.rate = rate; this.channels = channels; this.encoding = encoding;
            timestamp = now; revision = signal.revision(); lastOffer = now; pending = true;
            try { worker.execute(analysis); }
            catch (RejectedExecutionException stopped) { pending = false; Arrays.fill(pcm.array(), (byte) 0); }
        } finally { lock.unlock(); }
    }

    private void analyze() {
        lock.lock();
        try {
            if (!closed) signal.feed(pcm, rate, channels, encoding, timestamp, revision);
        } finally {
            Arrays.fill(pcm.array(), (byte) 0);
            pending = false;
            lock.unlock();
        }
    }

    /** Decoder flush must not wait for FFT, including during a track or format transition. */
    public void clear() { signal.invalidate(); }

    @Override public void close() {
        closed = true;
        signal.invalidate();
        worker.shutdownNow();
        lock.lock();
        try { Arrays.fill(pcm.array(), (byte) 0); pending = false; }
        finally { lock.unlock(); }
    }
}
