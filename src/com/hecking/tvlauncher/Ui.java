package com.hecking.tvlauncher;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

/** The look, in one place: warm neutrals, one apricot accent, one easing curve. */
final class Ui {

    static final int INK = 0xFF15110F;        // warm near-black: panels, the foot of the backdrop
    static final int SURFACE = 0xFF241E1B;    // a resting row or card
    static final int CREAM = 0xFFFBF4EA;      // main text, and the fill of a focused control
    static final int MUTED = 0xFFC2B6AA;      // secondary text
    static final int ACCENT = 0xFFFFBE85;     // greeting, progress, switches that are on
    static final int GLASS = 0x33FFF3E4;      // resting round buttons over the photo

    static final String LIGHT = "sans-serif-light";
    static final String REGULAR = "sans-serif";
    static final String MEDIUM = "sans-serif-medium";

    static final int EDGE = 48;               // left and right margin of every screen, dp
    static final int TILE_W = 160, TILE_H = 90, TILE_GAP = 16, TILE_LABEL = 38, TILE_RADIUS = 12;

    /** Quick start, long soft landing. */
    static final Interpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    /** Arrives a touch too far, then sits back: for things that are picked, not for things that scroll. */
    static final Interpolator BOUNCE = new OvershootInterpolator(2.4f);

    /** From one colour to another; t runs from 0 to 1. */
    static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int x = a >>> shift & 0xFF, y = b >>> shift & 0xFF;
            out |= Math.round(x + (y - x) * t) << shift;
        }
        return out;
    }

    private Ui() { }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String s, float sp, int colour, String family) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(colour);
        t.setTypeface(Typeface.create(family, Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    static GradientDrawable round(int colour, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(colour);
        d.setCornerRadius(radiusPx);
        return d;
    }
}
