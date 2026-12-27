package soundgram.ui;

/** Pure semantic palette. Colors are opaque sRGB; readable pairs meet WCAG 4.5:1. */
public final class MusicPalette {
    public enum Preset {
        AURORA(0xFF50DCCA), INDIGO(0xFF777FE0), AMETHYST(0xFF9565E8),
        SAPPHIRE(0xFF559BFF), EMERALD(0xFF45C88A), AMBER(0xFFE8B45C), MONOCHROME(0xFFD4D7E0);
        public final int color;
        Preset(int color) { this.color = color; }
    }

    public final int background, surface, raised, placeholder, primary, secondary;
    public final int accent, accentText, onAccent, hover, selection, border, control, gradient;

    public MusicPalette(boolean dark, int themeBackground, int themeSurface, int color) {
        background = dark ? 0xFF000000 : luminance(themeBackground) >= .5 ? blend(themeBackground, 0xFFFFE5BB, .22) : 0xFFF9F5ED;
        surface = dark ? 0xFF171719 : luminance(themeSurface) >= .5 ? opaque(themeSurface) : 0xFFFFFFFF;
        raised = blend(surface, dark ? 0xFFFFFFFF : 0xFF000000, .035);
        placeholder = blend(surface, dark ? 0xFFFFFFFF : 0xFF000000, .08);
        accent = opaque(color);
        selection = blend(surface, accent, .12);
        gradient = blend(background, accent, .045);
        int darkest = background, lightest = background;
        for (int candidate : new int[]{surface, raised, placeholder, selection, gradient}) {
            if (luminance(candidate) < luminance(darkest)) darkest = candidate;
            if (luminance(candidate) > luminance(lightest)) lightest = candidate;
        }
        primary = readable(dark ? 0xFFF5F5FA : 0xFF171921, darkest, lightest, 4.5);
        secondary = readable(dark ? 0xFF9699AC : 0xFF626677, darkest, lightest, 4.5);
        accentText = readable(accent, darkest, lightest, 4.5);
        onAccent = contrast(0xFF000000, accent) >= contrast(0xFFFFFFFF, accent) ? 0xFF000000 : 0xFFFFFFFF;
        hover = blend(accent, onAccent == 0xFF000000 ? 0xFFFFFFFF : 0xFF000000, .08);
        border = blend(surface, primary, .18);
        control = readable(secondary, darkest, lightest, 3);
    }

    public static int opaque(int color) { return color | 0xFF000000; }

    public static int blend(int start, int end, double fraction) {
        int result = 0xFF000000;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int a = start >> shift & 255, b = end >> shift & 255;
            result |= ((int) Math.round(a + (b - a) * fraction)) << shift;
        }
        return result;
    }

    private static double luminance(int color) {
        double result = 0;
        double[] weights = {.2126, .7152, .0722};
        for (int i = 0; i < 3; i++) {
            double channel = (color >> (16 - 8 * i) & 255) / 255.0;
            result += weights[i] * (channel <= .04045 ? channel / 12.92 : Math.pow((channel + .055) / 1.055, 2.4));
        }
        return result;
    }

    public static double contrast(int first, int second) {
        double a = luminance(first), b = luminance(second);
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    }

    public static int readable(int color, int firstBackground, int secondBackground, double ratio) {
        int light = 0xFFFFFFFF, dark = 0xFF000000;
        int target = Math.min(contrast(light, firstBackground), contrast(light, secondBackground))
                >= Math.min(contrast(dark, firstBackground), contrast(dark, secondBackground)) ? light : dark;
        for (int step = 0; step <= 100; step++) {
            int candidate = blend(color, target, step / 100.0);
            if (contrast(candidate, firstBackground) >= ratio && contrast(candidate, secondBackground) >= ratio) return candidate;
        }
        return target;
    }
}
