package soundgram.ui;

import android.view.View;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import java.util.LinkedHashMap;
import java.util.Map;

/** View-owned bindings subscribe only while attached. No screen reconstruction or global theme writes. */
final class MusicThemeBinding implements View.OnAttachStateChangeListener, NotificationCenter.NotificationCenterDelegate {
    private final Map<String, Runnable> updates = new LinkedHashMap<>();
    private boolean observing;

    static void bind(View view, String property, Runnable update) {
        MusicThemeBinding binding = (MusicThemeBinding) view.getTag(R.id.velora_music_theme_binding);
        if (binding == null) {
            binding = new MusicThemeBinding();
            view.setTag(R.id.velora_music_theme_binding, binding);
            view.addOnAttachStateChangeListener(binding);
        }
        binding.updates.put(property, update);
        SoundGramDesignTokens.updateColors();
        update.run();
        if (view.isAttachedToWindow()) binding.onViewAttachedToWindow(view);
    }

    @Override public void onViewAttachedToWindow(View view) {
        if (observing) return;
        observing = true;
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.musicAppearanceChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewTheme);
        refresh();
    }

    @Override public void onViewDetachedFromWindow(View view) {
        observing = false;
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.musicAppearanceChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewTheme);
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) { refresh(); }

    private void refresh() {
        SoundGramDesignTokens.updateColors();
        for (Runnable update : new java.util.ArrayList<>(updates.values())) update.run();
    }
}
