package soundgram.music;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import soundgram.music.wave.WaveRecommendationMode;
import soundgram.ui.AuroraMotionView;
import soundgram.ui.MusicAppearance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;

public final class AuroraWaveTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void call(Object target, String name) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name); method.setAccessible(true); method.invoke(target);
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        AuroraWaveFragment screen = new AuroraWaveFragment(0);
        try {
            screen.createView(ApplicationLoader.applicationContext);
            screen.onResume();
            check(SmartRadioEngine.preparations == 0 && WavePlayback.starts == 0, "opening/restoring never prepares or plays");
            Map<TextView, WaveRecommendationMode> modes = (Map<TextView, WaveRecommendationMode>) field(screen, "modeButtons");
            Map<TextView, String> genres = (Map<TextView, String>) field(screen, "genreCards");
            check(modes.entrySet().stream().filter(e -> e.getValue() == WaveRecommendationMode.FAVORITES || e.getValue() == WaveRecommendationMode.FAMILIAR).allMatch(e -> e.getKey().visibility == View.GONE), "unsupported modes are hidden");
            modes.entrySet().stream().filter(e -> e.getValue() == WaveRecommendationMode.DISCOVERY).findFirst().get().getKey().performClick();
            genres.entrySet().stream().filter(e -> e.getValue().equals("рок")).findFirst().get().getKey().performClick();
            check(SmartRadioEngine.preparations == 0 && WavePlayback.starts == 0, "browsing modes/genres changes drafts only");
            call(screen, "restoreSelection");
            check(field(screen, "draftGenre").equals("инди") && field(screen, "draftMode") == WaveRecommendationMode.MY_WAVE, "Cancel restores both confirmed settings");
            modes.entrySet().stream().filter(e -> e.getValue() == WaveRecommendationMode.VARIETY).findFirst().get().getKey().performClick();
            call(screen, "applySelection");
            check(SmartRadioEngine.preparations == 1 && SmartRadioEngine.mode == WaveRecommendationMode.VARIETY && WavePlayback.starts == 0, "Apply confirms mode without playback");
            SmartRadioEngine.fail = true;
            modes.entrySet().stream().filter(e -> e.getValue() == WaveRecommendationMode.DISCOVERY).findFirst().get().getKey().performClick();
            int errors = android.widget.Toast.errors;
            call(screen, "applySelection");
            check(android.widget.Toast.errors == errors + 1 && field(screen, "draftMode") == WaveRecommendationMode.DISCOVERY && SmartRadioEngine.mode == WaveRecommendationMode.VARIETY, "failed Apply keeps draft and shows feedback");
            SmartRadioEngine.fail = false;
            screen.onPause(); screen.onResume();
            check(field(screen, "draftMode") == WaveRecommendationMode.VARIETY && SmartRadioEngine.preparations == 1, "reopen restores confirmed mode without another preparation");
            AuroraMotionView art = (AuroraMotionView) field(screen, "artwork");
            art.attach();
            check(ValueAnimator.running == 1, "only the visible hero animates");
            AccessibilityManager.instance.explore(true);
            check(ValueAnimator.running == 0, "enabling TalkBack immediately stops visible motion");
            AccessibilityManager.instance.explore(false);
            screen.onPause();
            check(ValueAnimator.running == 0 && AndroidUtilities.delayed.isEmpty() && art.alpha == 1 && art.translation == 0, "pause stops motion and status polling with static fallback");
            screen.onResume();
            check(ValueAnimator.running == 1, "resume restarts visible motion");
            art.setMotionEnabled(false);
            check(ValueAnimator.running == 0, "explicit disable stops motion");
            ValueAnimator.enabled = false; art.setMotionEnabled(true);
            check(ValueAnimator.running == 0, "system animation disable uses static fallback");
            ValueAnimator.enabled = true; AccessibilityManager.instance.exploration = true; art.setScreenVisible(true);
            check(ValueAnimator.running == 0, "TalkBack uses static decoration");
            AccessibilityManager.instance.exploration = false; art.setScreenVisible(true);
            art.onWindowFocusChanged(false);
            check(ValueAnimator.running == 0, "loss of window focus stops motion");
            art.onWindowFocusChanged(true); art.setVisibility(View.GONE);
            check(ValueAnimator.running == 0, "hidden artwork stops motion");
            art.setVisibility(View.VISIBLE); art.detach();
            check(ValueAnimator.running == 0, "detach releases animation");
            MusicAppearance.waveMotion(false); screen.onPause(); screen.onResume(); art.attach();
            check(ValueAnimator.running == 0 && !MusicAppearance.isWaveMotionEnabled(), "saved disable option survives screen restoration");
            UserConfig.uid = 999;
            call(screen, "applySelection"); call(screen, "togglePlayback");
            check(SmartRadioEngine.preparations == 1 && WavePlayback.starts == 0, "stale user screen cannot mutate another user's preferences or playback");
        } finally { screen.onPause(); screen.onFragmentDestroy(); }
        check(ValueAnimator.running == 0 && AndroidUtilities.delayed.isEmpty(), "destroy leaves no animation or status callbacks");
        System.out.println("D05 Wave screen/motion checks passed: " + checks);
    }
}
