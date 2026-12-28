package com.hecking.tvlauncher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.io.InputStream;
import java.util.Random;

/**
 * The full-screen picture behind the home screen.
 *
 * The light, the shading for the text and a little grain are painted into the bitmap once, off the UI
 * thread. At rest the TV therefore draws exactly one opaque image: no gradient layers on top of it.
 */
final class Backdrop extends View {

    /** The same photo in four kinds of light. */
    enum Scene {
        DAWN("Morning", 0.85f, 1.08f, 0.96f, 0.92f, 0.90f, 0x40FF9E86, 0x40FFD2A6),
        DAY("Daylight", 0.95f, 1.03f, 0.99f, 0.93f, 0.92f, 0x00000000, 0x1FFFD9A8),
        GOLDEN("Golden hour", 0.90f, 1.14f, 0.93f, 0.74f, 0.90f, 0x38D9603A, 0x5CFFA552),
        NIGHT("Night", 0.70f, 0.80f, 0.84f, 1.12f, 0.66f, 0x52202A66, 0x4DFF8F5A);

        final String title;
        final float saturation, r, g, b, light;
        final int sky, horizon;

        Scene(String title, float saturation, float r, float g, float b, float light, int sky, int horizon) {
            this.title = title;
            this.saturation = saturation;
            this.r = r;
            this.g = g;
            this.b = b;
            this.light = light;
            this.sky = sky;
            this.horizon = horizon;
        }

        static Scene at(int hour) {
            if (hour >= 5 && hour < 9) return DAWN;
            if (hour >= 9 && hour < 16) return DAY;
            if (hour >= 16 && hour < 20) return GOLDEN;
            return NIGHT;
        }
    }

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    private Bitmap from, to;
    private float mix = 1f;
    private float dim = 0f;
    private ValueAnimator fade, settle;
    private float zoom = 1f, fromZoom = 1f; // a new picture starts a little close and settles back

    Backdrop(Context c) {
        super(c);
    }

    void show(Bitmap b) { show(b, 520); }

    /** fadeMs: quick when following the remote, slow when the picture changes by itself. */
    void show(Bitmap b, int fadeMs) {
        if (b == null || b == to) return;
        if (fade != null) fade.cancel();
        from = to;
        fromZoom = zoom;
        to = b;
        mix = 0f;
        settle(from == null ? 1.09f : 1.055f, from == null ? 2200 : Math.max(1500, fadeMs * 2));
        fade = ValueAnimator.ofFloat(0f, 1f);
        fade.setDuration(from == null ? 900 : fadeMs);
        fade.addUpdateListener(a -> { mix = (float) a.getAnimatedValue(); invalidate(); });
        fade.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator a) {
                mix = 1f;
                from = null; // one image again
                invalidate();
            }
        });
        fade.start();
    }

    /** Back from another app: the picture settles again. */
    void arrive() { if (to != null && mix == 1f) settle(1.05f, 1500); }

    private void settle(float start, int ms) {
        if (settle != null) settle.cancel();
        settle = ValueAnimator.ofFloat(start, 1f);
        settle.setDuration(ms);
        settle.setInterpolator(new DecelerateInterpolator(2.2f));
        settle.addUpdateListener(a -> { zoom = (float) a.getAnimatedValue(); invalidate(); });
        zoom = start;
        settle.start();
    }

    /** Scrolling down also leans in slightly, which gives the picture some depth. */
    private RectF frame(float z) {
        z *= 1f + 0.04f * dim;
        float x = getWidth() * (z - 1f) / 2f, y = getHeight() * (z - 1f) / 2f;
        dst.set(-x, -y, getWidth() + x, getHeight() + y);
        return dst;
    }

    /** 0 = the picture as it is, 1 = nearly dark. Follows the scroll, so rows stay readable. */
    void setDim(float v) {
        v = Math.max(0f, Math.min(1f, v));
        if (v == dim) return;
        dim = v;
        // darken the picture as it is drawn, rather than laying a second full-screen layer over it
        float a = 0.8f * dim;
        int keep = Math.round(255 * (1 - a));
        paint.setColorFilter(dim == 0f ? null : new LightingColorFilter(Color.rgb(keep, keep, keep),
                Color.rgb(Math.round(0x15 * a), Math.round(0x11 * a), Math.round(0x0F * a))));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (from == null && mix < 1f) c.drawColor(Ui.INK);
        if (from != null) {
            paint.setAlpha(255);
            c.drawBitmap(from, null, frame(fromZoom), paint);
        }
        if (to != null) {
            paint.setAlpha(Math.round(255 * mix));
            c.drawBitmap(to, null, frame(zoom), paint);
        } else {
            c.drawColor(Ui.INK);
        }
    }

    // ---------- painting (background threads only) ----------

    static Bitmap paintPhoto(Context c, Photos.Photo which, int w, int h, Scene s) {
        Bitmap photo;
        try (InputStream in = c.getAssets().open(which.asset)) {
            photo = BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            android.util.Log.w("HeckerTV", "photo: " + e);
            return null;
        }
        if (photo == null) return null;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(out);
        if (!which.relight) { // taken in the right light already: only calm it down a little
            drawCover(k, photo, w, h, 0.4f, new Paint(Paint.FILTER_BITMAP_FLAG));
            photo.recycle();
            k.drawColor(s == Scene.NIGHT ? 0x26150F0B : 0x33150F0B);
            shadeForText(k, w, h);
            return finish(out);
        }
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(s.saturation);
        ColorMatrix tint = new ColorMatrix();
        tint.setScale(s.r * s.light, s.g * s.light, s.b * s.light, 1f);
        m.postConcat(tint);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(m));
        drawCover(k, photo, w, h, 0.25f, p);
        photo.recycle();
        // light in the sky, and a glow where the mountains meet it
        wash(k, w, h, 0, 0, 0, h, new int[] { s.sky, s.horizon, 0 }, new float[] { 0f, 0.42f, 0.7f });
        shadeForText(k, w, h);
        return finish(out);
    }

    /** A show's artwork. small = only a thumbnail was available: soften it instead of showing big pixels. */
    static Bitmap paintArt(Bitmap art, int w, int h, boolean small) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(out);
        k.drawColor(Ui.INK);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        if (small) {
            Bitmap tiny = art;
            for (int side = 96; side >= 24; side /= 2) { // halving in steps averages the pixels: a cheap, smooth blur
                tiny = Bitmap.createScaledBitmap(tiny, side, Math.max(1, side * 9 / 16), true);
            }
            for (int side = 48; side <= 384; side *= 2) {
                tiny = Bitmap.createScaledBitmap(tiny, side, Math.max(1, side * 9 / 16), true);
            }
            drawCover(k, tiny, w, h, 0.5f, p);
        } else {
            drawCover(k, art, w, h, 0.2f, p);
        }
        k.drawColor(0x4D150F0B);
        shadeForText(k, w, h);
        // artwork can be bright right behind the title, unlike our own photo
        int ink = Ui.INK & 0x00FFFFFF;
        wash(k, w, h, 0, 0, w * 0.62f, 0, new int[] { 0x99000000 | ink, 0x73000000 | ink, ink }, new float[] { 0f, 0.55f, 1f });
        // and the round buttons get lost in busy pictures
        wash(k, w, h, 0, 0, 0, h * 0.26f, new int[] { 0xA6000000 | ink, 0x80000000 | ink, ink }, new float[] { 0f, 0.4f, 1f });
        return finish(out);
    }

    /** Dark where the words and rows are (left and bottom), clear where the picture is. */
    private static void shadeForText(Canvas k, int w, int h) {
        int ink = Ui.INK & 0x00FFFFFF;
        wash(k, w, h, 0, 0, w * 0.72f, 0, new int[] { 0x99000000 | ink, 0x4D000000 | ink, ink },
                new float[] { 0f, 0.45f, 1f });
        wash(k, w, h, 0, h * 0.32f, 0, h, new int[] { ink, 0x66000000 | ink, 0xC4000000 | ink, 0xE6000000 | ink },
                new float[] { 0f, 0.36f, 0.72f, 1f });
        wash(k, w, h, 0, 0, 0, h * 0.2f, new int[] { 0x59000000 | ink, ink }, null);
    }

    private static void wash(Canvas k, int w, int h, float x0, float y0, float x1, float y1, int[] c, float[] at) {
        Paint p = new Paint();
        p.setDither(true);
        p.setShader(new LinearGradient(x0, y0, x1, y1, c, at, Shader.TileMode.CLAMP));
        k.drawRect(0, 0, w, h, p);
    }

    private static void drawCover(Canvas k, Bitmap b, int w, int h, float biasY, Paint p) {
        float scale = Math.max((float) w / b.getWidth(), (float) h / b.getHeight());
        int sw = Math.min(b.getWidth(), Math.round(w / scale)), sh = Math.min(b.getHeight(), Math.round(h / scale));
        int sx = (b.getWidth() - sw) / 2, sy = Math.round((b.getHeight() - sh) * biasY);
        k.drawBitmap(b, new Rect(sx, sy, sx + sw, sy + sh), new Rect(0, 0, w, h), p);
    }

    /** Fine grain hides the steps that dark gradients show on big TVs. Then hand the image to the GPU. */
    private static Bitmap finish(Bitmap out) {
        int n = 128;
        int[] px = new int[n * n];
        Random r = new Random(7);
        for (int i = 0; i < px.length; i++) px[i] = (r.nextInt(5) << 24) | (r.nextBoolean() ? 0xFFFFFF : 0);
        Bitmap grain = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setShader(new BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        new Canvas(out).drawRect(0, 0, out.getWidth(), out.getHeight(), p);
        Bitmap gpu = out.copy(Bitmap.Config.HARDWARE, false);
        if (gpu == null) return out;
        out.recycle();
        return gpu;
    }
}
