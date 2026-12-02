package io.github.banks4004.ctsdic;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * A small warning triangle with its "!", drawn like the home screen's warnings button (the same 30-unit
 * grid, stroke and rounded corners), in one color: the This Car item in Settings when the car differs.
 */
final class TriangleDrawable extends Drawable {

    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path triangle = new Path();
    private final int size;

    TriangleDrawable(int color, int sizePx) {
        ink.setColor(color);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        size = sizePx;
        setBounds(0, 0, size, size);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float u = Math.min(b.width(), b.height()) / 30f;
        float x = b.left, y = b.top;
        float w = 2.2f * u;                           // a little heavier than the button's, at this size
        ink.setStrokeWidth(w);
        ink.setStyle(Paint.Style.STROKE);
        ink.setPathEffect(new CornerPathEffect(4f * u));
        triangle.reset();
        triangle.moveTo(x + 15 * u, y + 3 * u);
        triangle.lineTo(x + 28.5f * u, y + 27 * u);
        triangle.lineTo(x + 1.5f * u, y + 27 * u);
        triangle.close();
        c.drawPath(triangle, ink);
        ink.setPathEffect(null);
        c.drawLine(x + 15 * u, y + 11.5f * u, x + 15 * u, y + 18.5f * u, ink);
        ink.setStyle(Paint.Style.FILL);
        c.drawCircle(x + 15 * u, y + 22.6f * u, 0.62f * w, ink);
    }

    @Override
    public int getIntrinsicWidth() {
        return size;
    }

    @Override
    public int getIntrinsicHeight() {
        return size;
    }

    @Override
    public void setAlpha(int alpha) {
        ink.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        ink.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
