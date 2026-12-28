package com.hecking.tvlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/**
 * A round glass button that opens to the left to show its name while focused. It draws outside its own
 * bounds and tells its neighbours to make room, so opening it lays nothing out again.
 */
final class GlassButton extends View {

    private final String name;
    private final Icon icon;
    private final int size, inset, iconSize;
    private final float extra;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Spring open;

    GlassButton(Context c, String name, Icon.Kind kind, Runnable action, Runnable onFocus, Runnable makeRoom) {
        super(c);
        this.name = name;
        size = Ui.dp(c, 40);
        inset = Ui.dp(c, 10);
        iconSize = Ui.dp(c, 20);
        icon = new Icon(kind, iconSize, Ui.CREAM);
        words.setTextSize(15 * c.getResources().getDisplayMetrics().scaledDensity);
        words.setTypeface(Typeface.create(Ui.MEDIUM, Typeface.NORMAL));
        extra = words.measureText(name) + Ui.dp(c, 14);
        open = new Spring(20f, 0.004f, v -> { invalidate(); makeRoom.run(); });
        setContentDescription(name);
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        setOnClickListener(v -> action.run());
        setOnFocusChangeListener((v, f) -> {
            open.to(f ? 1f : 0f);
            if (f) onFocus.run();
        });
    }

    /** How far it reaches past its round shape right now. */
    float reach() { return extra * open.at(); }

    @Override
    protected void onMeasure(int ws, int hs) { setMeasuredDimension(size, size); }

    @Override
    protected void onDraw(Canvas c) {
        float t = open.at(), left = -reach(), r = size / 2f;
        fill.setColor(Ui.mix(Ui.GLASS, Ui.CREAM, t));
        c.drawRoundRect(left, 0, size, size, r, r, fill);
        int x = Math.round(left) + inset, y = (size - iconSize) / 2;
        icon.setColour(Ui.mix(Ui.CREAM, Ui.INK, t));
        icon.setBounds(x, y, x + iconSize, y + iconSize);
        icon.draw(c);
        if (t > 0.3f) { // once there is room for it
            words.setColor(Ui.INK);
            words.setAlpha(Math.round(255 * Math.min(1f, (t - 0.3f) / 0.6f)));
            c.drawText(name, x + iconSize + Ui.dp(getContext(), 8), size / 2f - (words.ascent() + words.descent()) / 2, words);
        }
    }

    @Override public boolean hasOverlappingRendering() { return false; }
}
