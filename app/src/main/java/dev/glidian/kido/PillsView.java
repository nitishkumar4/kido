package dev.glidian.kido;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** A row of rounded pills ramping mint → amber → red, lit up to a fraction. Used for signal strength. */
final class PillsView extends View {
    private static final int[] RAMP = {0xFF3BD16F, 0xFF9BE04A, 0xFFFFB21E, 0xFFFF8A00, 0xFFE8231E};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final int count;
    private final boolean glow;
    private float level;

    PillsView(Context c, int count) {
        this(c, count, false);
    }

    PillsView(Context c, int count, boolean glow) {
        super(c);
        this.count = count;
        this.glow = glow;
        if (glow) setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    void setLevel(float level) {
        this.level = level;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        // Reserve equal space on every edge so the radio glow stays unclipped.
        float glowRadius = glow ? Kido.px(3) : 0f;
        float edgePad = glow ? glowRadius * 2f : 0f;
        float pad = Math.max(getHeight() * 0.2f, edgePad);
        float gap = getWidth() * 0.012f;
        float w = (getWidth() - edgePad * 2f - gap * (count - 1)) / count;
        for (int i = 0; i < count; i++) {
            boolean lit = (float) i / count < level;
            int color = RAMP[Math.min(RAMP.length - 1, i * RAMP.length / count)];
            paint.setColor(lit ? color : Kido.withAlpha(Kido.AMBER, 0.1f));
            if (lit && glow) paint.setShadowLayer(glowRadius, 0, 0, color);
            else paint.clearShadowLayer();
            float x = edgePad + i * (w + gap);
            r.set(x, pad, x + w, getHeight() - pad);
            c.drawRoundRect(r, w / 2, w / 2, paint);
        }
    }
}
