package soundgram.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.LayoutHelper;

import soundgram.music.MusicVisualizationSignal;

/** Player-owned, permission-free decoded audio visualization. No background capture or render loop. */
public final class MusicVisualizationView extends LinearLayout {
    private static final int[] LABELS = {R.string.sg_visualization_off, R.string.sg_visualization_aurora,
            R.string.sg_visualization_spectrum, R.string.sg_visualization_pulse};
    private final int account;
    private final TextView settings, status;
    private final SignalCanvas graphic;
    private final float[] levels = new float[MusicVisualizationSignal.BANDS + 1];
    private MusicVisualizationSignal signal;
    private MessageObject track;
    private int artworkColor;
    private boolean registered, disposed, motionEnabled, screenOff;
    private final Rect visibleBounds = new Rect();
    private ViewTreeObserver observedTree;
    private final ViewTreeObserver.OnScrollChangedListener scroll = this::updatePlayback;
    private int mode, statusResource;
    private long lastSnapshot = Long.MIN_VALUE / 2;
    private final AccessibilityManager accessibility;
    private final AccessibilityManager.TouchExplorationStateChangeListener exploration = enabled -> refresh();
    private final Runnable frame = this::updatePlayback;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            screenOff = Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
            if (screenOff) stop();
            else refresh();
        }
    };

    public MusicVisualizationView(Context context, int account) {
        super(context);
        this.account = account;
        setOrientation(VERTICAL);
        accessibility = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        settings = new TextView(context);
        settings.setTextSize(SoundGramDesignTokens.TYPE_BODY);
        settings.setMinHeight(AndroidUtilities.dp(48));
        settings.setGravity(android.view.Gravity.CENTER_VERTICAL);
        settings.setOnClickListener(view -> showSettings());
        addView(settings, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        graphic = new SignalCanvas(context);
        graphic.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(graphic, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 64));
        status = new TextView(context);
        status.setTextSize(SoundGramDesignTokens.TYPE_CAPTION);
        addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> updatePlayback());
        SoundGramDesignTokens.refreshWithTheme(this, this::refresh);
    }

    private void showSettings() {
        CharSequence[] items = new CharSequence[LABELS.length + 1];
        int selected = MusicAppearance.visualizationMode();
        for (int i = 0; i < LABELS.length; i++) items[i] = text(LABELS[i]) + (selected == i ? " ✓" : "");
        items[LABELS.length] = text(R.string.sg_visualization_reduce_motion)
                + (!MusicAppearance.isVisualizationMotionEnabled() ? " ✓" : "");
        new AlertDialog.Builder(getContext()).setTitle(text(R.string.sg_visualization_title))
                .setItems(items, (dialog, which) -> {
                    if (which < LABELS.length) MusicAppearance.visualizationMode(which);
                    else MusicAppearance.visualizationMotion(!MusicAppearance.isVisualizationMotionEnabled());
                    refresh();
                }).setNegativeButton(text(R.string.Cancel), null).show();
    }

    public void setArtworkColor(int color) { artworkColor = color; updateGraphicColor(); }

    private void updateGraphicColor() {
        if (graphic == null) return;
        MusicPalette palette = MusicAppearance.palette();
        int color = MusicPalette.blend(palette.accent, artworkColor == 0 ? palette.accent : artworkColor, .25);
        graphic.paint.setColor(MusicPalette.readable(color, palette.background, palette.surface, 3));
        graphic.invalidate();
    }

    /** Called by existing player notifications; never starts or seeks playback. */
    public void refresh() {
        if (settings == null || graphic == null || status == null) return;
        removeCallbacks(frame);
        mode = MusicAppearance.visualizationMode();
        motionEnabled = MusicAppearance.isVisualizationMotionEnabled();
        MusicPalette palette = MusicAppearance.palette();
        settings.setText(text(R.string.sg_visualization_title) + " · " + text(LABELS[mode]));
        settings.setTextColor(palette.primary);
        settings.setBackground(org.telegram.ui.ActionBar.Theme.createSimpleSelectorRoundRectDrawable(
                AndroidUtilities.dp(SoundGramDesignTokens.RADIUS_CARD), palette.surface, palette.selection));
        status.setTextColor(palette.secondary);
        graphic.setVisibility(mode == MusicAppearance.VISUALIZATION_OFF ? GONE : VISIBLE);
        graphic.setBackground(SoundGramDesignTokens.makeCardDrawable());
        updateGraphicColor();
        updatePlayback();
    }

    private void setStatus(int resource) {
        if (statusResource == resource) return;
        statusResource = resource;
        status.setText(text(resource));
    }

    public void updatePlayback() {
        if (graphic == null) return;
        removeCallbacks(frame);
        MediaController media = MediaController.getInstance();
        MessageObject playing = media.getPlayingMessageObject();
        boolean motion = motionEnabled && MusicPlayerMotion.allowed(this);
        boolean active = !disposed && !screenOff && mode != MusicAppearance.VISUALIZATION_OFF && motion
                && getGlobalVisibleRect(visibleBounds)
                && getWindowVisibility() == VISIBLE && playing != null && playing.currentAccount == account
                && playing.isMusic() && !media.isMessagePaused() && !media.isBuffering()
                && !media.isDownloadingCurrentMessage() && !media.isResolvingMusic(playing);
        if (!active) {
            stop();
            setStatus(mode == MusicAppearance.VISUALIZATION_OFF ? R.string.sg_visualization_off
                    : !motion ? R.string.sg_visualization_static : R.string.sg_visualization_unavailable);
            return;
        }
        if (track != playing || signal == null || !signal.isEnabled()) {
            stop();
            track = playing;
            signal = new MusicVisualizationSignal(account);
            signal.start();
            media.setMusicVisualizationSignal(signal);
        }
        long now = android.os.SystemClock.elapsedRealtime();
        long delay = MusicVisualizationSignal.FRAME_MS - (now - lastSnapshot);
        if (delay > 0) { postDelayed(frame, delay); return; }
        lastSnapshot = now;
        boolean available = signal.snapshot(levels, now);
        setStatus(available ? R.string.sg_visualization_live : R.string.sg_visualization_unavailable);
        graphic.invalidate();
        // No display-clock loop. Slow polling while unavailable also permits recovery on unsupported routes.
        postDelayed(frame, available ? MusicVisualizationSignal.FRAME_MS : 250);
    }

    public void stop() {
        removeCallbacks(frame);
        if (signal != null) MediaController.getInstance().clearMusicVisualizationSignal(signal);
        signal = null; track = null; lastSnapshot = Long.MIN_VALUE / 2;
        java.util.Arrays.fill(levels, 0);
        if (graphic != null) graphic.invalidate();
    }

    public void dispose() { disposed = true; stop(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        androidx.core.content.ContextCompat.registerReceiver(getContext(), screen, filter,
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        registered = true;
        observedTree = getViewTreeObserver();
        observedTree.addOnScrollChangedListener(scroll);
        if (accessibility != null) accessibility.addTouchExplorationStateChangeListener(exploration);
        refresh();
    }
    @Override protected void onDetachedFromWindow() {
        stop();
        if (registered) { getContext().unregisterReceiver(screen); registered = false; }
        if (observedTree != null && observedTree.isAlive()) observedTree.removeOnScrollChangedListener(scroll);
        observedTree = null;
        if (accessibility != null) accessibility.removeTouchExplorationStateChangeListener(exploration);
        super.onDetachedFromWindow();
    }
    @Override public void onWindowFocusChanged(boolean focused) { super.onWindowFocusChanged(focused); refresh(); }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); refresh(); }
    @Override protected void onVisibilityChanged(View view, int visibility) { super.onVisibilityChanged(view, visibility); refresh(); }

    private static String text(int id) { return LocaleController.getString(id); }

    private final class SignalCanvas extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        SignalCanvas(Context context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            paint.setStrokeWidth(AndroidUtilities.dp(2));
            paint.setStrokeCap(Paint.Cap.ROUND);
            float width = getWidth(), height = getHeight(), mid = height / 2;
            if (mode == MusicAppearance.VISUALIZATION_SPECTRUM) {
                paint.setStyle(Paint.Style.FILL);
                float cell = width / MusicVisualizationSignal.BANDS;
                for (int i = 0; i < MusicVisualizationSignal.BANDS; i++) {
                    float bar = Math.max(AndroidUtilities.dp(2), levels[i] * (height - AndroidUtilities.dp(8)));
                    canvas.drawRoundRect(i * cell + 2, mid - bar / 2, (i + 1) * cell - 2, mid + bar / 2, 3, 3, paint);
                }
            } else if (mode == MusicAppearance.VISUALIZATION_PULSE) {
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawCircle(width / 2, mid, height * (.18f + .25f * levels[MusicVisualizationSignal.BANDS]), paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                path.reset(); path.moveTo(0, mid);
                for (int i = 0; i < MusicVisualizationSignal.BANDS; i++) {
                    float x = width * i / MusicVisualizationSignal.BANDS;
                    float next = width * (i + 1) / MusicVisualizationSignal.BANDS;
                    float bend = levels[i] * height * .4f * (i % 2 == 0 ? 1 : -1);
                    path.cubicTo(x, mid + bend, next, mid + bend, next, mid);
                }
                canvas.drawPath(path, paint);
            }
        }
    }
}
