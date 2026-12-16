package soundgram.ui;

/** Pure presentation rules shared by player and mini-player. No playback or preference effects. */
public final class MusicPlayerPresentation {
    private MusicPlayerPresentation() {}
    public static float progress(float value) { return Float.isNaN(value) ? 0 : Math.max(0, Math.min(1, value)); }
    public static boolean shouldPlay(boolean paused, long positionMs, boolean preparing) { return paused || positionMs < 0 && !preparing; }
    public static int elapsed(long duration, float fraction) { return (int) Math.min(Integer.MAX_VALUE, Math.max(0, duration) * progress(fraction)); }
    public static int remaining(long duration, int elapsed) { return (int) Math.min(Integer.MAX_VALUE, Math.max(0, Math.max(0, duration) - Math.max(0, elapsed))); }
    public static int artworkSize(int widthDp) { return Math.max(96, Math.min(360, Math.max(0, widthDp) - 40)); }
    /** Restrict artwork tint until the established text/control contrast remains safe. */
    public static int artworkBackground(MusicPalette palette, int artworkColor) {
        for (int step = 12; step >= 0; step--) {
            int color = MusicPalette.blend(palette.background, artworkColor, step / 100.0);
            if (MusicPalette.contrast(palette.primary, color) >= 4.5
                    && MusicPalette.contrast(palette.secondary, color) >= 4.5
                    && MusicPalette.contrast(palette.control, color) >= 3) return color;
        }
        return palette.background;
    }
}
