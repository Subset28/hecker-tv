package com.hecking.tvlauncher;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Tiles in equal columns. Moving one slides the others out of the way instead of rebuilding the grid. */
final class TileGrid extends ViewGroup {

    final List<TileView> order = new ArrayList<>();
    private final int edge, gap;
    private int columns = 5;

    TileGrid(Context c) {
        super(c);
        edge = Ui.dp(c, Ui.EDGE);
        gap = Ui.dp(c, Ui.TILE_GAP);
        setClipChildren(false);
        setClipToPadding(false);
    }

    void add(TileView t) {
        order.add(t);
        addView(t);
    }

    int columns() { return columns; }

    /** Moves a tile to another place in this grid. False when it is already at that end. */
    boolean move(TileView t, int delta) {
        int from = order.indexOf(t);
        int to = Math.max(0, Math.min(order.size() - 1, from + delta));
        if (from < 0 || to == from) return false;
        final List<TileView> before = new ArrayList<>(order);
        final int[] x = new int[before.size()], y = new int[before.size()];
        for (int i = 0; i < before.size(); i++) {
            x[i] = before.get(i).getLeft();
            y[i] = before.get(i).getTop();
        }
        order.remove(from);
        order.add(to, t);
        place();
        for (int i = 0; i < before.size(); i++) {
            TileView v = before.get(i);
            int dx = x[i] - v.getLeft(), dy = y[i] - v.getTop();
            if (dx == 0 && dy == 0) continue;
            v.setTranslationX(v.getTranslationX() + dx);
            v.setTranslationY(v.getTranslationY() + dy);
            v.animate().translationX(0).translationY(0).setStartDelay(0).setDuration(340).setInterpolator(Ui.EASE).start();
        }
        return true;
    }

    List<String> keys() {
        List<String> out = new ArrayList<>();
        for (TileView t : order) out.add(t.key);
        return Collections.unmodifiableList(out);
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        int width = MeasureSpec.getSize(ws);
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(unspecified, unspecified);
        int tw = Ui.dp(getContext(), Ui.TILE_W), th = Ui.dp(getContext(), Ui.TILE_H + Ui.TILE_LABEL);
        columns = Math.max(1, (width - 2 * edge + gap) / (tw + gap));
        int rows = (order.size() + columns - 1) / columns;
        setMeasuredDimension(width, rows * th);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        place();
    }

    private void place() {
        for (int i = 0; i < order.size(); i++) {
            View v = order.get(i);
            int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
            int x = edge + (i % columns) * (w + gap), y = (i / columns) * h;
            v.layout(x, y, x + w, y + h);
        }
    }
}
