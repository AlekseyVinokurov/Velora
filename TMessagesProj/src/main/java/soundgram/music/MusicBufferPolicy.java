package soundgram.music;

/** Per-track RAM buffer limits; no persistent audio cache or speculative audio downloads. */
public final class MusicBufferPolicy {
    public final int minMs, maxMs, startMs, resumeMs, maxBytes;

    private MusicBufferPolicy(int minMs, int maxMs, int startMs, int resumeMs, int maxBytes) {
        this.minMs = minMs; this.maxMs = maxMs; this.startMs = startMs;
        this.resumeMs = resumeMs; this.maxBytes = maxBytes;
    }

    public static MusicBufferPolicy select(MusicAudioQuality.Mode mode, long budget) {
        if (mode == MusicAudioQuality.Mode.DATA_SAVER) return new MusicBufferPolicy(5000, 15000, 750, 2000, 1024 * 1024);
        if (budget > 0 && budget <= 128000) return new MusicBufferPolicy(12000, 30000, 1500, 4000, 2 * 1024 * 1024);
        return new MusicBufferPolicy(10000, 25000, 500, 2000, 4 * 1024 * 1024);
    }

    public static boolean canPrepare(boolean online, boolean metered, boolean restricted, boolean lowStorage,
                                     MusicAudioQuality.Mode mode) {
        return online && !metered && !restricted && !lowStorage && mode != MusicAudioQuality.Mode.DATA_SAVER;
    }
}
