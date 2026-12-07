package dev.glidian.kido;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * A soft colored glow: a shape with a blurred halo, inset far enough for the blur to fit inside
 * the view. It renders into its own hardware layer, so the blur is computed once and moving or fading
 * the view afterwards costs no more than any other view. Used behind focused tiles and the status block.
 */
final class GlowView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path hex = new Path();
    private final float radius;
    private final float inset;
    private final boolean oval;
    private final boolean hexagon;
    private int color;
    private boolean on = true;
    private boolean haloOnly;

    GlowView(Context c, float radius, boolean oval) {
        this(c, radius, oval, false, radius);
    }

    GlowView(Context c, float radius, boolean oval, boolean hexagon) {
        this(c, radius, oval, hexagon, radius);
    }

    GlowView(Context c, float radius, boolean oval, boolean hexagon, float inset) {
        super(c);
        this.radius = radius;
        this.inset = inset;
        this.oval = oval;
        this.hexagon = hexagon;
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    void setColor(int color) {
        if (this.color == color) return;
        this.color = color;
        invalidate();
    }

    void setGlowing(boolean on) {
        if (this.on == on) return;
        this.on = on;
        invalidate();
    }

    void setHaloOnly(boolean haloOnly) {
        if (this.haloOnly == haloOnly) return;
        this.haloOnly = haloOnly;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        paint.setColor(color);
        paint.setStyle(haloOnly ? Paint.Style.STROKE : Paint.Style.FILL);
        if (haloOnly) paint.setStrokeWidth(Kido.px(2));
        if (on) paint.setShadowLayer(radius, 0, 0, color);
        else paint.clearShadowLayer();
        r.set(inset, inset, getWidth() - inset, getHeight() - inset);
        if (hexagon) {
            float w = r.width(), h = r.height();
            hex.reset();
            hex.moveTo(r.left + w / 2, r.top);
            hex.lineTo(r.right, r.top + h * 0.25f);
            hex.lineTo(r.right, r.top + h * 0.75f);
            hex.lineTo(r.left + w / 2, r.bottom);
            hex.lineTo(r.left, r.top + h * 0.75f);
            hex.lineTo(r.left, r.top + h * 0.25f);
            hex.close();
            c.drawPath(hex, paint);
        } else if (oval) c.drawOval(r, paint);
        else c.drawRect(r, paint);
    }
}
