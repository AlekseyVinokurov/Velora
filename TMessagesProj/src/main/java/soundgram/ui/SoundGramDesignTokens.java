package soundgram.ui;

import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import androidx.core.graphics.ColorUtils;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;

/** Semantic Velora music tokens backed by Telegram themes and music appearance preferences. */
public class SoundGramDesignTokens {
    private static final MusicPalette DEFAULT_PALETTE = new MusicPalette(true, 0, 0, MusicPalette.Preset.AURORA.color);
    public static int COLOR_BG = DEFAULT_PALETTE.background;
    public static int COLOR_SURFACE_1 = DEFAULT_PALETTE.surface;
    public static int COLOR_SURFACE_2 = DEFAULT_PALETTE.raised;
    public static int COLOR_SURFACE_3 = DEFAULT_PALETTE.placeholder;
    public static int COLOR_LINE = DEFAULT_PALETTE.border;
    public static int COLOR_LINE_STRONG = DEFAULT_PALETTE.control;
    public static int COLOR_TEXT = DEFAULT_PALETTE.primary;
    public static int COLOR_TEXT_2 = DEFAULT_PALETTE.secondary;
    public static int COLOR_TEXT_SECONDARY = DEFAULT_PALETTE.secondary;
    public static int COLOR_TEXT_MUTED = DEFAULT_PALETTE.secondary;
    public static int COLOR_TEXT_DIM = DEFAULT_PALETTE.secondary;
    public static int COLOR_ACCENT = DEFAULT_PALETTE.accent;
    public static int COLOR_ACCENT_HOVER = DEFAULT_PALETTE.hover;
    public static int COLOR_ON_ACCENT = DEFAULT_PALETTE.onAccent;

    public static boolean isTooClose(int c1, int c2) {
        if (c1 == c2) return true;
        float lum1 = (float) ColorUtils.calculateLuminance(c1);
        float lum2 = (float) ColorUtils.calculateLuminance(c2);
        return Math.abs(lum1 - lum2) < 0.035f;
    }

    public static int ensureContrast(int color, int bg, float minDiff) {
        if (color == 0 || isTooClose(color, bg)) {
            boolean dark = AndroidUtilities.computePerceivedBrightness(bg) < 0.5f;
            if (dark) {
                return ColorUtils.blendARGB(bg, Color.WHITE, Math.max(0.09f, minDiff * 2.5f));
            } else {
                return ColorUtils.blendARGB(bg, Color.BLACK, Math.max(0.07f, minDiff * 2.0f));
            }
        }
        return color;
    }

    public static final int SPACE_XS = 4, SPACE_SM = 8, SPACE_MD = 12, SPACE_LG = 16, SPACE_XL = 20, SPACE_XXL = 24;
    public static final int RADIUS_CONTROL = 8, RADIUS_ARTWORK = 14, RADIUS_CARD = 18, RADIUS_BUTTON = 22;
    public static final int TYPE_CAPTION = 12, TYPE_BODY = 14, TYPE_SUBTITLE = 16, TYPE_SECTION = 20, TYPE_TITLE = 28;
    public static final int PLAYER_OPEN_MS = 420, PLAYER_CLOSE_MS = 320;
    public static final int DURATION_PRESS = 70, DURATION_COLOR = 180, DURATION_NAVIGATION = 200, DURATION_REVEAL = 280;
    public static final String FONT_BODY = "fonts/rregular.ttf", FONT_EMPHASIS = "fonts/rmedium.ttf";

    public static int miniPlayerHeight() {
        float scale = org.telegram.messenger.ApplicationLoader.applicationContext.getResources().getConfiguration().fontScale;
        return Math.max(76, (int) Math.ceil(40 + (TYPE_BODY + TYPE_CAPTION) * scale * 1.3f));
    }

    public static int homeCardHeight() {
        float scale = org.telegram.messenger.ApplicationLoader.applicationContext.getResources().getConfiguration().fontScale;
        return Math.max(186, (int) Math.ceil(134 + Math.max(24, TYPE_BODY * scale * 1.5f)
                + Math.max(20, TYPE_CAPTION * scale * 1.5f)));
    }

    public static final int HOME_ARTWORK = 132, HOME_ARTIST_ARTWORK = 104, HOME_TRACK_ARTWORK = 56;

    public static int homeGridColumns(android.content.Context context) {
        android.content.res.Configuration config = context.getResources().getConfiguration();
        return config.fontScale >= 1.5f || config.screenWidthDp < 360 ? 1 : 2;
    }

    public static int homeTrackHeight() {
        float scale = org.telegram.messenger.ApplicationLoader.applicationContext.getResources().getConfiguration().fontScale;
        return Math.max(80, (int) Math.ceil(SPACE_XXL + (TYPE_BODY + TYPE_CAPTION) * 2 * scale * 1.4f));
    }

    public static int homeArtworkCardHeight(int artwork) {
        return artwork + homeTrackHeight();
    }

    public static Drawable makeHomeCardDrawable() {
        MusicPalette p = MusicAppearance.palette();
        return Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(RADIUS_CARD), p.surface, p.selection);
    }

    public static GradientDrawable makeHomeHeroDrawable() {
        MusicPalette p = MusicAppearance.palette();
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{p.gradient, p.surface});
        drawable.setCornerRadius(AndroidUtilities.dp(SPACE_XXL));
        drawable.setStroke(AndroidUtilities.dp(1), p.border);
        return drawable;
    }

    public static int COLOR_SELECTION = DEFAULT_PALETTE.selection;
    public static int COLOR_CONTROL = DEFAULT_PALETTE.control;
    public static int COLOR_GRADIENT = DEFAULT_PALETTE.gradient;
    public static int COLOR_ACCENT_TEXT = DEFAULT_PALETTE.accentText;

    private static MusicPalette appliedPalette;

    public static void updateColors() {
        MusicPalette p = MusicAppearance.palette();
        if (p == appliedPalette) return;
        appliedPalette = p;
        COLOR_BG = p.background;
        COLOR_SURFACE_1 = p.surface;
        COLOR_SURFACE_2 = p.raised;
        COLOR_SURFACE_3 = p.placeholder;
        COLOR_TEXT = p.primary;
        COLOR_TEXT_2 = COLOR_TEXT_SECONDARY = COLOR_TEXT_MUTED = COLOR_TEXT_DIM = p.secondary;
        COLOR_LINE = p.border;
        COLOR_LINE_STRONG = p.control;
        COLOR_ACCENT = p.accent;
        COLOR_ACCENT_TEXT = p.accentText;
        COLOR_ACCENT_HOVER = p.hover;
        COLOR_ON_ACCENT = p.onAccent;
        COLOR_SELECTION = p.selection;
        COLOR_CONTROL = p.control;
        COLOR_GRADIENT = p.gradient;
    }

    /** Translate music widget theme keys without mutating the global Telegram theme. */
    public static int themeColor(int key) {
        updateColors();
        if (key == Theme.key_windowBackgroundWhite) return COLOR_BG;
        if (key == Theme.key_dialogBackground || key == Theme.key_chat_inBubble || key == Theme.key_windowBackgroundGray) return COLOR_SURFACE_1;
        if (key == Theme.key_graySection) return COLOR_SURFACE_3;
        if (key == Theme.key_windowBackgroundWhiteBlackText || key == Theme.key_dialogTextBlack) return COLOR_TEXT;
        if (key == Theme.key_windowBackgroundWhiteGrayText || key == Theme.key_dialogTextGray || key == Theme.key_dialogIcon || key == Theme.key_windowBackgroundWhiteGrayIcon) return COLOR_TEXT_SECONDARY;
        if (key == Theme.key_featuredStickers_addButton || key == Theme.key_chats_actionBackground) return COLOR_ACCENT;
        if (key == Theme.key_windowBackgroundWhiteBlueHeader) return COLOR_ACCENT_TEXT;
        if (key == Theme.key_chats_actionIcon) return COLOR_ON_ACCENT;
        if (key == Theme.key_featuredStickers_buttonText) return COLOR_ON_ACCENT;
        if (key == Theme.key_divider) return COLOR_LINE;
        if (key == Theme.key_listSelector) return COLOR_SELECTION;
        if (key == Theme.key_player_actionBarTitle) return COLOR_TEXT;
        if (key == Theme.key_player_actionBarSubtitle || key == Theme.key_player_time) return COLOR_TEXT_SECONDARY;
        if (key == Theme.key_player_button || key == Theme.key_inappPlayerClose) return COLOR_CONTROL;
        if (key == Theme.key_player_progress || key == Theme.key_featuredStickers_addButtonPressed) return COLOR_ACCENT_TEXT;
        return Theme.getColor(key);
    }

    public enum TextRole { PRIMARY, SECONDARY, ACCENT, ON_ACCENT }

    public static void text(android.widget.TextView view, TextRole role) {
        text(view, () -> role == TextRole.PRIMARY ? getTextColor() : role == TextRole.SECONDARY
                ? getText2Color() : role == TextRole.ACCENT ? MusicAppearance.palette().accentText : getOnAccentColor());
    }

    public static void text(android.widget.TextView view, java.util.function.IntSupplier color) {
        org.telegram.ui.ActionBar.ThemeDescription description = new org.telegram.ui.ActionBar.ThemeDescription(
                view, org.telegram.ui.ActionBar.ThemeDescription.FLAG_TEXTCOLOR, null, (Paint) null, null, null, 0);
        MusicThemeBinding.bind(view, "text", () -> {
            int value = color.getAsInt();
            description.setColor(value == COLOR_ACCENT ? COLOR_ACCENT_TEXT : value, false, false);
        });
    }

    public static void icon(android.widget.ImageView view, java.util.function.IntSupplier color) {
        org.telegram.ui.ActionBar.ThemeDescription description = new org.telegram.ui.ActionBar.ThemeDescription(
                view, org.telegram.ui.ActionBar.ThemeDescription.FLAG_IMAGECOLOR, null, (Paint) null, null, null, 0);
        MusicThemeBinding.bind(view, "icon", () -> {
            int value = color.getAsInt();
            description.setColor(value == COLOR_ACCENT ? COLOR_ACCENT_TEXT : value, false, false);
        });
    }

    public static void background(android.view.View view, java.util.function.Supplier<Drawable> drawable) {
        MusicThemeBinding.bind(view, "background", () -> view.setBackground(drawable.get()));
    }

    public static void refreshWithTheme(android.view.View view, Runnable refresh) {
        MusicThemeBinding.bind(view, "custom", refresh);
    }

    public static GradientDrawable makeSelectionDrawable(boolean active) {
        MusicPalette palette = MusicAppearance.palette();
        return makeAsymmetricDrawable(active ? palette.selection : palette.surface,
                active ? palette.control : palette.border, 1, RADIUS_CARD, RADIUS_CARD, RADIUS_CARD, RADIUS_CARD);
    }

    public static GradientDrawable makeBackgroundDrawable() {
        updateColors();
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{COLOR_GRADIENT, COLOR_BG});
    }

    public static Drawable getSelectorDrawable() {
        return Theme.createSelectorDrawable(MusicAppearance.palette().selection, 2);
    }

    public static Drawable getCircleSelectorDrawable() {
        int sel = MusicAppearance.palette().selection;
        if (sel == 0) sel = 0x22888888;
        return Theme.createSelectorDrawable(sel, 1);
    }

    // ── Dynamic Telegram Theme Inherited Colors ───────────────────────────────
    public static int getBgColor() {
        updateColors();
        return COLOR_BG;
    }

    public static int getSurface1Color() {
        updateColors();
        return COLOR_SURFACE_1;
    }

    public static int getSurface2Color() {
        updateColors();
        return COLOR_SURFACE_2;
    }

    public static int getSurface3Color() {
        updateColors();
        return COLOR_SURFACE_3;
    }

    public static int getLineColor() {
        updateColors();
        return COLOR_LINE;
    }

    public static int getTextColor() {
        updateColors();
        return COLOR_TEXT;
    }

    public static int getText2Color() {
        updateColors();
        return COLOR_TEXT_2;
    }

    public static int getTextMutedColor() {
        updateColors();
        return COLOR_TEXT_MUTED;
    }

    public static int getTextDimColor() {
        updateColors();
        return COLOR_TEXT_DIM;
    }

    public static int getAccentColor() {
        updateColors();
        return COLOR_ACCENT;
    }

    public static int getOnAccentColor() {
        updateColors();
        return COLOR_ON_ACCENT;
    }

    public static int getLineStrongColor() {
        updateColors();
        return COLOR_LINE_STRONG;
    }

    public static boolean isDark() {
        updateColors();
        return Theme.isCurrentThemeDark();
    }

    public static int getPlaylistCardColor() {
        updateColors();
        return COLOR_SURFACE_1;
    }

    public static int resolvePlaylistCardColor(int tintColor) {
        updateColors();
        return COLOR_SURFACE_1;
    }

    public static GradientDrawable makePlaylistCardDrawable(float tl, float tr, float br, float bl) {
        return makePlaylistCardDrawable(tl, tr, br, bl, 0);
    }

    public static GradientDrawable makePlaylistCardDrawable(float tl, float tr, float br, float bl, int tintColor) {
        int color = resolvePlaylistCardColor(tintColor);
        int strokeColor = isDark() ? getLineStrongColor() : ColorUtils.blendARGB(getBgColor(), Color.BLACK, 0.09f);
        return makeAsymmetricDrawable(color, strokeColor, 0.75f, tl, tr, br, bl);
    }

    public static GradientDrawable makeAsymmetricDrawable(int color, float tl, float tr, float br, float bl) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadii(new float[]{
                AndroidUtilities.dp(tl), AndroidUtilities.dp(tl),
                AndroidUtilities.dp(tr), AndroidUtilities.dp(tr),
                AndroidUtilities.dp(br), AndroidUtilities.dp(br),
                AndroidUtilities.dp(bl), AndroidUtilities.dp(bl)
        });
        return gd;
    }

    public static GradientDrawable makeAsymmetricDrawable(int color, int strokeColor, float strokeWidthDp, float tl, float tr, float br, float bl) {
        GradientDrawable gd = makeAsymmetricDrawable(color, tl, tr, br, bl);
        if (strokeWidthDp > 0) {
            gd.setStroke(AndroidUtilities.dp(strokeWidthDp), strokeColor);
        }
        return gd;
    }

    public static GradientDrawable makePillDrawable(int color, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(AndroidUtilities.dp(radiusDp));
        return gd;
    }

    public static GradientDrawable makeCardDrawable() {
        return makeAsymmetricDrawable(getSurface1Color(), getLineColor(), 0.75f, RADIUS_CARD, RADIUS_CARD, RADIUS_CARD, RADIUS_CARD);
    }

    public static GradientDrawable makeMainPlaylistCardDrawable() {
        return makeAsymmetricDrawable(getSurface1Color(), getLineColor(), 0.75f, 4, 4, 4, 56);
    }

    public static GradientDrawable makeTallCardDrawable() {
        return makeAsymmetricDrawable(getSurface1Color(), getLineColor(), 0.75f, 56, 4, 4, 4);
    }

    public static GradientDrawable makeAccentChatCardDrawable() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(getAccentColor());
        gd.setCornerRadii(new float[]{
                AndroidUtilities.dp(4), AndroidUtilities.dp(4),
                AndroidUtilities.dp(40), AndroidUtilities.dp(40),
                AndroidUtilities.dp(4), AndroidUtilities.dp(4),
                AndroidUtilities.dp(4), AndroidUtilities.dp(4)
        });
        return gd;
    }

    public static Drawable makeChipDrawable(boolean active) {
        GradientDrawable gd = new GradientDrawable();
        if (active) {
            gd.setColor(getAccentColor());
            gd.setStroke(AndroidUtilities.dp(1), MusicAppearance.palette().control);
        } else {
            gd.setColor(getSurface1Color());
            gd.setStroke(AndroidUtilities.dp(0.75f), getLineStrongColor());
        }
        gd.setCornerRadius(AndroidUtilities.dp(999));
        return gd;
    }

    public static GradientDrawable makeMiniPlayerDrawable() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(getSurface2Color());
        gd.setCornerRadius(AndroidUtilities.dp(RADIUS_CARD));
        gd.setStroke(AndroidUtilities.dp(0.75f), getLineColor());
        return gd;
    }

    public static GradientDrawable makePlayButtonDrawable() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(getAccentColor());
        gd.setCornerRadius(AndroidUtilities.dp(RADIUS_BUTTON));
        gd.setStroke(AndroidUtilities.dp(1), MusicAppearance.palette().control);
        return gd;
    }

    // ── Formatting ─────────────────────────────────────────────────────────────
    public static String formatTracksCount(int count) {
        int rem10 = count % 10;
        int rem100 = count % 100;
        if (rem100 >= 11 && rem100 <= 19) {
            return count + " треков";
        }
        if (rem10 == 1) {
            return count + " трек";
        }
        if (rem10 >= 2 && rem10 <= 4) {
            return count + " трека";
        }
        return count + " треков";
    }

    public static String formatDuration(int totalSeconds) {
        int totalMins = totalSeconds / 60;
        int hours = totalMins / 60;
        int mins = totalMins % 60;
        if (hours > 0) {
            return hours + " ч " + mins + " мин";
        } else {
            return mins + " мин";
        }
    }
}
