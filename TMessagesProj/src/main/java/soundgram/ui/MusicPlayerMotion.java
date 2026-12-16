package soundgram.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityManager;

/** Finite UI transitions only while visible, interactive and permitted by accessibility settings. */
public final class MusicPlayerMotion {
    private MusicPlayerMotion() {}
    public static boolean allowed(View view) {
        if (!view.isAttachedToWindow() || !view.isShown() || !view.hasWindowFocus()) return false;
        Context context = view.getContext();
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        AccessibilityManager accessibility = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        boolean animations = Build.VERSION.SDK_INT >= 26 ? ValueAnimator.areAnimatorsEnabled()
                : Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0;
        return animations && (power == null || power.isInteractive())
                && (accessibility == null || !accessibility.isTouchExplorationEnabled());
    }
}
