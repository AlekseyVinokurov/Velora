package soundgram.ui;

import android.graphics.Bitmap;
import android.widget.TextView;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.Theme;

/** Executes production palette, preference and attached-view updates with host Android doubles. */
public final class MusicAppearanceTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void contrast(MusicPalette palette) {
        for (int background : new int[]{palette.background, palette.surface, palette.raised, palette.placeholder, palette.gradient, palette.selection}) {
            check(MusicPalette.contrast(palette.primary, background) >= 4.5, "primary text contrast");
            check(MusicPalette.contrast(palette.secondary, background) >= 4.5, "secondary text contrast");
            check(MusicPalette.contrast(palette.accentText, background) >= 4.5, "accent label contrast");
        }
        check(MusicPalette.contrast(palette.onAccent, palette.accent) >= 4.5, "button label contrast");
        check(MusicPalette.contrast(palette.onAccent, palette.hover) >= 4.5, "pressed button label contrast");
        check(MusicPalette.contrast(palette.control, palette.surface) >= 3, "control outline contrast");
        check(MusicPalette.contrast(palette.control, palette.selection) >= 3, "selected control contrast");
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            check(!MusicAppearance.isWaveMotionEnabled(), "motion disable survives a separate JVM");
            check(MusicAppearance.selected().equals("CUSTOM") && MusicAppearance.selectedColor() == 0xFF123456,
                    "custom selection survives a separate JVM and preference reopen");
            check(MusicAppearance.isDynamic() && MusicAppearance.palette().accent == 0xFF123456,
                    "dynamic opt-in persists; absent artwork falls back after restart");
            check(ApplicationLoader.applicationContext.prefs.getInt("audio_quality", 0) == 2,
                    "audio preference survives appearance writes and restart");
            System.out.println("Music appearance restore checks passed: " + checks);
            return;
        }
        check(SoundGramDesignTokens.miniPlayerHeight() == 76 && SoundGramDesignTokens.homeCardHeight() == 186,
                "mini player reserves a separate seek area");
        android.content.Context.Configuration.fontScale = 2;
        check(SoundGramDesignTokens.miniPlayerHeight() > 76 && SoundGramDesignTokens.homeCardHeight() > 186,
                "large fonts reserve additional text and scroll space");
        android.content.Context.Configuration.fontScale = 1;
        check(SoundGramDesignTokens.homeGridColumns(ApplicationLoader.applicationContext) == 2, "two-column quick play at normal font scale");
        android.content.Context.Configuration.fontScale = 1.5f;
        check(SoundGramDesignTokens.homeGridColumns(ApplicationLoader.applicationContext) == 1, "large font quick play stacks");
        int large = SoundGramDesignTokens.homeTrackHeight();
        android.content.Context.Configuration.fontScale = 1;
        check(SoundGramDesignTokens.homeTrackHeight() >= 80 && large > SoundGramDesignTokens.homeTrackHeight(), "track cards reserve scaled two-line text");
        android.content.Context.Configuration.screenWidthDp = 320;
        check(SoundGramDesignTokens.homeGridColumns(ApplicationLoader.applicationContext) == 1, "narrow devices stack quick play");
        android.content.Context.Configuration.screenWidthDp = 400;
        AuroraWaveView ribbons = new AuroraWaveView(ApplicationLoader.applicationContext);
        ribbons.attach();
        android.graphics.Canvas canvas = new android.graphics.Canvas();
        int invalidations = ribbons.invalidations;
        ribbons.onDraw(canvas);
        check(canvas.draws == 8 && invalidations == ribbons.invalidations, "Aurora draws eight bounded ribbons without scheduling frames");
        MusicAppearance.select(MusicPalette.Preset.INDIGO);
        ribbons.onDraw(canvas);
        check(canvas.lastColor == MusicPalette.Preset.INDIGO.color && ribbons.invalidations > invalidations, "Aurora responds to runtime palette change");
        ribbons.detach();
        MusicAppearance.reset();
        MusicPalette aurora = new MusicPalette(true, 0, 0, MusicPalette.Preset.AURORA.color);
        check(aurora.background == 0xFF000000 && aurora.surface == 0xFF171719, "approved dark surfaces");
        check(aurora.primary == 0xFFF5F5FA && aurora.secondary == 0xFF9699AC, "approved dark text");
        int[] expected = {0xFF50DCCA, 0xFF777FE0, 0xFF9565E8, 0xFF559BFF, 0xFF45C88A, 0xFFE8B45C, 0xFFD4D7E0};
        for (MusicPalette.Preset preset : MusicPalette.Preset.values()) {
            check(preset.color == expected[preset.ordinal()], "approved preset value");
            contrast(new MusicPalette(true, 0, 0, preset.color));
            contrast(new MusicPalette(false, 0xFFF7F8FC, 0xFFFFFFFF, preset.color));
        }
        for (int color : new int[]{0, 0xFFFFFFFF, 0xFF808080, 0xFF0000FF, 0xFFFF0000, 0xFF00FF00}) {
            contrast(new MusicPalette(true, 0, 0, color));
            contrast(new MusicPalette(false, 0xFFEEEEEE, 0xFFFFFFFF, color));
        }
        check((aurora.raised >>> 24) == 255, "mini-player surface remains opaque");
        check(MusicAppearance.selected().equals("AURORA") && !MusicAppearance.isDynamic(), "fresh defaults");
        ApplicationLoader.applicationContext.prefs.edit().putInt("audio_quality", 2).putInt("crossfade", 7).apply();
        for (MusicPalette.Preset preset : MusicPalette.Preset.values()) {
            MusicAppearance.select(preset);
            check(MusicAppearance.selected().equals(preset.name()), "preset preference");
            check(MusicAppearance.palette().accent == preset.color, "preset applies immediately");
        }
        MusicAppearance.custom(0x005A2AFF);
        check(MusicAppearance.selected().equals("CUSTOM") && MusicAppearance.selectedColor() == 0xFF5A2AFF, "custom accent normalized and saved");
        var cache = MusicAppearance.class.getDeclaredField("cachedPalette"); cache.setAccessible(true); cache.set(null, null);
        check(MusicAppearance.palette().accent == 0xFF5A2AFF, "selection restored without palette cache");
        check(MusicAppearance.palette() == MusicAppearance.palette(), "cached snapshot reused");
        Theme.dark = false;
        check(MusicAppearance.palette().background == MusicPalette.blend(Theme.background, 0xFFFFE5BB, .22), "warm light follows Telegram background");
        Theme.background = 0xFFF0F2F5;
        check(MusicAppearance.palette().background == MusicPalette.blend(Theme.background, 0xFFFFE5BB, .22), "theme change invalidates cached palette");
        Theme.dark = true;
        TextView view = new TextView(ApplicationLoader.applicationContext);
        SoundGramDesignTokens.text(view, SoundGramDesignTokens.TextRole.ACCENT);
        SoundGramDesignTokens.background(view, SoundGramDesignTokens::makeCardDrawable);
        int beforeAttach = view.color;
        MusicAppearance.select(MusicPalette.Preset.INDIGO);
        check(view.color == beforeAttach, "detached view has no active observer");
        view.attach();
        check(view.color == MusicAppearance.palette().accentText, "attach catches up to current palette");
        int bindings = NotificationCenter.getGlobalInstance().observers.get(NotificationCenter.musicAppearanceChanged).size();
        SoundGramDesignTokens.text(view, SoundGramDesignTokens.TextRole.ACCENT);
        check(NotificationCenter.getGlobalInstance().observers.get(NotificationCenter.musicAppearanceChanged).size() == bindings,
                "recycled view replaces binding without duplicate subscription");
        int backgroundUpdates = view.backgroundUpdates;
        MusicAppearance.select(MusicPalette.Preset.AMBER);
        check(view.color == MusicAppearance.palette().accentText && view.backgroundUpdates > backgroundUpdates, "attached view updates in place");
        check(Theme.background == 0xFFF0F2F5, "global Telegram theme unchanged");
        view.detach();
        int detachedColor = view.color;
        MusicAppearance.select(MusicPalette.Preset.EMERALD);
        check(view.color == detachedColor, "detach removes observer");
        view.attach();
        check(view.color == MusicAppearance.palette().accentText, "reattach restores appearance without resetting screen");
        Bitmap artwork = new Bitmap(0xFFB66099);
        MusicAppearance.artwork(artwork);
        check(MusicAppearance.palette().accent == MusicPalette.Preset.EMERALD.color, "artwork opt-in is required");
        MusicAppearance.dynamic(true);
        check(MusicAppearance.palette().accent == artwork.color, "opt-in uses already loaded artwork");
        int samples = AndroidUtilities.samples;
        MusicAppearance.artwork(artwork);
        check(AndroidUtilities.samples == samples, "same artwork is sampled once");
        MusicAppearance.artwork(null);
        check(MusicAppearance.palette().accent == MusicPalette.Preset.EMERALD.color, "missing artwork falls back to selected preset");
        MusicAppearance.dynamic(false);
        MusicAppearance.artwork(artwork);
        check(MusicAppearance.palette().accent == MusicPalette.Preset.EMERALD.color, "disabled dynamic never overrides selection");
        MusicAppearance.reset();
        check(MusicAppearance.selected().equals("AURORA") && !MusicAppearance.isDynamic(), "reset restores only appearance defaults");
        check(ApplicationLoader.applicationContext.prefs.getInt("audio_quality", 0) == 2
                && ApplicationLoader.applicationContext.prefs.getInt("crossfade", 0) == 7, "reset preserves audio settings");
        ApplicationLoader.applicationContext.prefs.edit().putString("music_accent_preset", "unknown").apply();
        check(MusicAppearance.selected().equals("AURORA"), "unknown stored preset has a visible default selection");
        view.detach();
        MusicAppearance.custom(0xFF123456);
        MusicAppearance.dynamic(true);
        MusicAppearance.waveMotion(false);
        System.out.println("Music appearance checks passed: " + checks);
    }
}
