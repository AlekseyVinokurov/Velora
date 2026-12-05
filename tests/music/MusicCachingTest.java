package soundgram.music;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class MusicCachingTest {
    private static int checks;
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
    private static void await(CountDownLatch latch) throws InterruptedException {
        if (!latch.await(3, TimeUnit.SECONDS)) throw new AssertionError("Latch timeout");
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("velora-metadata-");
        ExecutorService threads = Executors.newFixedThreadPool(4);
        try {
            AtomicLong clock = new AtomicLong(1000), space = new AtomicLong(Long.MAX_VALUE);
            File disk = root.resolve("home").toFile();
            MusicMetadataCache cache = new MusicMetadataCache(disk, 300, 3, clock::get, space::get);
            cache.put("101:home", "personal-one"); cache.put("202:home", "personal-two");
            check(cache.get("101:home", 100).equals("personal-one"), "account one");
            check(cache.get("202:home", 100).equals("personal-two"), "account two");
            check(cache.get("303:home", 100) == null, "account isolation");
            check(new MusicMetadataCache(disk, 300, 3, clock::get, space::get).get("101:home", 100).equals("personal-one"), "disk restore");
            clock.set(1100);
            check(cache.get("101:home", 100) == null, "TTL exact boundary");
            clock.set(999);
            check(cache.get("202:home", 100) == null, "clock rollback expires");
            clock.set(2000);
            cache.put("large", "x".repeat(301));
            check(cache.get("large", 100) == null, "oversized metadata rejected");
            for (int i = 0; i < 10; i++) cache.put("key" + i, "x".repeat(60));
            check(disk.listFiles().length <= 3, "disk entry limit");
            check(Arrays.stream(disk.listFiles()).mapToLong(File::length).sum() <= 300, "disk byte limit");
            MusicMetadataCache memory = new MusicMetadataCache(null, 120, 2, clock::get, space::get);
            memory.put("a", "A"); memory.put("b", "B"); memory.get("a", 100); memory.put("c", "C");
            check(memory.get("b", 100) == null && memory.get("a", 100).equals("A"), "memory LRU eviction");
            memory.put("d", "x".repeat(90)); memory.put("e", "x".repeat(90));
            check(memory.get("d", 100) == null, "memory byte limit");
            cache.clear(); cache.put("corrupt", "good");
            Files.write(disk.listFiles()[0].toPath(), new byte[]{1, 2, 3});
            check(new MusicMetadataCache(disk, 300, 3, clock::get, space::get).get("corrupt", 100) == null, "truncated entry rejected");
            cache.clear(); cache.put("checksum", "good");
            try (RandomAccessFile file = new RandomAccessFile(disk.listFiles()[0], "rw")) { file.seek(file.length() - 1); file.write(0); }
            check(new MusicMetadataCache(disk, 300, 3, clock::get, space::get).get("checksum", 100) == null, "corruption rejected");
            cache.clear(); cache.put("before", "good"); space.set(1); cache.put("pressure", "new");
            check(disk.listFiles().length == 0, "storage pressure evicts disk");
            check(cache.get("pressure", 100).equals("new"), "storage pressure keeps small memory fallback");
            long generation = MusicMetadataCache.generation(); cache.clear(); cache.put("late", "old", generation);
            check(cache.get("late", 100) == null, "manual cleanup rejects stale writes");
            space.set(Long.MAX_VALUE);
            AtomicInteger calls = new AtomicInteger(); CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
            Callable<String> loader = () -> { calls.incrementAndGet(); entered.countDown(); await(release); return "metadata"; };
            Future<String> first = threads.submit(() -> cache.load("shared", 100, loader)); await(entered);
            Future<String> second = threads.submit(() -> cache.load("shared", 100, loader)); release.countDown();
            check(first.get().equals(second.get()) && calls.get() == 1, "duplicate requests share load");
            check(cache.load("shared", 100, () -> "wrong").equals("metadata"), "fresh result reuse");
            AtomicInteger failures = new AtomicInteger();
            for (int i = 0; i < 2; i++) try { cache.load("failure", 100, () -> { failures.incrementAndGet(); throw new IOException("fixture"); }); } catch (IOException expected) {}
            check(failures.get() == 2 && cache.get("failure", 100) == null, "failures are not cached");
            CountDownLatch invalidEntered = new CountDownLatch(1), invalidRelease = new CountDownLatch(1);
            Future<String> invalid = threads.submit(() -> cache.load("invalidated", 100, () -> { invalidEntered.countDown(); await(invalidRelease); return "old"; }));
            await(invalidEntered); cache.clear(); invalidRelease.countDown(); invalid.get();
            check(cache.get("invalidated", 100) == null, "in-flight invalidation");
            CountDownLatch cancelledEntered = new CountDownLatch(1), interrupted = new CountDownLatch(1);
            Future<?> cancelled = threads.submit(() -> {
                try { cache.load("cancelled", 100, () -> { cancelledEntered.countDown(); try { new CountDownLatch(1).await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } return "cancelled"; }); }
                catch (InterruptedException expected) { interrupted.countDown(); } catch (Exception e) { throw new RuntimeException(e); }
            });
            await(cancelledEntered); cancelled.cancel(true); await(interrupted);
            check(cache.get("cancelled", 100) == null, "cancelled owner cannot populate cache");
            cache.clear(); cache.put("race", "writer-initial");
            List<Future<?>> writes = new ArrayList<>();
            for (int writer = 0; writer < 4; writer++) {
                final int index = writer;
                writes.add(threads.submit(() -> {
                    MusicMetadataCache concurrent = new MusicMetadataCache(disk, 300, 3, clock::get, space::get);
                    for (int i = 0; i < 10; i++) {
                        concurrent.put("race", "writer-" + index + "-" + i);
                        String value = new MusicMetadataCache(disk, 300, 3, clock::get, space::get).get("race", 100);
                        if (value == null || !value.startsWith("writer-")) throw new AssertionError("Partial concurrent metadata");
                    }
                }));
            }
            for (Future<?> write : writes) write.get();
            check(disk.listFiles().length == 1, "concurrent atomic writes and reads");
            cache.clear();
            MusicNextTrackPreparation preparation = new MusicNextTrackPreparation();
            CountDownLatch preparing = new CountDownLatch(1), stopped = new CountDownLatch(1);
            preparation.prepare(() -> { preparing.countDown(); try { new CountDownLatch(1).await(); } catch (InterruptedException expected) { stopped.countDown(); } });
            await(preparing); preparation.cancel(); await(stopped);
            check(true, "running prefetch cancelled");
            CountDownLatch blocking = new CountDownLatch(1), unblock = new CountDownLatch(1), completed = new CountDownLatch(1);
            preparation.prepare(() -> { blocking.countDown(); boolean done = false; while (!done) try { unblock.await(); done = true; } catch (InterruptedException ignored) {} completed.countDown(); });
            await(blocking); AtomicInteger queued = new AtomicInteger(); preparation.prepare(queued::incrementAndGet); preparation.cancel(); unblock.countDown(); await(completed);
            CountDownLatch drained = new CountDownLatch(1); preparation.prepare(drained::countDown); await(drained); preparation.cancel();
            check(queued.get() == 0, "queued prefetch cancelled");
            MusicBufferPolicy fast = MusicBufferPolicy.select(MusicAudioQuality.Mode.AUTO, Long.MAX_VALUE);
            MusicBufferPolicy slow = MusicBufferPolicy.select(MusicAudioQuality.Mode.AUTO, 96000);
            MusicBufferPolicy saver = MusicBufferPolicy.select(MusicAudioQuality.Mode.DATA_SAVER, 96000);
            check(slow.resumeMs > fast.resumeMs && slow.minMs > fast.minMs, "degraded route buffering");
            check(saver.maxBytes < fast.maxBytes && saver.maxMs < fast.maxMs, "Data Saver bounded buffer");
            for (MusicBufferPolicy policy : List.of(fast, slow, saver)) check(policy.startMs <= policy.minMs && policy.resumeMs <= policy.minMs && policy.minMs <= policy.maxMs && policy.maxBytes <= 4 * 1024 * 1024, "buffer invariants");
            check(MusicBufferPolicy.canPrepare(true, false, false, false, MusicAudioQuality.Mode.AUTO), "unmetered preparation");
            check(!MusicBufferPolicy.canPrepare(true, true, false, false, MusicAudioQuality.Mode.AUTO), "metered skip");
            check(!MusicBufferPolicy.canPrepare(false, false, false, false, MusicAudioQuality.Mode.AUTO), "offline skip");
            check(!MusicBufferPolicy.canPrepare(true, false, true, false, MusicAudioQuality.Mode.MAXIMUM), "battery and background restriction");
            check(!MusicBufferPolicy.canPrepare(true, false, false, true, MusicAudioQuality.Mode.AUTO), "low storage skip");
            check(!MusicBufferPolicy.canPrepare(true, false, false, false, MusicAudioQuality.Mode.DATA_SAVER), "Data Saver skip");
            check(new MusicMetadataCache(disk, 300, 3, clock::get, space::get).get("shared", 100) == null, "manual cleanup persists");
            MusicMetadataCache.CATALOG.clear();
            MusicNetworkHelper.body = "{\"data\":[]}";
            int before = MusicNetworkHelper.calls;
            String query = "https://api.deezer.com/search?q=cache-fixture";
            MusicWebSearcher.fetchHtml(query); MusicWebSearcher.fetchHtml(query);
            check(MusicNetworkHelper.calls == before + 1, "production catalog cache reuse");
            before = MusicNetworkHelper.calls;
            MusicWebSearcher.fetchHtml(query + "&access_token=fixture"); MusicWebSearcher.fetchHtml(query + "&access_token=fixture");
            check(MusicNetworkHelper.calls == before + 2, "authenticated requests bypass cache");
            System.out.println("Music caching checks: " + checks + " PASS");
        } finally {
            threads.shutdownNow();
            try (java.util.stream.Stream<Path> files = Files.walk(root)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }
}
