package soundgram.music;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AudioPlayerAlert;
import org.telegram.ui.Components.LayoutHelper;
import soundgram.music.wave.WaveHistoryDao;
import soundgram.music.wave.WavePreferences;
import soundgram.music.wave.WaveRecommendationMode;
import soundgram.ui.AuroraMotionView;
import soundgram.ui.MusicAppearance;
import soundgram.ui.RadioGenreScaleView;
import soundgram.ui.SoundGramDesignTokens;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Dedicated Wave controls. Browsing changes drafts only; Apply confirms without playback. */
public final class AuroraWaveFragment extends BaseFragment {
    private final long userId;
    private final ExecutorService historyWorker = Executors.newSingleThreadExecutor();
    private final Map<TextView, String> genreCards = new LinkedHashMap<>();
    private final Map<TextView, WaveRecommendationMode> modeButtons = new LinkedHashMap<>();
    private String draftGenre;
    private WaveRecommendationMode draftMode;
    private TextView playback, status, selection, nowPlaying;
    private MessageObject displayedTrack;
    private AuroraMotionView artwork;
    private android.widget.SeekBar energy;
    private WavePreferences preferences = WavePreferences.empty();
    private boolean active, destroyed, failed;
    private final Runnable refresh = this::renderPlayback;
    private static final int[] GENRE_LABELS = {R.string.sg_wave_genre_ambient, R.string.sg_wave_genre_lofi,
            R.string.sg_wave_genre_classical, R.string.sg_wave_genre_jazz, R.string.sg_wave_genre_blues,
            R.string.sg_wave_genre_indie, R.string.sg_wave_genre_synthwave, R.string.sg_wave_genre_pop,
            R.string.sg_wave_genre_kpop, R.string.sg_wave_genre_electronic, R.string.sg_wave_genre_hiphop,
            R.string.sg_wave_genre_rap, R.string.sg_wave_genre_emorap, R.string.sg_wave_genre_hyperpop,
            R.string.sg_wave_genre_rock, R.string.sg_wave_genre_alternative, R.string.sg_wave_genre_postpunk,
            R.string.sg_wave_genre_phonk, R.string.sg_wave_genre_metal};

    public AuroraWaveFragment(int account) {
        setCurrentAccount(account);
        userId = UserConfig.getInstance(account).getClientUserId();
    }
    private boolean sameUser() { return userId > 0 && userId == UserConfig.getInstance(currentAccount).getClientUserId(); }
    private String text(int id) { return LocaleController.getString(id); }

    @Override public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(text(R.string.sg_home_wave));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        FrameLayout root = new FrameLayout(context);
        SoundGramDesignTokens.background(root, SoundGramDesignTokens::makeBackgroundDrawable);
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int gap = AndroidUtilities.dp(SoundGramDesignTokens.SPACE_LG);
        content.setPadding(gap, gap, gap, gap);
        scroll.addView(content);
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        LinearLayout hero = new LinearLayout(context);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(gap, gap, gap, gap);
        SoundGramDesignTokens.background(hero, SoundGramDesignTokens::makeHomeHeroDrawable);
        content.addView(hero, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        TextView heading = label(context, text(R.string.sg_home_wave), SoundGramDesignTokens.TYPE_TITLE);
        heading.setTypeface(AndroidUtilities.bold());
        ViewCompat.setAccessibilityHeading(heading, true);
        hero.addView(heading);
        nowPlaying = label(context, text(R.string.sg_home_wave_description), SoundGramDesignTokens.TYPE_BODY);
        hero.addView(nowPlaying);
        artwork = new AuroraMotionView(context);
        hero.addView(artwork, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 112));
        selection = label(context, "", SoundGramDesignTokens.TYPE_SUBTITLE);
        hero.addView(selection);
        playback = action(context, "", this::togglePlayback);
        playback.setMinimumHeight(AndroidUtilities.dp(64));
        hero.addView(playback, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        status = label(context, "", SoundGramDesignTokens.TYPE_BODY);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        hero.addView(status);
        content.addView(label(context, text(R.string.sg_wave_modes), SoundGramDesignTokens.TYPE_SECTION));
        HorizontalScrollView modes = new HorizontalScrollView(context);
        modes.setHorizontalScrollBarEnabled(false);
        LinearLayout modeRow = new LinearLayout(context);
        for (WaveRecommendationMode mode : WaveRecommendationMode.values()) {
            TextView button = action(context, text(modeLabel(mode)), () -> { draftMode = mode; renderSelection(); });
            modeButtons.put(button, mode);
            modeRow.addView(button, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 4, 8, 8));
        }
        modes.addView(modeRow);
        content.addView(modes);
        content.addView(label(context, text(R.string.sg_wave_mode_hint), SoundGramDesignTokens.TYPE_CAPTION));
        TextView genres = label(context, text(R.string.sg_home_genre_hint), SoundGramDesignTokens.TYPE_SECTION);
        ViewCompat.setAccessibilityHeading(genres, true);
        content.addView(genres);
        addGenreCards(context, content);
        addEnergyControl(context, content);
        // Vertical actions remain reachable at large font sizes and never compress each other.
        content.addView(action(context, text(R.string.sg_wave_apply), this::applySelection));
        content.addView(action(context, text(R.string.sg_wave_cancel), this::restoreSelection));
        Switch motion = new Switch(context);
        motion.setText(text(R.string.sg_wave_motion));
        motion.setTextSize(SoundGramDesignTokens.TYPE_BODY);
        motion.setMinHeight(AndroidUtilities.dp(56));
        motion.setChecked(MusicAppearance.isWaveMotionEnabled());
        SoundGramDesignTokens.text(motion, SoundGramDesignTokens.TextRole.PRIMARY);
        SoundGramDesignTokens.refreshWithTheme(motion, () -> {
            motion.setThumbTintList(android.content.res.ColorStateList.valueOf(SoundGramDesignTokens.COLOR_CONTROL));
            motion.setTrackTintList(android.content.res.ColorStateList.valueOf(SoundGramDesignTokens.COLOR_SELECTION));
        });
        motion.setOnClickListener(v -> {
            MusicAppearance.waveMotion(motion.isChecked());
            artwork.setMotionEnabled(motion.isChecked());
        });
        content.addView(motion);
        content.addView(label(context, text(R.string.sg_wave_motion_hint), SoundGramDesignTokens.TYPE_CAPTION));
        ChannelMusicFragment.MiniPlayerView mini = new ChannelMusicFragment.MiniPlayerView(context, this);
        root.addView(mini, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, SoundGramDesignTokens.miniPlayerHeight(), Gravity.BOTTOM));
        int bottom = AndroidUtilities.navigationBarHeight;
        scroll.setPadding(0, 0, 0, bottom + AndroidUtilities.dp(SoundGramDesignTokens.miniPlayerHeight() + 24));
        FrameLayout.LayoutParams miniParams = (FrameLayout.LayoutParams) mini.getLayoutParams();
        miniParams.bottomMargin = bottom;
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) mini.getLayoutParams();
            params.bottomMargin = bars.bottom;
            params.leftMargin = bars.left;
            params.rightMargin = bars.right;
            mini.setLayoutParams(params);
            scroll.setPadding(bars.left, 0, bars.right, bars.bottom + AndroidUtilities.dp(SoundGramDesignTokens.miniPlayerHeight() + 24));
            return insets;
        });
        fragmentView = root;
        restoreSelection();
        return root;
    }

    private void addGenreCards(Context context, LinearLayout content) {
        int columns = SoundGramDesignTokens.homeGridColumns(context);
        LinearLayout row = null;
        for (int i = 0; i < RadioGenreScaleView.GENRES.length; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(context);
                content.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            }
            String genre = RadioGenreScaleView.GENRES[i];
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            soundgram.ui.AuroraWaveView decoration = new soundgram.ui.AuroraWaveView(context);
            card.addView(decoration, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40));
            TextView button = action(context, text(GENRE_LABELS[i]), () -> { draftGenre = genre; renderSelection(); });
            button.setMinHeight(AndroidUtilities.dp(56));
            card.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            card.setOnClickListener(v -> { draftGenre = genre; renderSelection(); });
            SoundGramDesignTokens.background(card, SoundGramDesignTokens::makeHomeHeroDrawable);
            genreCards.put(button, genre);
            row.addView(card, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 4, 4, 4, 4));
        }
    }

    private void addEnergyControl(Context context, LinearLayout content) {
        content.addView(label(context, text(R.string.sg_home_mood), SoundGramDesignTokens.TYPE_BODY));
        energy = new android.widget.SeekBar(context);
        energy.setMax(100);
        energy.setContentDescription(text(R.string.sg_home_mood));
        SoundGramDesignTokens.refreshWithTheme(energy, () -> {
            android.content.res.ColorStateList tint = android.content.res.ColorStateList.valueOf(SoundGramDesignTokens.COLOR_CONTROL);
            energy.setProgressTintList(tint);
            energy.setThumbTintList(tint);
        });
        energy.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int value, boolean fromUser) {
                if (!fromUser || !sameUser()) return;
                float progress = value / 100f;
                int label = progress < .25f ? R.string.sg_mood_calm : progress < .5f ? R.string.sg_mood_steady
                        : progress < .75f ? R.string.sg_mood_energetic : R.string.sg_mood_max;
                SmartRadioEngine.setMood(currentAccount, text(label), progress);
                if (!bar.isPressed()) SmartRadioEngine.saveSettings(currentAccount);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) { if (sameUser()) SmartRadioEngine.saveSettings(currentAccount); }
        });
        content.addView(energy, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
    }

    private TextView label(Context context, String value, int size) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));
        SoundGramDesignTokens.text(view, SoundGramDesignTokens.TextRole.PRIMARY);
        return view;
    }
    private TextView action(Context context, String title, Runnable click) {
        TextView view = label(context, title, SoundGramDesignTokens.TYPE_BODY);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(AndroidUtilities.dp(48));
        view.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(8), AndroidUtilities.dp(12), AndroidUtilities.dp(8));
        view.setFocusable(true);
        SoundGramDesignTokens.background(view, SoundGramDesignTokens::makeHomeCardDrawable);
        view.setOnClickListener(v -> click.run());
        return view;
    }
    private int modeLabel(WaveRecommendationMode mode) {
        switch (mode) {
            case FAMILIAR: return R.string.sg_wave_mode_familiar;
            case DISCOVERY: return R.string.sg_wave_mode_discovery;
            case FAVORITES: return R.string.sg_wave_mode_favorites;
            case VARIETY: return R.string.sg_wave_mode_variety;
            default: return R.string.sg_home_wave;
        }
    }
    private void loadPreferences() {
        historyWorker.execute(() -> {
            try {
                WavePreferences snapshot = WavePreferences.fromHistory(WaveHistoryDao.getInstance()
                        .readHistory(userId, WavePreferences.HISTORY_LIMIT), System.currentTimeMillis());
                AndroidUtilities.runOnUIThread(() -> {
                    if (destroyed || !sameUser()) return;
                    preferences = snapshot;
                    renderSelection();
                });
            } catch (Exception error) { FileLog.e(error); }
        });
    }
    private void restoreSelection() {
        if (!sameUser()) return;
        SmartRadioEngine.restoreSettings(currentAccount);
        draftGenre = SmartRadioEngine.confirmedGenre(currentAccount);
        draftMode = SmartRadioEngine.confirmedMode(currentAccount);
        if (energy != null) energy.setProgress(Math.round(SmartRadioEngine.currentConfig.moodProgress * 100));
        renderSelection();
        renderPlayback();
    }
    private void renderSelection() {
        if (selection == null || draftGenre == null) return;
        selection.setText(text(modeLabel(draftMode)) + " · " + genreLabel(draftGenre));
        genreCards.forEach((button, genre) -> {
            boolean selected = genre.equalsIgnoreCase(draftGenre);
            button.setText(genreLabel(genre) + (selected ? " ✓" : ""));
            markSelected(button, selected);
        });
        modeButtons.forEach((button, mode) -> {
            button.setVisibility(preferences.supports(mode) ? View.VISIBLE : View.GONE);
            button.setText(text(modeLabel(mode)) + (mode == draftMode ? " ✓" : ""));
            markSelected(button, mode == draftMode);
        });
    }
    private String genreLabel(String genre) {
        for (int i = 0; i < RadioGenreScaleView.GENRES.length; i++)
            if (RadioGenreScaleView.GENRES[i].equalsIgnoreCase(genre)) return text(GENRE_LABELS[i]);
        return genre;
    }
    private void markSelected(TextView button, boolean selected) {
        button.setSelected(selected);
        ViewCompat.setStateDescription(button, selected ? text(R.string.sg_wave_selected) : null);
        SoundGramDesignTokens.background(button, () -> org.telegram.ui.ActionBar.Theme.createSimpleSelectorRoundRectDrawable(
                AndroidUtilities.dp(SoundGramDesignTokens.RADIUS_CARD), selected ? SoundGramDesignTokens.COLOR_SELECTION : SoundGramDesignTokens.getSurface1Color(), SoundGramDesignTokens.COLOR_SELECTION));
    }
    private SmartRadioEngine.WaveCallback callback() {
        return WavePlayback.callback(this::renderPlayback, () -> {
            failed = true;
            if (active) Toast.makeText(getParentActivity(), text(R.string.sg_wave_error), Toast.LENGTH_SHORT).show();
        });
    }
    private void applySelection() {
        if (!sameUser() || draftGenre == null) return;
        if (!preferences.supports(draftMode)) {
            Toast.makeText(getParentActivity(), text(R.string.sg_wave_mode_hint), Toast.LENGTH_SHORT).show();
            return;
        }
        MediaController media = MediaController.getInstance();
        MessageObject playing = media.getPlayingMessageObject();
        boolean reset = SmartRadioEngine.isWaveActive && (SmartRadioEngine.isLoading
                || !media.isPlayingMessage(playing) && !media.isResolvingMusic(playing));
        if (!SmartRadioEngine.prepareWave(currentAccount, draftGenre, draftMode, callback(), this::renderPlayback, reset)) {
            Toast.makeText(getParentActivity(), text(R.string.sg_wave_save_failed), Toast.LENGTH_SHORT).show();
            return;
        }
        failed = false;
        renderPlayback();
    }
    private void togglePlayback() {
        if (!sameUser()) return;
        MediaController media = MediaController.getInstance();
        MessageObject playing = media.getPlayingMessageObject();
        boolean current = SmartRadioEngine.isCurrentWaveSettings(currentAccount)
                || SmartRadioEngine.hasPendingGenre(currentAccount) && SmartRadioEngine.getSessionId(currentAccount) != 0;
        if (current && SmartRadioEngine.isLoading) return;
        if (current && playing != null && playing.currentAccount == currentAccount
                && AudioPlayerAlert.currentSource == AudioPlayerAlert.SOURCE_WAVE
                && (media.isPlayingMessage(playing) || media.isResolvingMusic(playing))) {
            if (media.isMessagePaused()) media.playMessage(playing); else media.pauseMessage(playing);
        } else { failed = false; WavePlayback.start(currentAccount, callback()); }
        renderPlayback();
    }
    private void renderPlayback() {
        AndroidUtilities.cancelRunOnUIThread(refresh);
        if (!active || playback == null || !sameUser()) return;
        boolean pending = SmartRadioEngine.hasPendingGenre(currentAccount);
        boolean loading = SmartRadioEngine.isGenrePreparing(currentAccount)
                || SmartRadioEngine.getSessionId(currentAccount) != 0 && SmartRadioEngine.isLoading;
        MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
        MessageObject local = playing != null && playing.currentAccount == currentAccount && playing.isMusic() ? playing : null;
        if (displayedTrack != local) {
            displayedTrack = local;
            nowPlaying.setText(local == null ? text(R.string.sg_home_wave_description)
                    : local.getMusicTitle() + " · " + local.getMusicAuthor());
        }
        boolean playingWave = playing != null && playing.currentAccount == currentAccount
                && AudioPlayerAlert.currentSource == AudioPlayerAlert.SOURCE_WAVE
                && !MediaController.getInstance().isMessagePaused();
        boolean current = SmartRadioEngine.isCurrentWaveSettings(currentAccount) || pending;
        String playbackText = text(playingWave && current ? R.string.sg_home_wave_pause : R.string.sg_home_wave_play);
        if (!playbackText.contentEquals(playback.getText())) playback.setText(playbackText);
        String statusText = text(failed || SmartRadioEngine.hasPreparationError(currentAccount) ? R.string.sg_wave_error : loading ? R.string.sg_wave_genre_preparing
                : pending ? SmartRadioEngine.getSessionId(currentAccount) != 0 ? R.string.sg_wave_genre_queued : R.string.sg_wave_genre_ready : R.string.sg_wave_confirmed)
                + "\n" + text(modeLabel(SmartRadioEngine.confirmedMode(currentAccount))) + " · "
                + genreLabel(SmartRadioEngine.confirmedGenre(currentAccount));
        if (!statusText.contentEquals(status.getText())) status.setText(statusText);
        if (active) AndroidUtilities.runOnUIThread(refresh, 1000);
    }
    @Override public void onResume() {
        super.onResume();
        active = true;
        restoreSelection();
        if (artwork != null) {
            loadPreferences();
            artwork.setMotionEnabled(MusicAppearance.isWaveMotionEnabled());
            artwork.setScreenVisible(true);
        }
    }
    @Override public void onPause() {
        active = false;
        AndroidUtilities.cancelRunOnUIThread(refresh);
        if (artwork != null) artwork.setScreenVisible(false);
        super.onPause();
    }
    @Override public void onFragmentDestroy() {
        destroyed = true;
        active = false;
        AndroidUtilities.cancelRunOnUIThread(refresh);
        if (artwork != null) artwork.setScreenVisible(false);
        historyWorker.shutdownNow();
        super.onFragmentDestroy();
    }
}
