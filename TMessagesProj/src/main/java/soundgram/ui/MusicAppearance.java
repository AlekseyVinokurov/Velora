package soundgram.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.Theme;

/** Music-only preferences. Never writes Telegram theme colors or audio preferences. */
public final class MusicAppearance {
    private static final String PRESET = "music_accent_preset";
    private static final String CUSTOM = "music_accent_custom";
    private static final String DYNAMIC = "music_accent_artwork";
    private static int artworkColor;
    private static MusicPalette cachedPalette;
    private static boolean cachedDark;
    private static int cachedBackground, cachedSurface;
    private static java.lang.ref.WeakReference<Bitmap> lastArtwork = new java.lang.ref.WeakReference<>(null);

    private MusicAppearance() {}

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("soundgram_style", Context.MODE_PRIVATE);
    }

    public static String selected() {
        String name = preferences().getString(PRESET, MusicPalette.Preset.AURORA.name());
        if ("CUSTOM".equals(name)) return name;
        try { return MusicPalette.Preset.valueOf(name).name(); }
        catch (IllegalArgumentException e) { return MusicPalette.Preset.AURORA.name(); }
    }
    public static boolean isWaveMotionEnabled() { return preferences().getBoolean("music_wave_motion", true); }
    public static void waveMotion(boolean enabled) { preferences().edit().putBoolean("music_wave_motion", enabled).apply(); }

    public static final int VISUALIZATION_OFF = 0, VISUALIZATION_AURORA = 1,
            VISUALIZATION_SPECTRUM = 2, VISUALIZATION_PULSE = 3;
    public static int visualizationMode() {
        int mode = preferences().getInt("music_visualization_mode", VISUALIZATION_OFF);
        return mode >= VISUALIZATION_OFF && mode <= VISUALIZATION_PULSE ? mode : VISUALIZATION_OFF;
    }
    public static void visualizationMode(int mode) {
        if (mode < VISUALIZATION_OFF || mode > VISUALIZATION_PULSE) throw new IllegalArgumentException("Unknown visualization mode");
        preferences().edit().putInt("music_visualization_mode", mode).apply();
        refresh();
    }
    public static boolean isVisualizationMotionEnabled() { return preferences().getBoolean("music_visualization_motion", true); }
    public static void visualizationMotion(boolean enabled) {
        preferences().edit().putBoolean("music_visualization_motion", enabled).apply();
        refresh();
    }

    public static boolean isDynamic() { return preferences().getBoolean(DYNAMIC, false); }

    public static int selectedColor() {
        String selected = selected();
        if ("CUSTOM".equals(selected)) return MusicPalette.opaque(preferences().getInt(CUSTOM, MusicPalette.Preset.AURORA.color));
        try { return MusicPalette.Preset.valueOf(selected).color; }
        catch (IllegalArgumentException e) { return MusicPalette.Preset.AURORA.color; }
    }

    public static MusicPalette palette() {
        boolean dark = Theme.isCurrentThemeDark();
        int background = Theme.getColor(Theme.key_windowBackgroundWhite);
        int surface = Theme.getColor(Theme.key_dialogBackground);
        if (cachedPalette == null || dark != cachedDark || background != cachedBackground || surface != cachedSurface) {
            cachedDark = dark;
            cachedBackground = background;
            cachedSurface = surface;
            cachedPalette = new MusicPalette(dark, background, surface,
                    isDynamic() && artworkColor != 0 ? artworkColor : selectedColor());
        }
        return cachedPalette;
    }

    public static void select(MusicPalette.Preset preset) {
        preferences().edit().putString(PRESET, preset.name()).apply();
        refresh();
    }

    public static void custom(int color) {
        preferences().edit().putString(PRESET, "CUSTOM").putInt(CUSTOM, MusicPalette.opaque(color)).apply();
        refresh();
    }

    public static void dynamic(boolean enabled) {
        preferences().edit().putBoolean(DYNAMIC, enabled).apply();
        refresh();
    }

    public static void reset() {
        preferences().edit().remove(PRESET).remove(CUSTOM).remove(DYNAMIC).apply();
        refresh();
    }

    /** Called only when a current-track cover is delivered, never from a render loop. */
    public static void artwork(Bitmap bitmap) {
        if (bitmap != null && bitmap == lastArtwork.get()) return;
        lastArtwork = new java.lang.ref.WeakReference<>(bitmap);
        java.lang.ref.WeakReference<Bitmap> request = lastArtwork;
        if (bitmap == null || bitmap.isRecycled()) {
            applyArtwork(0);
            return;
        }
        org.telegram.messenger.Utilities.themeQueue.postRunnable(() -> {
            int color = bitmap.isRecycled() ? 0 : AndroidUtilities.calcBitmapColor(bitmap);
            AndroidUtilities.runOnUIThread(() -> {
                if (lastArtwork == request) applyArtwork(color);
            });
        });
    }

    private static void applyArtwork(int color) {
        if (color == artworkColor) return;
        artworkColor = color;
        if (isDynamic()) refresh();
    }

    public static void refresh() {
        cachedPalette = null;
        SoundGramDesignTokens.updateColors();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.musicAppearanceChanged);
    }
}
