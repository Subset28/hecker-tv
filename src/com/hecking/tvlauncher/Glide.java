package com.hecking.tvlauncher;

import android.content.Context;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;

/**
 * Scroll views that move on their own terms. Android's versions jump just far enough to uncover the
 * focused view; these ease it to a comfortable place, and keep up when a direction is held down.
 */
final class Glide {

    private static final float SPEED = 17f;

    private Glide() { }

    static class Column extends ScrollView {
        private final Spring glide = new Spring(SPEED, 0.5f, v -> scrollTo(0, Math.round(v)));

        Column(Context c) {
            super(c);
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setFocusable(false);
            setClipChildren(false);
            setClipToPadding(false);
        }

        /** Where a view inside sits, in scroll coordinates. */
        Rect find(View v) {
            Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
            offsetDescendantRectToMyCoords(v, r);
            return r;
        }

        void glideTo(int y) {
            int max = getChildCount() == 0 ? 0 : Math.max(0, getChildAt(0).getHeight() - getHeight());
            y = Math.max(0, Math.min(max, y));
            if (!glide.running()) glide.snap(getScrollY()); // the list may have been laid out again since
            glide.to(y);
        }

        void jumpTo(int y) {
            glide.stop();
            scrollTo(0, y);
        }

        @Override public boolean executeKeyEvent(KeyEvent e) { return false; }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; }
    }

    static class Row extends HorizontalScrollView {
        private final Spring glide = new Spring(SPEED, 0.5f, v -> scrollTo(Math.round(v), 0));

        Row(Context c) {
            super(c);
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setFocusable(false);
            setClipChildren(false);
            setClipToPadding(false);
        }

        /** Keeps the view, and a peek of its neighbour, inside the screen margins. */
        void reveal(View v) {
            Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
            offsetDescendantRectToMyCoords(v, r);
            int margin = Ui.dp(getContext(), Ui.EDGE), peek = Ui.dp(getContext(), 60);
            int max = Math.max(0, getChildAt(0).getWidth() + getPaddingLeft() + getPaddingRight() - getWidth());
            int x = glide.running() ? Math.round(glide.target()) : getScrollX();
            if (r.right + margin + peek > x + getWidth()) x = r.right + margin + peek - getWidth();
            if (r.left - margin - peek < x) x = r.left - margin - peek;
            x = Math.max(0, Math.min(max, x));
            if (!glide.running()) glide.snap(getScrollX());
            glide.to(x);
        }

        @Override public boolean executeKeyEvent(KeyEvent e) { return false; }
        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; }
    }
}
