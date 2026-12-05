package soundgram.music;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import org.telegram.messenger.*;
import soundgram.music.wave.*;

/** The real manager's queued errors must survive its own resource cleanup. */
public class WaveQueueFailureTest {
    static int errors, checks;
    static final SmartRadioEngine.WaveCallback callback = new SmartRadioEngine.WaveCallback() {
        public void onTracksFound(ArrayList<MessageObject> t) { throw new AssertionError(); }
        public void onMoreTracksAdded(ArrayList<MessageObject> t) { throw new AssertionError(); }
        public void onError() { errors++; }
    };
    static void check(boolean ok, String reason) {
        checks++;
        if (!ok) throw new AssertionError(reason);
    }
    static ExecutorService executor(WaveQueueManager m) throws Exception {
        Field f = WaveQueueManager.class.getDeclaredField("executor");
        f.setAccessible(true);
        return (ExecutorService) f.get(m);
    }
    static void awaitFailure(WaveQueueManager m) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!executor(m).isShutdown()) {
            if (System.nanoTime() > deadline) throw new AssertionError("manager not stopped");
            Thread.sleep(2);
        }
        AndroidUtilities.drain();
        check(executor(m).awaitTermination(2, TimeUnit.SECONDS), "worker pool released");
    }
    public static void main(String[] args) throws Exception {
        SmartRadioEngine.isWaveActive = true;
        WaveQueueManager emptySeeds = new WaveQueueManager(0, callback, "mood", .2f);
        try {
            emptySeeds.startSession(Collections.emptyList());
            awaitFailure(emptySeeds);
            check(errors == 1, "empty seeds error delivered after stop");
        } finally { emptySeeds.stop(); }

        WaveQueueManager emptyPool = new WaveQueueManager(0, callback, "mood", .2f);
        try {
            emptyPool.startSession(Arrays.asList("seed"), WaveQueueManager.MODE_GENRE, "empty");
            awaitFailure(emptyPool);
            check(errors == 2, "empty candidate pool error delivered after stop");
        } finally { emptyPool.stop(); }

        WaveQueueManager unresolved = new WaveQueueManager(0, callback, "mood", .2f);
        try {
            Field running = WaveQueueManager.class.getDeclaredField("isRunning");
            running.setAccessible(true);
            running.setBoolean(unresolved, true);
            Method loop = WaveQueueManager.class.getDeclaredMethod("runBufferLoop");
            loop.setAccessible(true);
            loop.invoke(unresolved);
            awaitFailure(unresolved);
            check(errors == 3, "first track resolution error delivered after stop");
            unresolved.startSession(Arrays.asList("seed"));
            check(executor(unresolved).isShutdown(), "stopped manager cannot be resurrected");
        } finally { unresolved.stop(); }

        SeedSelector.explode = true;
        WaveQueueManager exception = new WaveQueueManager(0, callback, "mood", .2f);
        try {
            exception.startSession(Arrays.asList("seed"), WaveQueueManager.MODE_GENRE, "exception");
            awaitFailure(exception);
            check(errors == 4, "startup exception delivered and workers released");
        } finally { exception.stop(); }
        WaveQueueManager prepared = new WaveQueueManager(0, callback, "mood", .2f);
        try {
            Field running = WaveQueueManager.class.getDeclaredField("isRunning"); running.setAccessible(true); running.setBoolean(prepared, true);
            Method activation = WaveQueueManager.class.getDeclaredMethod("awaitActivation"); activation.setAccessible(true);
            prepared.prepareOnly();
            CountDownLatch entered = new CountDownLatch(1);
            Future<Boolean> waiting = executor(prepared).submit(() -> { entered.countDown(); return (boolean) activation.invoke(prepared); });
            check(entered.await(2, TimeUnit.SECONDS), "prepared worker started");
            try { waiting.get(100, TimeUnit.MILLISECONDS); throw new AssertionError("Preparation resumed without activation"); }
            catch (TimeoutException expected) { check(true, "prepared queue waits without active refill"); }
            prepared.activatePrepared();
            check(waiting.get(2, TimeUnit.SECONDS), "activation releases prepared worker");
            prepared.prepareOnly();
            CountDownLatch stopping = new CountDownLatch(1);
            waiting = executor(prepared).submit(() -> { stopping.countDown(); return (boolean) activation.invoke(prepared); });
            check(stopping.await(2, TimeUnit.SECONDS), "second prepared wait entered");
            prepared.stop();
            check(!waiting.get(2, TimeUnit.SECONDS) && prepared.awaitStopped(2, TimeUnit.SECONDS), "Stop wakes preparation and releases workers");
        } finally { prepared.stop(); }
        SmartRadioEngine.isWaveActive = false;
        System.out.println("Wave queue failure checks passed: " + checks);
    }
}
