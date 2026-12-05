package soundgram.music;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import java.util.zip.CRC32;

/** Bounded music metadata only. Never store audio, credentials or stream descriptors here. */
public final class MusicMetadataCache {
    private static final Object DISK_LOCK = new Object();
    public static final MusicMetadataCache CATALOG = new MusicMetadataCache(null, 2 * 1024 * 1024, 128);
    private static long generation;
    private final File directory;
    private final int maxBytes, maxEntries;
    private final LongSupplier clock, freeSpace;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    private final Map<String, FutureTask<String>> requests = new HashMap<>();
    private long localGeneration;
    private static final class Entry {
        final long created;
        final String value;
        Entry(long created, String value) { this.created = created; this.value = value; }
        int bytes() { return value.getBytes(StandardCharsets.UTF_8).length; }
    }

    public MusicMetadataCache(File directory, int maxBytes, int maxEntries) {
        this(directory, maxBytes, maxEntries, System::currentTimeMillis,
                () -> directory == null ? Long.MAX_VALUE : directory.getParentFile().getUsableSpace());
    }

    MusicMetadataCache(File directory, int maxBytes, int maxEntries, LongSupplier clock, LongSupplier freeSpace) {
        this.directory = directory;
        this.maxBytes = maxBytes;
        this.maxEntries = maxEntries;
        this.clock = clock;
        this.freeSpace = freeSpace;
    }

    public String get(String key, long ttl) {
        synchronized (DISK_LOCK) {
            if (localGeneration != generation) { entries.clear(); localGeneration = generation; }
            Entry entry = entries.get(key);
            File file = file(key);
            if (entry == null && file != null && file.isFile()) {
                try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
                    if (input.readInt() != 1) throw new IOException("Metadata version");
                    long created = input.readLong();
                    long checksum = input.readLong();
                    int length = input.readInt();
                    if (length < 0 || length > maxBytes || file.length() != length + 24L) throw new IOException("Metadata length");
                    byte[] bytes = new byte[length];
                    input.readFully(bytes);
                    CRC32 crc = new CRC32(); crc.update(bytes);
                    if (crc.getValue() != checksum) throw new IOException("Metadata checksum");
                    entry = new Entry(created, new String(bytes, StandardCharsets.UTF_8));
                } catch (IOException e) { file.delete(); }
            }
            if (entry == null) { cacheEvent(MusicDiagnostics.Event.CACHE_MISS, 0, entries.size()); return null; }
            if (entry.created > clock.getAsLong() || clock.getAsLong() - entry.created >= ttl) {
                entries.remove(key);
                cacheEvent(MusicDiagnostics.Event.CACHE_MISS, 0, entries.size());
                if (file != null) file.delete();
                return null;
            }
            entries.put(key, entry);
            trimMemory();
            cacheEvent(MusicDiagnostics.Event.CACHE_HIT, entry.bytes(), entries.size());
            return entry.value;
        }
    }

    public void put(String key, String value) {
        synchronized (DISK_LOCK) { put(key, value, generation); }
    }

    public static long generation() { synchronized (DISK_LOCK) { return generation; } }

    public void put(String key, String value, long expectedGeneration) {
        synchronized (DISK_LOCK) { write(key, value, expectedGeneration); }
    }

    private void write(String key, String value, long expectedGeneration) {
        if (expectedGeneration != generation || value == null || value.isEmpty()) return;
        if (localGeneration != generation) { entries.clear(); localGeneration = generation; }
        Entry entry = new Entry(clock.getAsLong(), value);
        if (entry.bytes() + 24 > maxBytes) return;
        entries.put(key, entry);
        trimMemory();
        if (directory == null) return;
        if (freeSpace.getAsLong() < 32L * 1024 * 1024) { deleteFiles(); return; }
        if (!directory.isDirectory() && !directory.mkdirs()) return;
        File target = file(key), temporary = new File(target.getPath() + ".tmp");
        try {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            CRC32 crc = new CRC32(); crc.update(bytes);
            try (DataOutputStream output = new DataOutputStream(new FileOutputStream(temporary))) {
                output.writeInt(1); output.writeLong(entry.created); output.writeLong(crc.getValue());
                output.writeInt(bytes.length); output.write(bytes);
            }
            if (!temporary.renameTo(target)) throw new IOException("Metadata replace failed");
            File[] files = directory.listFiles();
            if (files == null) return;
            Arrays.sort(files, Comparator.comparingLong(File::lastModified));
            long total = 0; for (File file : files) total += file.length();
            int count = files.length;
            for (File file : files) {
                if (total <= maxBytes && count <= maxEntries && !file.getName().endsWith(".tmp")) continue;
                long size = file.length();
                if (file.delete()) {
                    total -= size; count--;
                    cacheEvent(MusicDiagnostics.Event.CACHE_EVICT, size, count);
                }
            }
        } catch (IOException e) { temporary.delete(); }
    }

    /** Waiters can cancel independently. A failed load is never cached. */
    public String load(String key, long ttl, Callable<String> loader) throws Exception {
        String cached = get(key, ttl);
        if (cached != null) return cached;
        FutureTask<String> task;
        boolean owner;
        long expectedGeneration;
        synchronized (DISK_LOCK) {
            cached = get(key, ttl);
            if (cached != null) return cached;
            expectedGeneration = generation;
            task = requests.get(key);
            owner = task == null;
            if (owner) { task = new FutureTask<>(loader); requests.put(key, task); }
        }
        if (owner) task.run();
        try {
            String result = task.get();
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Music metadata cancelled");
            synchronized (DISK_LOCK) { put(key, result, expectedGeneration); }
            return result;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IOException("Music metadata load failed", cause);
        } finally {
            if (owner) synchronized (DISK_LOCK) { if (requests.get(key) == task) requests.remove(key); }
        }
    }

    public boolean clear() {
        synchronized (DISK_LOCK) {
            generation++;
            localGeneration = generation;
            entries.clear(); requests.clear(); return deleteFiles();
        }
    }

    private boolean deleteFiles() {
        boolean cleared = true;
        File[] files = directory == null ? null : directory.listFiles();
        if (files != null) for (File file : files) if (file.isFile() && !file.delete()) cleared = false;
        return cleared;
    }

    private File file(String key) {
        if (directory == null) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (byte b : digest) name.append(String.format(Locale.ROOT, "%02x", b & 255));
            return new File(directory, name + ".metadata");
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private void cacheEvent(MusicDiagnostics.Event event, long bytes, int count) {
        MusicDiagnostics.record(event, directory == null ? MusicDiagnostics.Provider.DEEZER : MusicDiagnostics.Provider.OTHER,
                0, bytes, count);
    }

    private void trimMemory() {
        long bytes = 0; for (Entry entry : entries.values()) bytes += entry.bytes();
        Iterator<Entry> iterator = entries.values().iterator();
        while (iterator.hasNext() && (bytes > maxBytes || entries.size() > maxEntries)) {
            bytes -= iterator.next().bytes(); iterator.remove();
            cacheEvent(MusicDiagnostics.Event.CACHE_EVICT, bytes, entries.size());
        }
        cacheEvent(MusicDiagnostics.Event.CACHE_SIZE, bytes, entries.size());
    }
}
