package soundgram.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Build;
import android.view.View;
import android.view.accessibility.AccessibilityManager;

/** Decorative motion only. Never samples audio or runs while its screen is inactive. */
public final class AuroraMotionView extends AuroraWaveView {
    private boolean screenVisible, motionEnabled;
    private ValueAnimator motion;
    private final AccessibilityManager accessibility;
    private final AccessibilityManager.TouchExplorationStateChangeListener exploration = enabled -> updateMotion();

    public AuroraMotionView(Context context) {
        super(context);
        accessibility = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                if (accessibility != null) accessibility.addTouchExplorationStateChangeListener(exploration);
                updateMotion();
            }
            @Override public void onViewDetachedFromWindow(View view) {
                if (accessibility != null) accessibility.removeTouchExplorationStateChangeListener(exploration);
                stopMotion();
            }
        });
    }

    public void setScreenVisible(boolean visible) { screenVisible = visible; updateMotion(); }
    public void setMotionEnabled(boolean enabled) { motionEnabled = enabled; updateMotion(); }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateMotion();
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        updateMotion();
    }
    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateMotion();
    }

    private void updateMotion() {
        boolean allowed = screenVisible && motionEnabled && isAttachedToWindow() && isShown()
                && getWindowVisibility() == VISIBLE && hasWindowFocus()
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())
                && (accessibility == null || !accessibility.isTouchExplorationEnabled());
        if (!allowed) { stopMotion(); return; }
        if (motion != null) return;
        motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setDuration(8000);
        motion.setRepeatCount(ValueAnimator.INFINITE);
        motion.setRepeatMode(ValueAnimator.REVERSE);
        motion.addUpdateListener(animation -> {
            float phase = animation.getAnimatedFraction();
            setPhase(phase);
            setTranslationY(org.telegram.messenger.AndroidUtilities.dp(3) * (phase * 2 - 1));
            setAlpha(.82f + phase * .18f);
        });
        motion.start();
    }

    private void stopMotion() {
        if (motion != null) { motion.cancel(); motion = null; }
        setTranslationY(0);
        setAlpha(1);
    }
}
