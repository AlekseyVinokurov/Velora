package soundgram.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Original decorative Aurora ribbons. No frames, timers, network or playback sampling. */
public final class AuroraWaveView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path ribbon = new Path();

    public AuroraWaveView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        SoundGramDesignTokens.refreshWithTheme(this, this::invalidate);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth(), height = getHeight();
        paint.setColor(SoundGramDesignTokens.getAccentColor());
        paint.setStrokeWidth(org.telegram.messenger.AndroidUtilities.dp(2));
        for (int i = 0; i < 5; i++) {
            float shift = height * i * 0.08f;
            ribbon.reset();
            ribbon.moveTo(0, height * 0.6f + shift);
            ribbon.cubicTo(width * 0.28f, -height * 0.25f + shift,
                    width * 0.65f, height * 1.2f - shift, width, height * 0.25f + shift);
            paint.setAlpha(40 + i * 22);
            canvas.drawPath(ribbon, paint);
        }
    }
}
