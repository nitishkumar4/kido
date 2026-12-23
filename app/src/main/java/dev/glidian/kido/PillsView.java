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
    private float level;

    PillsView(Context c, int count) {
        super(c);
        this.count = count;
    }

    void setLevel(float level) {
        this.level = level;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        // Five color groups, each made from two compact circular segments.
        float gap = getWidth() * 0.012f;
        float groupWidth = (getWidth() - gap * (count - 1)) / count;
        float diameter = Math.min(getHeight() * 0.78f, groupWidth * 0.38f);
        float innerGap = diameter * 0.18f;
        float cy = getHeight() / 2f;
        for (int i = 0; i < count; i++) {
            boolean lit = (float) i / count < level;
            int color = RAMP[Math.min(RAMP.length - 1, i * RAMP.length / count)];
            paint.setColor(lit ? color : Kido.withAlpha(Kido.AMBER, 0.1f));
            if (lit) paint.setShadowLayer(diameter * 0.22f, 0, 0, color);
            else paint.clearShadowLayer();
            float groupX = i * (groupWidth + gap);
            float pairWidth = diameter * 2f + innerGap;
            float startX = groupX + (groupWidth - pairWidth) / 2f;
            float radius = diameter / 2f;
            c.drawCircle(startX + radius, cy, radius, paint);
            c.drawCircle(startX + diameter + innerGap + radius, cy, radius, paint);
        }
    }
}
