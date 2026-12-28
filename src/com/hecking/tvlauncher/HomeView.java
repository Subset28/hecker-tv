package com.hecking.tvlauncher;

import android.view.ViewTreeObserver;
import android.graphics.Point;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;

/** The home screen: a quiet header with the time (or the show in focus), then rows of tiles. */
final class HomeView extends Glide.Column {

    interface Host {
        void onOpen(TileView tile);
        void onHold(TileView tile);
        /** A show came into focus, or null when anything else did. */
        void onShowFocus(Plex.Item show);
        void onInputs();
        void onSearch();
        void onSettings();
        void onScrolled(int y);
    }

    private static final int HERO_TALL = 262, HERO_SHORT = 226; // dp. Short: both rows fit on one screen

    private final Host host;
    private final LinearLayout rows;
    private final FrameLayout hero;
    private final LinearLayout idle, show;
    private final TextView greeting, showTitle, showSubtitle, showDetail, weather;
    private final TextClock smallClock, big;
    private final List<TileView> tiles = new ArrayList<>();
    private List<Plex.Item> shows = new ArrayList<>();
    private boolean showing = false;
    private int lastShow = -1;                // where in the row the show in the header sits
    private final List<GlassButton> buttons = new ArrayList<>();

    HomeView(Context c, Host host) {
        super(c);
        this.host = host;
        LinearLayout page = new LinearLayout(c);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.setPadding(0, 0, 0, dp(28));

        hero = new FrameLayout(c);
        hero.setPadding(dp(Ui.EDGE), dp(30), dp(Ui.EDGE), dp(18));

        // top line: weather on the left, buttons on the right
        LinearLayout status = new LinearLayout(c);
        status.setGravity(Gravity.CENTER_VERTICAL);
        smallClock = clock(18, "h:mm", "H:mm", Ui.MEDIUM);
        smallClock.setPadding(0, 0, dp(18), 0);
        smallClock.setAlpha(0f); // it keeps its place; the weather slides over it while it is not needed
        smallClock.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (!showing) weatherLeft(); });
        status.addView(smallClock);
        weather = Ui.text(c, "", 16, Ui.CREAM, Ui.REGULAR);
        weather.setCompoundDrawablePadding(dp(8));
        weather.setGravity(Gravity.CENTER_VERTICAL);
        status.addView(weather);
        hero.addView(status, new FrameLayout.LayoutParams(-2, dp(40), Gravity.TOP | Gravity.START));

        LinearLayout dock = new LinearLayout(c);
        dock.setClipChildren(false);
        button(dock, "Inputs", Icon.Kind.INPUTS, host::onInputs);
        button(dock, "Search", Icon.Kind.SEARCH, host::onSearch);
        button(dock, "Settings", Icon.Kind.SETTINGS, host::onSettings);
        hero.setClipChildren(false); // words slide in from past the margins
        hero.setClipToPadding(false);
        hero.addView(dock, new FrameLayout.LayoutParams(-2, dp(40), Gravity.TOP | Gravity.END));

        idle = column(c);
        greeting = Ui.text(c, "", 17, Ui.ACCENT, Ui.MEDIUM);
        idle.addView(greeting);
        big = clock(76, "h:mm", "H:mm", Ui.LIGHT);
        big.setLetterSpacing(-0.02f);
        big.setPadding(0, dp(4), 0, dp(2));
        idle.addView(big);
        idle.addView(clock(17, "EEEE, MMMM d", "EEEE, MMMM d", Ui.REGULAR));
        hero.addView(idle, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));

        show = column(c);
        showTitle = Ui.text(c, "", 38, Ui.CREAM, Ui.MEDIUM);
        showTitle.setMaxLines(1); // a second line would run into the clock
        showTitle.setEllipsize(TextUtils.TruncateAt.END);
        show.addView(showTitle);
        showSubtitle = Ui.text(c, "", 18, Ui.CREAM, Ui.REGULAR);
        showSubtitle.setSingleLine(true);
        showSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        showSubtitle.setPadding(0, dp(10), 0, 0);
        show.addView(showSubtitle);
        showDetail = Ui.text(c, "", 15, Ui.MUTED, Ui.REGULAR);
        showDetail.setPadding(0, dp(8), 0, 0);
        show.addView(showDetail);
        show.setAlpha(0f);
        // long titles reach past the shaded side of the artwork, so the words carry their own soft shade
        for (TextView t : new TextView[] { showTitle, showSubtitle, showDetail }) t.setShadowLayer(dp(6), 0, dp(1), 0xB3000000);
        hero.addView(show, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.START));

        // fading these piece by piece looks the same, and saves a full-screen copy on every frame
        forceHasOverlappingRendering(false);
        hero.forceHasOverlappingRendering(false);
        idle.forceHasOverlappingRendering(false);
        show.forceHasOverlappingRendering(false);
        page.addView(hero, new LinearLayout.LayoutParams(-1, dp(HERO_TALL)));
        rows = new LinearLayout(c);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        page.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        addView(page, new LayoutParams(-1, -2));
    }

    // ---------- content ----------

    void setGreeting(String s) {
        if (!s.contentEquals(greeting.getText())) greeting.setText(s);
    }

    void setWeather(Weather w) {
        if (weather.length() == 0) { // the first reading
            weather.setAlpha(0f);
            weather.animate().alpha(1f).setDuration(500).start();
        }
        weather.setText(w.text);
        weather.setCompoundDrawablesWithIntrinsicBounds(new Icon(w.icon, dp(22), Ui.CREAM), null, null, null);
    }

    /** Lays the rows out again. The tile that had focus gets it back. */
    void bind(List<AppStore.Section> sections, List<Plex.Item> plex) {
        View f = findFocus();
        String key = f instanceof TileView ? ((TileView) f).key : null;
        Map<String, TileView> old = new HashMap<>();
        Map<String, Point> was = new HashMap<>(); // where everything stood, so it can glide to its new place
        boolean glide = isLaidOut() && !tiles.isEmpty();
        for (TileView t : tiles) {
            old.put(t.key, t);
            was.put(t.key, spot(t));
        }
        for (int i = 0; i < rows.getChildCount(); i++) {
            View v = rows.getChildAt(i);
            if (v instanceof TextView) was.put("#" + ((TextView) v).getText(), spot(v));
        }
        for (int i = 0; i < idle.getChildCount(); i++) was.put("idle" + i, spot(idle.getChildAt(i)));
        float bigWas = big.getTextSize();
        int bigHeight = big.getHeight();

        int blocked = getDescendantFocusability();
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS); // or a button would light up while the rows are away
        for (TileView t : tiles) ((ViewGroup) t.getParent()).removeView(t);
        rows.removeAllViews();
        tiles.clear();
        shows = plex;

        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) hero.getLayoutParams();
        lp.height = dp(plex.isEmpty() ? HERO_TALL : HERO_SHORT);
        hero.setLayoutParams(lp);
        big.setTextSize(plex.isEmpty() ? 76 : 62);

        if (!plex.isEmpty()) {
            rows.addView(heading("Continue watching"));
            Glide.Row row = new Glide.Row(getContext());
            row.setPadding(dp(Ui.EDGE), 0, dp(Ui.EDGE), 0);
            LinearLayout line = new LinearLayout(getContext());
            line.setClipChildren(false);
            for (Plex.Item it : plex) {
                TileView t = tile(old.remove(it.key), it.key, it.title, false);
                t.setArt(it.tile);
                t.setProgress(it.progress);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
                tl.rightMargin = it == plex.get(plex.size() - 1) ? 0 : dp(Ui.TILE_GAP);
                line.addView(t, tl);
            }
            row.addView(line);
            rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        for (AppStore.Section s : sections) {
            rows.addView(heading(s.title));
            TileGrid grid = new TileGrid(getContext());
            for (AppStore.App a : s.apps) {
                TileView t = tile(old.remove(a.pkg), a.pkg, a.label, true);
                t.setArt(a.art);
                t.setOnLongClickListener(v -> { host.onHold(t); return true; });
                grid.add(t);
            }
            rows.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        }
        if (sections.isEmpty()) {
            TextView none = Ui.text(getContext(), "Every app is hidden. Open Settings, then Apps, to bring some back.",
                    17, Ui.MUTED, Ui.REGULAR);
            none.setPadding(dp(Ui.EDGE), dp(12), dp(Ui.EDGE), 0);
            rows.addView(none);
        }
        setDescendantFocusability(blocked);
        if (glide) glideFrom(was, bigWas, bigHeight);
        if (key != null) focusOn(key);
    }

    // ---------- motion ----------

    /** Where a view stands on the page, not counting any motion under way. */
    private Point spot(View v) {
        Rect r = find(v);
        return new Point(r.left, r.top);
    }

    /** After the rows were rebuilt: what was here glides to its new place, what is new rises in. */
    private void glideFrom(Map<String, Point> was, float bigWas, int bigHeight) {
        List<View> all = new ArrayList<>(tiles);
        for (int i = 0; i < rows.getChildCount(); i++) if (rows.getChildAt(i) instanceof TextView) all.add(rows.getChildAt(i));
        for (View v : all) if (!was.containsKey(nameOf(v))) v.setAlpha(0f); // not even for one frame
        getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                getViewTreeObserver().removeOnPreDrawListener(this);
                int fresh = 0;
                for (View v : all) {
                    Point p = was.get(nameOf(v));
                    if (p == null) enter(v, 180 + 45 * Math.min(8, fresh++)); else slideFrom(v, p);
                }
                for (int i = 0; i < idle.getChildCount(); i++) {
                    View v = idle.getChildAt(i);
                    Point p = was.get("idle" + i);
                    if (v == big) p.y += bigHeight - big.getHeight(); // it grows from its foot
                    slideFrom(v, p);
                }
                if (bigWas != big.getTextSize()) {
                    big.setPivotX(0);
                    big.setPivotY(big.getHeight());
                    big.setScaleX(bigWas / big.getTextSize());
                    big.setScaleY(bigWas / big.getTextSize());
                    big.animate().scaleX(1f).scaleY(1f).start();
                }
                return true;
            }
        });
    }

    private static String nameOf(View v) { return v instanceof TileView ? ((TileView) v).key : "#" + ((TextView) v).getText(); }

    private void slideFrom(View v, Point was) {
        Point now = spot(v);
        if (now.equals(was)) return;
        v.setTranslationX(v.getTranslationX() + was.x - now.x);
        v.setTranslationY(v.getTranslationY() + was.y - now.y);
        v.animate().translationX(0).translationY(0).setStartDelay(0).setDuration(520).setInterpolator(Ui.EASE).start();
    }

    private void enter(View v, int delay) {
        v.setAlpha(0f);
        v.setTranslationX(0);
        v.setTranslationY(dp(28));
        v.animate().alpha(1f).translationX(0).translationY(0).setStartDelay(delay).setDuration(520).setInterpolator(Ui.EASE).start();
    }

    /** Coming home: the time first, then the rows rise in one after the other. */
    void arrive() {
        for (int i = 0; i < idle.getChildCount(); i++) enter(idle.getChildAt(i), 40 * i);
        if (showing) words(0);
        int block = 0;
        for (int i = 0; i < rows.getChildCount(); i++) {
            View v = rows.getChildAt(i);
            if (v instanceof TextView) {
                enter(v, 70 + 90 * Math.min(3, block++));
                continue;
            }
            List<View> in = new ArrayList<>();
            if (v instanceof TileGrid) in.addAll(((TileGrid) v).order);
            else for (TileView t : tiles) if (t.getParent().getParent() == v) in.add(t);
            int wide = v instanceof TileGrid ? ((TileGrid) v).columns() : in.size();
            for (int n = 0; n < in.size(); n++) {
                enter(in.get(n), 40 + 90 * Math.min(3, block) + 38 * Math.min(5, n % wide) + 60 * Math.min(3, n / wide));
            }
        }
    }

    /** An app is opening out of this tile: everything else steps back. */
    void leave(View chosen) {
        for (TileView t : tiles) if (t != chosen) fade(t, 0.15f, 260);
        for (int i = 0; i < rows.getChildCount(); i++) if (rows.getChildAt(i) instanceof TextView) fade(rows.getChildAt(i), 0.15f, 260);
    }

    /** The app did not take over the screen after all. */
    void stay() {
        for (TileView t : tiles) fade(t, 1f, 260);
        for (int i = 0; i < rows.getChildCount(); i++) if (rows.getChildAt(i) instanceof TextView) fade(rows.getChildAt(i), 1f, 260);
    }

    private static void fade(View v, float to, int ms) {
        v.animate().alpha(to).setStartDelay(0).setDuration(ms).setInterpolator(Ui.EASE).start();
    }

    /** The show's words come in one line after the other, from the side the remote is moving towards. */
    private void words(int from) {
        int n = 0;
        for (TextView t : new TextView[] { showTitle, showSubtitle, showDetail }) {
            t.setAlpha(0f);
            t.setTranslationX(from * dp(36));
            t.setTranslationY(from == 0 ? dp(14) : 0);
            t.animate().alpha(1f).translationX(0).translationY(0).setStartDelay(50 * n++).setDuration(460)
                    .setInterpolator(Ui.EASE).start();
        }
    }

    private void weatherLeft() { weather.setTranslationX(-smallClock.getWidth()); }

    /** Buttons to the left of an open one make room for its name. */
    private void makeRoom() {
        float push = 0;
        for (int i = buttons.size() - 1; i >= 0; i--) {
            buttons.get(i).setTranslationX(-push);
            push += buttons.get(i).reach();
        }
    }

    List<Plex.Item> shownShows() { return shows; }

    TileView tile(String key) {
        for (TileView t : tiles) if (t.key.equals(key)) return t;
        return null;
    }

    /** Focuses that tile, else the first app, else the first button. */
    void focusOn(String key) {
        View t = key == null ? null : tile(key);
        if (t == null) {
            for (TileView v : tiles) if (v.getParent() instanceof TileGrid) { t = v; break; }
        }
        final View target = t;
        // after layout: gliding needs to know where the tile is
        post(() -> {
            if (target != null && target.isAttachedToWindow()) target.requestFocus();
            else if (findFocus() == null) requestFocus();
        });
    }

    /** Left and right stay in their row. Without this, right from the last button jumps to a show off the edge. */
    @Override
    public View focusSearch(View focused, int direction) {
        View next = super.focusSearch(focused, direction);
        if (direction != View.FOCUS_LEFT && direction != View.FOCUS_RIGHT) return next;
        boolean sameRow = next != null && next.getParent() == focused.getParent() && next.getTop() == focused.getTop();
        return sameRow ? next : focused;
    }

    // ---------- pieces ----------

    /** The tile that was there before when it still fits, so that it keeps its picture and its motion. */
    private TileView tile(TileView before, String key, String label, boolean named) {
        if (before != null && before.label().equals(label)) {
            tiles.add(before);
            return before;
        }
        TileView t = new TileView(getContext(), key, label, named, this::onTileFocus);
        t.setOnClickListener(v -> host.onOpen(t));
        tiles.add(t);
        return t;
    }

    void onTileFocus(TileView t) {
        keepInView(t);
        Plex.Item item = null;
        for (Plex.Item it : shows) if (it.key.equals(t.key)) item = it;
        if (item != null && t.getParent().getParent() instanceof Glide.Row) ((Glide.Row) t.getParent().getParent()).reveal(t);
        setShow(item);
        host.onShowFocus(item);
    }

    /** The top of the page as long as the tile fits there; otherwise the tile's row, a little above the middle. */
    void keepInView(View t) {
        Rect r = find(t);
        if (r.bottom <= getHeight()) glideTo(0);
        else glideTo(r.top - Math.round(getHeight() * 0.38f));
    }

    private void setShow(Plex.Item item) {
        boolean on = item != null;
        if (on) {
            int at = shows.indexOf(item);
            boolean changed = !showing || !item.title.contentEquals(showTitle.getText())
                    || !item.subtitle.contentEquals(showSubtitle.getText()) || !item.detail.contentEquals(showDetail.getText());
            showTitle.setText(item.title);
            showSubtitle.setText(item.subtitle);
            showSubtitle.setVisibility(item.subtitle.isEmpty() ? GONE : VISIBLE);
            showDetail.setText(item.detail);
            showDetail.setVisibility(item.detail.isEmpty() ? GONE : VISIBLE);
            if (changed) words(showing ? Integer.signum(at - lastShow) : 0);
            lastShow = at;
        }
        if (on == showing) return;
        showing = on;
        idle.animate().alpha(on ? 0f : 1f).translationY(on ? -dp(14) : 0).setDuration(340).setInterpolator(Ui.EASE).start();
        show.animate().alpha(on ? 1f : 0f).setDuration(on ? 200 : 260).start();
        smallClock.animate().alpha(on ? 1f : 0f).setDuration(on ? 340 : 160).start();
        weather.animate().translationX(on ? 0 : -smallClock.getWidth()).setDuration(380).setInterpolator(Ui.EASE).start();
    }

    private TextView heading(String s) {
        TextView t = Ui.text(getContext(), s, 16, Ui.CREAM, Ui.MEDIUM);
        t.setPadding(dp(Ui.EDGE), dp(2), dp(Ui.EDGE), dp(17));
        return t;
    }

    private void button(LinearLayout dock, String name, Icon.Kind kind, Runnable action) {
        GlassButton b = new GlassButton(getContext(), name, kind, action, () -> {
            glideTo(0);
            setShow(null);
            host.onShowFocus(null);
        }, this::makeRoom);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(12);
        dock.addView(b, lp);
        buttons.add(b);
    }

    private TextClock clock(float sp, String h12, String h24, String family) {
        TextClock t = new TextClock(getContext());
        t.setFormat12Hour(h12);
        t.setFormat24Hour(h24);
        t.setTextSize(sp);
        t.setTextColor(Ui.CREAM);
        t.setIncludeFontPadding(false);
        t.setTypeface(android.graphics.Typeface.create(family, android.graphics.Typeface.NORMAL));
        return t;
    }

    private static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    @Override
    protected void onScrollChanged(int l, int t, int ol, int ot) {
        super.onScrollChanged(l, t, ol, ot);
        hero.setAlpha(Math.max(0f, 1f - (float) t / dp(110))); // gone before it could be cut in half
        host.onScrolled(t);
    }

    private int dp(float v) { return Ui.dp(getContext(), v); }
}
