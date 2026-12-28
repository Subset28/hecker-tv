package com.hecking.tvlauncher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Line icons drawn in code on a 24 x 24 grid, so they are sharp on every TV and match each other. */
final class Icon extends Drawable {

    enum Kind { INPUTS, SEARCH, SETTINGS, MIC, CHEVRON, SUN, MOON, PARTLY, CLOUD, FOG, RAIN, SNOW, STORM }

    private final Kind kind;
    private final int sizePx;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    Icon(Kind kind, int sizePx, int colour) {
        this.kind = kind;
        this.sizePx = sizePx;
        p.setColor(colour);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    void setColour(int colour) {
        p.setColor(colour);
        invalidateSelf();
    }

    @Override
    public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        c.scale(getBounds().width() / 24f, getBounds().height() / 24f);
        path.reset();
        switch (kind) {
            case INPUTS: // a screen with an arrow going in
                path.addRoundRect(3, 5, 21, 17, 2.5f, 2.5f, Path.Direction.CW);
                line(8, 20.5f, 16, 20.5f);
                line(8, 11, 15, 11);
                line(12.4f, 8.4f, 15, 11);
                line(12.4f, 13.6f, 15, 11);
                break;
            case SEARCH:
                path.addCircle(10.5f, 10.5f, 6, Path.Direction.CW);
                line(15, 15, 20, 20);
                break;
            case SETTINGS: // two sliders
                line(3.5f, 8, 12, 8);
                line(18, 8, 20.5f, 8);
                path.addCircle(15, 8, 2.6f, Path.Direction.CW);
                line(3.5f, 16, 6, 16);
                line(12, 16, 20.5f, 16);
                path.addCircle(9, 16, 2.6f, Path.Direction.CW);
                break;
            case MIC:
                path.addRoundRect(9, 3, 15, 14, 3, 3, Path.Direction.CW);
                path.addArc(5.5f, 5.5f, 18.5f, 17.5f, 0, 180);
                line(12, 17.5f, 12, 21);
                break;
            case CHEVRON:
                line(10, 7, 15, 12);
                line(15, 12, 10, 17);
                break;
            case SUN:
                sun(12, 12, 4);
                break;
            case MOON:
                path.moveTo(19.5f, 14.5f);
                path.cubicTo(12, 17, 7, 11, 10, 4.5f);
                path.cubicTo(1.5f, 7.5f, 3, 20, 12.5f, 20);
                path.cubicTo(15.5f, 20, 18.2f, 17.8f, 19.5f, 14.5f);
                break;
            case PARTLY:
                path.addArc(11.5f, 3.5f, 19.5f, 11.5f, 190, 230);
                line(15.5f, 0.8f, 15.5f, 1.4f);
                line(21.8f, 7.5f, 22.4f, 7.5f);
                line(20, 3, 20.4f, 2.6f);
                cloud(1.5f);
                break;
            case CLOUD:
                cloud(0);
                break;
            case FOG:
                line(4, 8, 17, 8);
                line(7, 12, 20, 12);
                line(4, 16, 15, 16);
                break;
            case RAIN:
                cloud(-3);
                line(8.5f, 18, 7.5f, 21);
                line(12.5f, 18, 11.5f, 21);
                line(16.5f, 18, 15.5f, 21);
                break;
            case SNOW:
                cloud(-3);
                line(8, 19, 8, 19.1f);
                line(12, 21, 12, 21.1f);
                line(16, 19, 16, 19.1f);
                break;
            case STORM:
                cloud(-3);
                line(13, 15.5f, 10.5f, 19);
                line(10.5f, 19, 13.5f, 19);
                line(13.5f, 19, 11.5f, 22);
                break;
        }
        c.drawPath(path, p);
        c.restore();
    }

    private void line(float x1, float y1, float x2, float y2) {
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
    }

    private void sun(float cx, float cy, float r) {
        path.addCircle(cx, cy, r, Path.Direction.CW);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float x = (float) Math.cos(a), y = (float) Math.sin(a);
            line(cx + x * (r + 3), cy + y * (r + 3), cx + x * (r + 5), cy + y * (r + 5));
        }
    }

    private void cloud(float dy) {
        path.moveTo(7, 18.5f + dy);
        path.cubicTo(2, 18.5f + dy, 2, 12 + dy, 6.6f, 11.8f + dy);
        path.cubicTo(7.4f, 6.4f + dy, 15, 6.2f + dy, 16.3f, 11 + dy);
        path.cubicTo(21.4f, 10.8f + dy, 21.8f, 18.5f + dy, 17, 18.5f + dy);
        path.close();
    }

    @Override public int getIntrinsicWidth() { return sizePx; }
    @Override public int getIntrinsicHeight() { return sizePx; }
    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
