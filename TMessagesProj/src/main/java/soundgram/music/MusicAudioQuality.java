package soundgram.music;

import java.util.List;
import java.util.Locale;
import java.util.function.LongSupplier;

/** Selection policy for original representations. No encoding, resampling, or route selection. */
public final class MusicAudioQuality {
    public enum Mode {
        AUTO, MAXIMUM, DATA_SAVER;
        public static Mode fromStored(int value) {
            return value >= 0 && value < values().length ? values()[value] : AUTO;
        }
    }
    public enum Codec { AAC, OPUS }
    public static final class Representation {
        public final Codec codec;
        public final int bitrate, sampleRate, channels, qualityTier;
        public Representation(Codec codec, int bitrate, int sampleRate, int channels, int qualityTier) {
            this.codec = codec;
            this.bitrate = Math.max(0, bitrate);
            this.sampleRate = Math.max(0, sampleRate);
            this.channels = Math.max(0, channels);
            this.qualityTier = qualityTier;
        }
    }

    static final class Adaptation {
        private final LongSupplier clock;
        private long ceiling = Long.MAX_VALUE, lastChange, lastProblem;
        private double throughput;
        private int samples, goodSamples, problems;
        Adaptation(LongSupplier clock) { this.clock = clock; }
        void sample(long bytes, long elapsedMs) {
            if (bytes < 16384 || elapsedMs < 100) return;
            double measured = bytes * 8000.0 / elapsedMs;
            throughput = samples++ == 0 ? measured : throughput + (measured < throughput ? .7 : .2) * (measured - throughput);
            if (samples < 2) return;
            long sustainable = (long) (throughput * .65);
            long now = clock.getAsLong();
            if (sustainable < ceiling * .8) {
                ceiling = sustainable; lastChange = now; goodSamples = 0;
            } else if (sustainable > ceiling * 1.25) {
                if (++goodSamples >= 3 && now - lastChange >= 90_000 && now - lastProblem >= 90_000) {
                    ceiling = sustainable; lastChange = now; goodSamples = 0;
                }
            } else goodSamples = 0;
        }
        void instability() {
            long now = clock.getAsLong();
            problems = now - lastProblem <= 60_000 ? problems + 1 : 1;
            lastProblem = now;
            goodSamples = 0;
            if (problems >= 2) { ceiling = Math.min(ceiling, 96_000); lastChange = now; }
        }
        long budget() { return ceiling; }
    }

    private static volatile Mode mode = Mode.AUTO;
    private static long networkEpoch = -1;
    private static Adaptation adaptation = new Adaptation(() -> System.nanoTime() / 1_000_000);
    private MusicAudioQuality() {}
    public static Mode mode() { return mode; }
    public static void setMode(Mode value) { mode = value == null ? Mode.AUTO : value; }
    private static void syncRoute() {
        long epoch = MusicNetworkState.epoch();
        if (networkEpoch != epoch) {
            networkEpoch = epoch;
            adaptation = new Adaptation(() -> System.nanoTime() / 1_000_000);
        }
    }
    public static synchronized void sample(long bytes, long elapsedMs, long epoch) {
        syncRoute();
        if (epoch == networkEpoch) adaptation.sample(bytes, elapsedMs);
    }
    public static synchronized void instability(long epoch) {
        syncRoute();
        if (epoch == networkEpoch && MusicNetworkState.isOnline()) adaptation.instability();
    }
    public static synchronized long budget() { syncRoute(); return adaptation.budget(); }

    /** Opus receives a modest efficiency preference, not a claimed quality or lossless measurement. */
    private static double utility(Representation format) {
        return format.bitrate * (format.codec == Codec.OPUS ? 1.25 : 1.0);
    }
    static int select(List<Representation> formats, Mode mode, long budget) {
        if (formats.isEmpty()) return -1;
        boolean hasKnownBitrate = formats.stream().anyMatch(format -> format.bitrate > 0);
        int best = -1;
        for (int i = 0; i < formats.size(); i++) {
            Representation candidate = formats.get(i);
            if (hasKnownBitrate && candidate.bitrate <= 0 && mode != Mode.MAXIMUM) continue;
            if (mode == Mode.AUTO && candidate.bitrate > budget) continue;
            if (best < 0 || better(candidate, formats.get(best), mode)) best = i;
        }
        // A constrained or unknown single representation is still playable.
        return best >= 0 ? best : select(formats, Mode.DATA_SAVER, Long.MAX_VALUE);
    }
    private static boolean better(Representation candidate, Representation current, Mode mode) {
        if (mode != Mode.DATA_SAVER && candidate.qualityTier > 0 && current.qualityTier > 0
                && candidate.qualityTier != current.qualityTier) return candidate.qualityTier > current.qualityTier;
        if (candidate.bitrate <= 0 || current.bitrate <= 0) return candidate.bitrate > current.bitrate;
        if (mode == Mode.DATA_SAVER && candidate.bitrate != current.bitrate) return candidate.bitrate < current.bitrate;
        return utility(candidate) > utility(current);
    }

    public static String describe(String mime, int bitrate, int sampleRate, String bitrateUnit) {
        String codec = "audio/mp4a-latm".equals(mime) ? "AAC" : "audio/opus".equals(mime) ? "Opus"
                : "audio/mpeg".equals(mime) ? "MP3" : "audio/flac".equals(mime) ? "FLAC"
                : "audio/vorbis".equals(mime) ? "Vorbis" : "";
        if (codec.isEmpty()) return "";
        String label = codec;
        if (bitrate > 0) label += " · " + Math.round(bitrate / 1000.0) + " " + bitrateUnit;
        if (sampleRate > 0) label += " · " + String.format(Locale.ROOT, "%.1f kHz", sampleRate / 1000.0);
        return label;
    }
}
