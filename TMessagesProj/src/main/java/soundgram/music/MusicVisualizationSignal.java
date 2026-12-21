package soundgram.music;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/** In-memory summaries of decoded PCM. Never owns or changes the playback buffer. */
public final class MusicVisualizationSignal {
    public static final int BANDS = 16;
    public static final int FRAME_MS = 34;
    public static final int STALE_MS = 300;
    private static final int SIZE = 512;
    private final float[][] samples = new float[8][SIZE];
    private final float[] real = new float[SIZE], imaginary = new float[SIZE];
    private final float[] window = new float[SIZE], cosine = new float[SIZE / 2], sine = new float[SIZE / 2];
    private final int[] bandFrom = new int[BANDS], bandTo = new int[BANDS];
    private final float[] bands = new float[BANDS];
    public final int account;
    private boolean enabled;
    private final AtomicLong revision = new AtomicLong();
    private long workingRevision, analyzedRevision = -1;
    private int count, sampleRate, channels, encoding;
    private long lastAnalysis = Long.MIN_VALUE / 2;
    private float amplitude;

    public MusicVisualizationSignal(int account) {
        this.account = account;
        int bin = 1;
        for (int band = 0; band < BANDS; band++) {
            bandFrom[band] = bin;
            bin = Math.max(bin + 1, (int) Math.pow(SIZE / 2.0, (band + 1) / (double) BANDS));
            bandTo[band] = bin;
        }
        for (int i = 0; i < SIZE; i++) window[i] = (float) (.5 - .5 * Math.cos(2 * Math.PI * i / (SIZE - 1)));
        for (int i = 0; i < SIZE / 2; i++) {
            cosine[i] = (float) Math.cos(-2 * Math.PI * i / SIZE);
            sine[i] = (float) Math.sin(-2 * Math.PI * i / SIZE);
        }
    }

    public synchronized void start() { enabled = true; }
    public synchronized boolean isEnabled() { return enabled; }
    public synchronized void stop() { enabled = false; clear(); }
    /** Invalidates queued/in-progress analysis without waiting on the decoder thread. */
    public long revision() { return revision.get(); }
    public void invalidate() { revision.incrementAndGet(); }

    public synchronized void clear() {
        invalidate();
        clearSamples();
    }
    private void clearSamples() {
        for (float[] channel : samples) Arrays.fill(channel, 0);
        Arrays.fill(real, 0); Arrays.fill(imaginary, 0); Arrays.fill(bands, 0);
        count = 0; amplitude = 0; lastAnalysis = Long.MIN_VALUE / 2;
    }

    /** Android PCM16 (2) and float (4), interleaved little endian. Other formats use static fallback. */
    public synchronized void feed(ByteBuffer input, int rate, int channelCount, int format, long now) {
        feed(input, rate, channelCount, format, now, revision.get());
    }

    synchronized void feed(ByteBuffer input, int rate, int channelCount, int format, long now, long expected) {
        if (!enabled || expected != revision.get()) return;
        if (workingRevision != expected) { clearSamples(); workingRevision = expected; }
        if (rate != sampleRate || channels != channelCount || encoding != format) {
            clearSamples(); sampleRate = rate; channels = channelCount; encoding = format;
        }
        if (rate <= 0 || channelCount < 1 || channelCount > 8 || (format != 2 && format != 4)) return;
        if (now - lastAnalysis < FRAME_MS) return;
        int bytes = format == 2 ? 2 : 4;
        int frameSize = bytes * channelCount;
        for (int offset = input.position(); offset <= input.limit() - frameSize; offset += frameSize) {
            for (int channel = 0; channel < channelCount; channel++) {
                int index = offset + channel * bytes;
                int bits = (input.get(index) & 255) | (input.get(index + 1) & 255) << 8;
                if (format == 4) bits |= (input.get(index + 2) & 255) << 16 | (input.get(index + 3) & 255) << 24;
                float sample = format == 2 ? (short) bits / 32768f : Float.intBitsToFloat(bits);
                samples[channel][count] = Float.isNaN(sample) || Float.isInfinite(sample) ? 0 : Math.max(-1, Math.min(1, sample));
            }
            count++;
            if (count == SIZE) { analyze(now); count = 0; return; }
        }
    }

    private void analyze(long now) {
        float energy = 0;
        Arrays.fill(bands, 0);
        // Average channel power instead of downmixing: opposite-phase stereo must not look silent.
        for (int channel = 0; channel < channels; channel++) {
            for (int i = 0; i < SIZE; i++) {
                float sample = samples[channel][i];
                energy += sample * sample;
                real[i] = sample * window[i]; imaginary[i] = 0;
            }
            transform();
            for (int band = 0; band < BANDS; band++) {
                float peakPower = 0;
                for (int i = bandFrom[band]; i < bandTo[band]; i++) {
                    peakPower = Math.max(peakPower, real[i] * real[i] + imaginary[i] * imaginary[i]);
                }
                bands[band] += peakPower * 16 / (SIZE * SIZE * channels);
            }
            Arrays.fill(samples[channel], 0);
        }
        amplitude = (float) Math.sqrt(energy / (SIZE * channels));
        for (int band = 0; band < BANDS; band++) bands[band] = Math.min(1, (float) Math.sqrt(bands[band]));
        // Only bounded band levels and RMS survive until the next frame.
        Arrays.fill(real, 0); Arrays.fill(imaginary, 0);
        lastAnalysis = now; analyzedRevision = workingRevision;
    }

    private void transform() {
        for (int i = 1, j = 0; i < SIZE; i++) {
            int bit = SIZE >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { float value = real[i]; real[i] = real[j]; real[j] = value; }
        }
        for (int length = 2; length <= SIZE; length <<= 1) {
            int half = length / 2, step = SIZE / length;
            for (int start = 0; start < SIZE; start += length) {
                for (int j = 0; j < half; j++) {
                    int a = start + j, b = a + half, k = j * step;
                    float r = real[b] * cosine[k] - imaginary[b] * sine[k];
                    float im = real[b] * sine[k] + imaginary[b] * cosine[k];
                    real[b] = real[a] - r; imaginary[b] = imaginary[a] - im;
                    real[a] += r; imaginary[a] += im;
                }
            }
        }
    }

    /** Destination has BANDS + 1 entries; the last entry is RMS. Silence is valid data. */
    public synchronized boolean snapshot(float[] destination, long now) {
        boolean available = enabled && analyzedRevision == revision.get() && now >= lastAnalysis && now - lastAnalysis <= STALE_MS;
        for (int i = 0; i < BANDS; i++) destination[i] = available ? bands[i] : 0;
        destination[BANDS] = available ? amplitude : 0;
        return available;
    }
}
