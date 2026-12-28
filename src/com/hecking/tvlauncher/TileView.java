package com.hecking.tvlauncher;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Property;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * One 16:9 tile. A single view that draws its picture, focus ring, progress and name itself, which keeps
 * a long app list cheap. The name shows while the tile is focused; the picture already says the rest.
 * Shows have none: the header names them.
 */
final class TileView extends View {

    interface FocusListener { void onTileFocus(TileView tile); }

    private static final Property<TileView, Float> GLOW = new Property<TileView, Float>(Float.class, "glow") {
        @Override public Float get(TileView t) { return t.glow; }
        @Override public void set(TileView t, Float v) { t.glow = v; t.invalidate(); }
    };

    final String key;
    private final String label;
    private final int w, h, labelH;
    private final float radius;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint name = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Rect artBox;
    private final String shownLabel;
    private Bitmap art;
    private float progress = -1f;
    private float glow = 0f;
    private boolean lifted = false;
    private ObjectAnimator glowAnim;
    private final Matrix place = new Matrix();
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LinearGradient beam;
    private float sheen = 1f;                 // a band of light crossing the tile once: 0 = not yet, 1 = gone
    private float artIn = 1f;                 // a picture that loads late fades in
    private ValueAnimator sheenAnim;

    TileView(Context c, String key, String label, boolean named, FocusListener onFocus) {
        super(c);
        this.key = key;
        this.label = label;
        w = Ui.dp(c, Ui.TILE_W);
        h = Ui.dp(c, Ui.TILE_H);
        labelH = Ui.dp(c, named ? Ui.TILE_LABEL : 20);
        radius = Ui.dp(c, Ui.TILE_RADIUS);
        artBox = new Rect(0, 0, w, h);
        beam = new LinearGradient(0, 0, w * 0.5f, h * 0.35f, new int[] { 0x00FFF3E4, 0x3DFFF3E4, 0x00FFF3E4 }, null, Shader.TileMode.CLAMP);
        light.setShader(beam);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(c, 2.5f));
        name.setTextSize(Ui.dp(c, 13));
        name.setTypeface(Typeface.create(Ui.MEDIUM, Typeface.NORMAL));
        shownLabel = named ? TextUtils.ellipsize(label, name, w, TextUtils.TruncateAt.END).toString() : "";
        setTag(key);
        setContentDescription(label);
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        setPivotX(w / 2f);
        setPivotY(h / 2f);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, w, h, radius); }
        });
        setOnFocusChangeListener((v, focused) -> {
            settle();
            shine(focused);
            if (focused) onFocus.onTileFocus(this);
        });
    }

    String label() { return label; }

    void setArt(Bitmap b) {
        boolean late = art == null && b != null && isLaidOut();
        art = b;
        if (late) {
            ValueAnimator in = ValueAnimator.ofFloat(0f, 1f);
            in.setDuration(320);
            in.addUpdateListener(a -> { artIn = (float) a.getAnimatedValue(); invalidate(); });
            in.start();
        }
        invalidate();
    }

    void setProgress(float p) {
        progress = p;
        invalidate();
    }

    /** OK is down: the tile gives a little, then springs back. */
    @Override
    public void setPressed(boolean pressed) {
        boolean was = isPressed();
        super.setPressed(pressed);
        if (was != pressed) settle();
    }

    private void shine(boolean on) {
        if (sheenAnim != null) sheenAnim.cancel();
        sheen = 1f;
        if (!on) return;
        sheenAnim = ValueAnimator.ofFloat(0f, 1f);
        sheenAnim.setStartDelay(90);
        sheenAnim.setDuration(760);
        sheenAnim.addUpdateListener(a -> { sheen = (float) a.getAnimatedValue(); invalidate(); });
        sheenAnim.start();
    }

    /** Picked up for moving: a bit bigger, with an accent ring. */
    void setLifted(boolean on) {
        lifted = on;
        settle();
        invalidate();
    }

    private void settle() {
        boolean f = isFocused();
        boolean down = isPressed() && !lifted;
        float scale = lifted ? 1.16f : down ? 1.03f : f ? 1.1f : 1f;
        animate().scaleX(scale).scaleY(scale).translationZ(f ? Ui.dp(getContext(), 14) : 0).rotation(lifted ? -1.5f : 0f)
                .setStartDelay(0).setDuration(down ? 110 : f ? 380 : 280)
                .setInterpolator(f && !down ? Ui.BOUNCE : Ui.EASE).start();
        if (glowAnim != null) glowAnim.cancel();
        glowAnim = ObjectAnimator.ofFloat(this, GLOW, glow, f ? 1f : 0f);
        glowAnim.setDuration(f ? 200 : 260);
        glowAnim.start();
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        setMeasuredDimension(w, h + labelH);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (art == null || artIn < 1f) {
            fill.setColor(Ui.SURFACE);
            box.set(0, 0, w, h);
            c.drawRoundRect(box, radius, radius, fill);
        }
        if (art != null) {
            fill.setAlpha(Math.round(255 * artIn));
            c.drawBitmap(art, null, artBox, fill); // corners are already rounded in the bitmap
        }
        if (sheen > 0f && sheen < 1f) {
            place.setTranslate(w * (1.9f * sheen - 0.7f), 0);
            beam.setLocalMatrix(place);
            box.set(0, 0, w, h);
            c.drawRoundRect(box, radius, radius, light);
        }
        if (progress >= 0f) {
            float in = Ui.dp(getContext(), 10), t = Ui.dp(getContext(), 3), y = h - in;
            fill.setColor(0x66FFFFFF);
            c.drawRoundRect(in, y - t, w - in, y, t / 2, t / 2, fill);
            fill.setColor(Ui.ACCENT);
            c.drawRoundRect(in, y - t, in + Math.max(t, (w - 2 * in) * progress), y, t / 2, t / 2, fill);
        }
        if (glow > 0f) {
            float out = Ui.dp(getContext(), 3.5f);
            box.set(-out, -out, w + out, h + out);
            ring.setColor(lifted ? Ui.ACCENT : Ui.CREAM);
            ring.setAlpha(Math.round(255 * glow));
            c.drawRoundRect(box, radius + out, radius + out, ring);
            name.setColor(Ui.CREAM);
            name.setAlpha(Math.round(255 * glow));
            c.drawText(shownLabel, 0, h + Ui.dp(getContext(), 21), name);
        }
    }

    @Override public boolean hasOverlappingRendering() { return false; }
}
