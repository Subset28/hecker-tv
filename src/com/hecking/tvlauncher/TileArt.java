package com.hecking.tvlauncher;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

/** Paints tile pictures at their exact size, corners included, once, on a background thread. */
final class TileArt {

    private TileArt() { }

    static Bitmap forApp(Context c, AppStore.App app) {
        PackageManager pm = c.getPackageManager();
        try {
            Drawable banner = app.info.loadBanner(pm);
            if (banner != null) return banner(c, banner);
            return icon(c, app.info.loadIcon(pm), app.label);
        } catch (Exception e) {
            return null; // the tile keeps its plain card
        }
    }

    /** Nearly one shade all over: the brightness of a 16 by 9 copy hardly varies. */
    static boolean isPlain(Bitmap picture) {
        int n = 16 * 9;
        int[] px = new int[n];
        Bitmap b = picture;
        for (int w : new int[] { 128, 64, 32, 16 }) b = Bitmap.createScaledBitmap(b, w, w * 9 / 16, true); // in steps, to average
        b.getPixels(px, 0, 16, 0, 0, 16, 9);
        double sum = 0, squares = 0;
        for (int p : px) {
            double light = 0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p);
            sum += light;
            squares += light * light;
        }
        double mean = sum / n;
        return squares / n - mean * mean < 22 * 22;
    }

    static Bitmap forPicture(Context c, Bitmap picture) {
        int w = Ui.dp(c, Ui.TILE_W), h = Ui.dp(c, Ui.TILE_H);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(out);
        float s = Math.max((float) w / picture.getWidth(), (float) h / picture.getHeight());
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate((w - picture.getWidth() * s) / 2, (h - picture.getHeight() * s) * (picture.getHeight() > picture.getWidth() ? 0.25f : 0.5f)); // faces sit high on posters
        k.drawBitmap(picture, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        // a little shade at the foot, so the progress bar reads on bright stills
        Paint foot = new Paint();
        foot.setShader(new LinearGradient(0, h * 0.6f, 0, h, 0, 0x99000000, Shader.TileMode.CLAMP));
        k.drawRect(0, 0, w, h, foot);
        return rounded(c, out);
    }

    /** A show whose picture could not be fetched: its title on a plain warm card. */
    static Bitmap forTitle(Context c, String title) {
        int w = Ui.dp(c, Ui.TILE_W), h = Ui.dp(c, Ui.TILE_H), in = Ui.dp(c, 14);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(out);
        k.drawColor(0xFF3A2C25);
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(Ui.CREAM);
        t.setTextSize(Ui.dp(c, 15));
        t.setTypeface(Typeface.create(Ui.MEDIUM, Typeface.NORMAL));
        StaticLayout words = StaticLayout.Builder.obtain(title, 0, title.length(), t, w - 2 * in)
                .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build();
        k.translate(in, in);
        words.draw(k);
        return rounded(c, out);
    }

    /** Fills the tile when only a sliver is cropped, else sits at its own size on a blurred copy of itself. */
    private static Bitmap banner(Context c, Drawable src) {
        int w = Ui.dp(c, Ui.TILE_W), h = Ui.dp(c, Ui.TILE_H);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(out);
        Bitmap tiny = Bitmap.createBitmap(Math.max(1, w / 16), Math.max(1, h / 16), Bitmap.Config.ARGB_8888);
        src.setBounds(0, 0, tiny.getWidth(), tiny.getHeight());
        src.draw(new Canvas(tiny));
        k.drawColor(Ui.SURFACE);
        k.drawBitmap(tiny, null, new Rect(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
        k.drawColor(0xB3000000);
        tiny.recycle();
        int sw = Math.max(1, src.getIntrinsicWidth()), sh = Math.max(1, src.getIntrinsicHeight());
        float shape = ((float) sw / sh) / ((float) w / h);
        float cover = Math.max((float) w / sw, (float) h / sh);
        float s = cover <= 2f && shape > 0.8f && shape < 1.25f
                ? cover : Math.min(1f, Math.min((float) w / sw, (float) h / sh));
        int dw = Math.round(sw * s), dh = Math.round(sh * s);
        src.setBounds((w - dw) / 2, (h - dh) / 2, (w - dw) / 2 + dw, (h - dh) / 2 + dh);
        src.draw(k);
        return rounded(c, out);
    }

    /** No banner: the icon and the app's name, on a deep shade of the icon's own colour. */
    private static Bitmap icon(Context c, Drawable src, String label) {
        int w = Ui.dp(c, Ui.TILE_W), h = Ui.dp(c, Ui.TILE_H);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(out);
        float[] hsv = mainColour(src);
        float sat = Math.min(0.6f, hsv[1]);
        int top = Color.HSVToColor(new float[] { hsv[0], sat, 0.42f });
        int foot = Color.HSVToColor(new float[] { hsv[0], sat, 0.24f });
        Paint bg = new Paint();
        bg.setDither(true);
        bg.setShader(new LinearGradient(0, 0, 0, h, top, foot, Shader.TileMode.CLAMP));
        k.drawRect(0, 0, w, h, bg);
        int side = Ui.dp(c, 42), y = Ui.dp(c, 13);
        src.setBounds((w - side) / 2, y, (w + side) / 2, y + side);
        src.draw(k);
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(Ui.CREAM);
        t.setTextSize(Ui.dp(c, 12));
        t.setTypeface(Typeface.create(Ui.MEDIUM, Typeface.NORMAL));
        t.setTextAlign(Paint.Align.CENTER);
        String name = TextUtils.ellipsize(label, t, w - Ui.dp(c, 20), TextUtils.TruncateAt.END).toString();
        k.drawText(name, w / 2f, h - Ui.dp(c, 14), t);
        return rounded(c, out);
    }

    /** Hue and strength of the icon's coloured pixels. Greys and see-through pixels hardly count. */
    private static float[] mainColour(Drawable src) {
        int n = 16;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        src.setBounds(0, 0, n, n);
        src.draw(new Canvas(b));
        float[] hsv = new float[3];
        double x = 0, y = 0, weight = 0, sat = 0;
        for (int i = 0; i < n * n; i++) {
            int px = b.getPixel(i % n, i / n);
            if (Color.alpha(px) < 128) continue;
            Color.colorToHSV(px, hsv);
            double k = hsv[1] * hsv[2]; // vivid pixels decide the hue
            x += Math.cos(Math.toRadians(hsv[0])) * k;
            y += Math.sin(Math.toRadians(hsv[0])) * k;
            sat += hsv[1] * k;
            weight += k;
        }
        b.recycle();
        if (weight < 4) return new float[] { 24f, 0.12f, 1f }; // a grey icon: warm neutral
        float hue = (float) ((Math.toDegrees(Math.atan2(y, x)) + 360) % 360);
        return new float[] { hue, (float) (sat / weight), 1f };
    }

    private static Bitmap rounded(Context c, Bitmap square) {
        int w = square.getWidth(), h = square.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        float r = Ui.dp(c, Ui.TILE_RADIUS);
        Canvas k = new Canvas(out);
        k.drawRoundRect(0, 0, w, h, r, r, p);
        Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG); // a hairline, so dark tiles do not melt into the backdrop
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(2f);
        edge.setColor(0x1FFFFFFF);
        k.drawRoundRect(1, 1, w - 1, h - 1, r - 1, r - 1, edge);
        square.recycle();
        return out;
    }
}
