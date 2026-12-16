package soundgram.music.wave;

/** Ranking profiles over the same candidate pool and verified listening facts. */
public enum WaveRecommendationMode {
    MY_WAVE(1, 0, 1, 0, 2),
    FAMILIAR(2, 0, .65, 1, 3),
    DISCOVERY(.25, 12, 1.5, 3, 2),
    FAVORITES(1, 0, 1, 0, 2),
    VARIETY(.5, 4, 2, 8, 1);

    final double affinity, novelty, repetition, diversity;
    final int artistLimit;
    WaveRecommendationMode(double affinity, double novelty, double repetition, double diversity, int artistLimit) {
        this.affinity = affinity;
        this.novelty = novelty;
        this.repetition = repetition;
        this.diversity = diversity;
        this.artistLimit = artistLimit;
    }
    public static WaveRecommendationMode parse(String value) {
        try {
            WaveRecommendationMode mode = valueOf(value);
            return mode == FAVORITES ? MY_WAVE : mode;
        } catch (IllegalArgumentException | NullPointerException error) { return MY_WAVE; }
    }
}
