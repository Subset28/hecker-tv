package com.hecking.tvlauncher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Settings, inputs, search and the installer all look like this: what you are doing on the left, over the
 * picture, and a list of choices on the right. Pages stack; Back goes up one.
 */
final class Panel extends FrameLayout {

    abstract static class Page {
        final String title, hint;
        String focusTag; // the row to return to
        Page(String title, String hint) { this.title = title; this.hint = hint; }
        abstract void rows(Panel p);
    }

    private final Deque<Page> stack = new ArrayDeque<>();
    private final TextView title, hint;
    private final Glide.Column scroll;
    private final Rows list;
    private final Map<String, Boolean> switches = new HashMap<>(); // as they stood before the page was built again
    private final Runnable onClosed;

    Panel(Context c, Runnable onClosed) {
        super(c);
        this.onClosed = onClosed;
        LinearLayout side = new LinearLayout(c);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER_VERTICAL);
        title = Ui.text(c, "", 36, Ui.CREAM, Ui.MEDIUM);
        hint = Ui.text(c, "", 16, Ui.MUTED, Ui.REGULAR);
        hint.setLineSpacing(dp(4), 1f);
        hint.setPadding(0, dp(12), 0, 0);
        side.addView(title);
        side.addView(hint);
        LayoutParams sl = new LayoutParams(dp(380), -1, Gravity.START);
        sl.leftMargin = dp(Ui.EDGE);
        addView(side, sl);

        scroll = new Glide.Column(c);
        scroll.setBackground(Ui.round(0xFF1D1815, dp(24)));
        scroll.setClipToOutline(true);
        scroll.setFillViewport(true);
        list = new Rows(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setGravity(Gravity.CENTER_VERTICAL);
        list.setPadding(dp(16), dp(20), dp(16), dp(20));
        scroll.addView(list, new LayoutParams(-1, -2));
        LayoutParams rl = new LayoutParams(dp(456), -1, Gravity.END);
        rl.setMargins(0, dp(16), dp(16), dp(16));
        addView(scroll, rl);
        setVisibility(GONE);
        forceHasOverlappingRendering(false); // fading piece by piece saves a full-screen copy on every frame
    }

    boolean isOpen() { return !stack.isEmpty(); }

    void open(Page p) {
        boolean first = stack.isEmpty();
        if (first) {
            animate().cancel(); // it may still be on its way out
            setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
            setVisibility(VISIBLE);
        }
        remember();
        stack.push(p);
        render(1);
        if (first) {
            setAlpha(0f);
            scroll.setTranslationX(dp(72));
            animate().alpha(1f).setDuration(240).start();
            scroll.animate().translationX(0).setDuration(440).setInterpolator(Ui.EASE).start();
        }
    }

    /** Up one page, or closed. False when nothing was open. */
    boolean back() {
        if (stack.isEmpty()) return false;
        stack.pop();
        if (stack.isEmpty()) closed(); else render(-1);
        return true;
    }

    void close() {
        if (stack.isEmpty()) return;
        stack.clear();
        closed();
    }

    private void closed() {
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS); // the keys go to what is behind it from now on
        scroll.animate().translationX(dp(48)).setDuration(220).setInterpolator(Ui.EASE).start();
        animate().alpha(0f).setDuration(180).withEndAction(() -> {
            setVisibility(GONE);
            list.removeAllViews();
        }).start();
        onClosed.run();
    }

    /** Builds the page again after something changed. The same row stays focused. */
    void refresh() {
        if (stack.isEmpty()) return;
        remember();
        render(0);
    }

    void setHint(String s) { hint.setText(s); }

    private void remember() {
        View f = list.findFocus();
        if (!stack.isEmpty() && f != null && f.getTag() instanceof String) stack.peek().focusTag = (String) f.getTag();
    }

    /** turn: 1 for a page further in, -1 for one further out, 0 for the same page again. */
    private void render(int turn) {
        Page p = stack.peek();
        switches.clear();
        if (turn == 0) list.noteSwitches();
        list.settleAtOnce = true;
        title.setText(p.title);
        hint.setText(p.hint);
        int y = scroll.getScrollY();
        list.removeAllViews();
        p.rows(this);
        View target = p.focusTag == null ? null : list.findViewWithTag(p.focusTag);
        scroll.jumpTo(target == null ? 0 : y);
        if (target == null) {
            for (int i = 0; i < list.getChildCount() && target == null; i++) {
                if (list.getChildAt(i).isFocusable()) target = list.getChildAt(i);
            }
        }
        final View f = target;
        if (f != null) f.requestFocus();
        if (turn != 0) turnPage(turn);
        post(() -> { if (f != null && f.isFocused()) keepInView(f); }); // positions are known after layout
    }

    /** The new page's words and rows come in from the side it lies on. */
    private void turnPage(int turn) {
        View[] words = { title, hint };
        for (int i = 0; i < words.length; i++) slideIn(words[i], turn * dp(24), 40 * i);
        for (int i = 0; i < list.getChildCount(); i++) slideIn(list.getChildAt(i), turn * dp(40), 28 * Math.min(9, i));
    }

    private static void slideIn(View v, float from, int delay) {
        v.setAlpha(0f);
        v.setTranslationX(from);
        v.animate().alpha(1f).translationX(0).setStartDelay(delay).setDuration(400).setInterpolator(Ui.EASE).start();
    }

    /** The list, and the cream highlight behind it that slides from row to row. */
    private final class Rows extends LinearLayout {
        boolean settleAtOnce;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring top = new Spring(34f, 0.5f, v -> invalidate());
        private final Spring tall = new Spring(34f, 0.5f, v -> invalidate());
        private final Spring seen = new Spring(24f, 0.01f, v -> invalidate());

        Rows(Context c) {
            super(c);
            setWillNotDraw(false);
            fill.setColor(Ui.CREAM);
        }

        void pointAt(Row r) {
            if (r.getHeight() == 0) return; // onLayout will come back to it
            Rect at = new Rect(0, 0, r.getWidth(), r.getHeight());
            offsetDescendantRectToMyCoords(r, at);
            if (settleAtOnce || seen.at() < 0.05f) {
                top.snap(at.top);
                tall.snap(at.height());
            } else {
                top.to(at.top);
                tall.to(at.height());
            }
            seen.to(1f);
        }

        /** A row lost focus. When no other row took it, the highlight goes too. */
        void check() { if (!(findFocus() instanceof Row)) seen.to(0f); }

        void noteSwitches() {
            for (int i = 0; i < getChildCount(); i++) {
                if (getChildAt(i) instanceof Row && ((Row) getChildAt(i)).kind == Row.SWITCH) {
                    switches.put(String.valueOf(getChildAt(i).getTag()), ((Row) getChildAt(i)).on);
                }
            }
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            View f = findFocus();
            if (f instanceof Row) pointAt((Row) f);
            settleAtOnce = false;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (seen.at() <= 0f) return;
            fill.setAlpha(Math.round(255 * Math.min(1f, seen.at())));
            c.drawRoundRect(getPaddingLeft(), top.at(), getWidth() - getPaddingRight(), top.at() + tall.at(), dp(14), dp(14), fill);
        }
    }

    void keepInView(View v) {
        Rect r = scroll.find(v);
        glide(r);
    }

    private void glide(Rect r) {
        if (list.getHeight() <= scroll.getHeight()) return;
        scroll.glideTo((r.top + r.bottom - scroll.getHeight()) / 2);
    }

    // ---------- rows ----------

    void add(View v) { list.addView(v); }

    void note(String s) {
        TextView t = Ui.text(getContext(), s, 15, Ui.MUTED, Ui.REGULAR);
        t.setLineSpacing(dp(3), 1f);
        t.setPadding(dp(18), dp(10), dp(18), dp(10));
        list.addView(t);
    }

    void link(String name, String detail, Runnable action) {
        list.addView(new Row(name, detail, null, null, Row.LINK, false, action));
    }

    void action(String name, String detail, Runnable action) {
        list.addView(new Row(name, detail, null, null, Row.PLAIN, false, action));
    }

    void value(String name, String detail, String value, Runnable action) {
        list.addView(new Row(name, detail, value, null, Row.PLAIN, false, action));
    }

    void toggle(String name, String detail, boolean on, Runnable action) {
        list.addView(new Row(name, detail, null, null, Row.SWITCH, on, action));
    }

    void app(AppStore.App a, String detail, boolean dim, Runnable action) {
        Row r = new Row(a.label, detail, null, a.art, Row.LINK, false, action);
        r.setTag(a.pkg); // two apps can share a name
        if (dim) r.dim();
        list.addView(r);
    }

    void appToggle(AppStore.App a, String detail, boolean on, Runnable action) {
        Row r = new Row(a.label, detail, null, a.art, Row.SWITCH, on, action);
        r.setTag(a.pkg);
        list.addView(r);
    }

    Row row(String name, String detail, Runnable action) {
        return new Row(name, detail, null, null, Row.PLAIN, false, action);
    }

    /** One choice. The highlight slides behind it when it is focused, and its words turn dark. */
    final class Row extends LinearLayout {
        static final int PLAIN = 0, LINK = 1, SWITCH = 2;

        private final TextView name, detail, value;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Icon chevron = new Icon(Icon.Kind.CHEVRON, dp(20), Ui.MUTED);
        private final int kind;
        private final boolean on;
        private ImageView picture;
        private float lit = 0f, knob;         // 0..1: under the highlight; switched on
        private ValueAnimator litAnim;

        Row(String n, String d, String v, Bitmap art, int kind, boolean on, Runnable action) {
            super(Panel.this.getContext());
            this.kind = kind;
            this.on = on;
            knob = on ? 1f : 0f;
            Context c = getContext();
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(56));
            setPadding(dp(18), dp(8), dp(kind == PLAIN ? 18 : kind == LINK ? 44 : 72), dp(8));
            setTag(n);
            setFocusable(true);
            setClickable(true);
            setDefaultFocusHighlightEnabled(false);
            setWillNotDraw(false);
            forceHasOverlappingRendering(false);
            LayoutParams lp = new LayoutParams(-1, -2);
            lp.bottomMargin = dp(2);
            setLayoutParams(lp);

            if (art != null) {
                picture = new ImageView(c);
                picture.setImageBitmap(art);
                LayoutParams al = new LayoutParams(dp(64), dp(36));
                al.rightMargin = dp(16);
                addView(picture, al);
            }
            LinearLayout words = new LinearLayout(c);
            words.setOrientation(VERTICAL);
            name = Ui.text(c, n, 17, Ui.CREAM, Ui.MEDIUM);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(name);
            detail = Ui.text(c, d == null ? "" : d, 14, Ui.MUTED, Ui.REGULAR);
            detail.setPadding(0, dp(3), 0, 0);
            if (d != null && !d.isEmpty()) words.addView(detail);
            addView(words, new LayoutParams(0, -2, 1f));
            value = Ui.text(c, v == null ? "" : v, 15, Ui.ACCENT, Ui.MEDIUM);
            if (v != null) {
                value.setPadding(dp(12), 0, 0, 0);
                addView(value);
            }
            setOnClickListener(x -> action.run());
            setOnFocusChangeListener((x, f) -> {
                if (litAnim != null) litAnim.cancel();
                if (getHeight() == 0) { // a page that has just been built starts out right
                    light(f ? 1f : 0f);
                } else {
                    litAnim = ValueAnimator.ofFloat(lit, f ? 1f : 0f);
                    litAnim.setDuration(130);
                    litAnim.addUpdateListener(a -> light((float) a.getAnimatedValue()));
                    litAnim.start();
                }
                if (f) list.pointAt(this); else list.post(list::check);
                if (f && !scroll.isLayoutRequested()) keepInView(this);
            });
        }

        private void light(float t) {
            lit = t;
            name.setTextColor(Ui.mix(Ui.CREAM, Ui.INK, t));
            detail.setTextColor(Ui.mix(Ui.MUTED, 0xFF5E524A, t));
            value.setTextColor(Ui.mix(Ui.ACCENT, Ui.INK, t));
            chevron.setColour(Ui.mix(Ui.MUTED, Ui.INK, t));
            invalidate();
        }

        /** The page was built again because this was switched: show it sliding over. */
        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            Boolean before = kind == SWITCH ? switches.remove(String.valueOf(getTag())) : null;
            if (before == null || before == on) return;
            ValueAnimator slide = ValueAnimator.ofFloat(before ? 1f : 0f, on ? 1f : 0f);
            slide.setDuration(300);
            slide.setInterpolator(Ui.EASE);
            slide.addUpdateListener(a -> { knob = (float) a.getAnimatedValue(); invalidate(); });
            knob = before ? 1f : 0f;
            slide.start();
        }

        void dim() {
            name.setAlpha(0.6f);
            if (picture != null) picture.setAlpha(0.45f);
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return kind == SWITCH ? "android.widget.Switch" : super.getAccessibilityClassName();
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float cy = getHeight() / 2f;
            if (kind == LINK) {
                int s = dp(20), x = getWidth() - dp(16) - s, y = Math.round(cy) - s / 2;
                chevron.setBounds(x, y, x + s, y + s);
                chevron.draw(c);
            } else if (kind == SWITCH) {
                float w = dp(38), h = dp(22), x = getWidth() - dp(18) - w;
                p.setColor(Ui.mix(Ui.mix(0xFF4A403A, 0xFFB9ADA2, lit), Ui.mix(Ui.ACCENT, 0xFFC96F2B, lit), knob));
                c.drawRoundRect(x, cy - h / 2, x + w, cy + h / 2, h / 2, h / 2, p);
                p.setColor(Ui.mix(Ui.CREAM, Ui.mix(Ui.INK, Ui.CREAM, lit), knob));
                c.drawCircle(x + h / 2 + (w - h) * knob, cy, h / 2 - dp(3), p);
            }
        }
    }

    private int dp(float v) { return Ui.dp(getContext(), v); }
}
