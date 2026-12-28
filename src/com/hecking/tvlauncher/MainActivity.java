package com.hecking.tvlauncher;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The home screen. This class owns what is going on (focus, moving, timers, launching); HomeView, Panel and
 * Backdrop draw it, and AppStore, Plex and Weather supply it.
 */
public class MainActivity extends Activity implements HomeView.Host {

    private static final int REQ_STORAGE = 1, REQ_VOICE = 77;
    private static final long MINUTE = 60_000, WEATHER_EVERY = 20 * MINUTE, WEATHER_RETRY = 2 * MINUTE;
    private static final long PLEX_RETRY = 20_000;
    private static final int PLEX_RETRIES = 10;
    private static final long ART_DELAY = 220; // skimming along a row should not fetch every picture
    private static final String KEY_PLEX_ON = "show_plex_row", KEY_SCENE = "scene";
    private static final String KEY_PHOTOS = "photos";
    private static final int SLOW_FADE = 1800;

    private final Handler ui = new Handler(Looper.getMainLooper());
    // pictures are decoded at low priority, so they never take time from an animation
    private final ExecutorService io = Executors.newFixedThreadPool(3, r -> new Thread(() -> {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        r.run();
    }, "io"));

    private SharedPreferences prefs;
    private AppStore store;
    private Pages pages;
    Plex plex;

    private Backdrop backdrop;
    private HomeView home;
    private Panel panel;
    private TextView moveHint;

    private boolean started = false;
    private Bitmap photo;                  // the photo in the current light
    private Backdrop.Scene scene;
    private Photos.Photo picture;
    private Plex.Item focusedShow;
    private List<Plex.Item> shows = new ArrayList<>();
    private int plexLoad = 0, plexTries = 0;

    private TileView moving;               // the tile being moved, or null
    private boolean holdNotReleased;       // OK is still down from the long press that started the move

    // ---------- life of the screen ----------

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        SettingsBackup.restore(this, prefs, false);
        // Android 9-10: the settings copy and plex.json in /sdcard/tvhome need the storage permission
        if (Build.VERSION.SDK_INT < 30 && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE }, REQ_STORAGE);
        }
        store = new AppStore(this, prefs);
        plex = new Plex(this);

        FrameLayout root = new FrameLayout(this);
        backdrop = new Backdrop(this);
        root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        home = new HomeView(this, this);
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));
        panel = new Panel(this, this::onPanelClosed);
        root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        moveHint = Ui.text(this, "", 15, Ui.INK, Ui.MEDIUM);
        moveHint.setBackground(Ui.round(Ui.ACCENT, Ui.dp(this, 22)));
        moveHint.setGravity(Gravity.CENTER);
        moveHint.setPadding(Ui.dp(this, 22), 0, Ui.dp(this, 22), 0);
        moveHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hint = new FrameLayout.LayoutParams(-2, Ui.dp(this, 44), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hint.topMargin = Ui.dp(this, 28);
        root.addView(moveHint, hint);
        setContentView(root);
        getWindow().setBackgroundDrawable(null); // the backdrop covers everything
        pages = new Pages(this, store, panel);

        // for as long as the launcher lives, so changes made while another app is open are not missed
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);

        store.load();
        bindHome();
        home.focusOn(null);
        loadArt();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        everyMinute.run();
        weatherTick.run();
        plexTries = 0;
        loadPlex();
        ui.removeCallbacks(stay);
        if (!panel.isOpen()) {
            home.arrive();
            backdrop.arrive();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        drop();
        ui.removeCallbacks(everyMinute);
        ui.removeCallbacks(weatherTick);
        ui.removeCallbacks(plexRetry);
        JSONObject copy = SettingsBackup.snapshot(prefs);
        io.execute(() -> SettingsBackup.save(getApplicationContext(), copy));
    }

    /** Another app is on screen: give back what can be made again. TVs have little memory, and a small launcher is closed last. */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) plex.dropBackdrops();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(packages);
        ui.removeCallbacksAndMessages(null);
        io.shutdown();
    }

    /** The Home button. Already here: back to the top. Coming from an app: everything as it was left. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        drop();
        panel.close();
        if (!started) return;
        ui.removeCallbacks(stay);
        home.stay(); // Home was pressed while an app was still opening
        home.focusOn(null);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != REQ_STORAGE || results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED) return;
        // the first start ran before storage was allowed: bring the saved layout back now
        SettingsBackup.restore(this, prefs, true);
        store.load();
        scene = null;
        picture = null;
        updateScene();
        bindHome();
        loadPlex();
    }

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (i.getData() != null) store.forgetArt(i.getData().getSchemeSpecificPart());
            ui.removeCallbacks(reloadApps);
            ui.postDelayed(reloadApps, 400); // an update arrives as several messages
        }
    };

    private final Runnable reloadApps = () -> {
        drop();
        store.load();
        bindHome();
        panel.refresh();
        loadArt();
    };

    private void bindHome() { home.bind(store.sections(), shows); }

    private void loadArt() {
        for (AppStore.App a : store.apps) {
            if (a.art != null) continue;
            io.execute(() -> {
                Bitmap b = TileArt.forApp(this, a);
                ui.post(() -> {
                    if (b == null || store.find(a.pkg) != a) return; // the list was reloaded meanwhile
                    store.keepArt(a, b);
                    TileView t = home.tile(a.pkg);
                    if (t != null) t.setArt(b);
                });
            });
        }
    }

    // ---------- time, light, weather ----------

    private final Runnable everyMinute = new Runnable() {
        @Override
        public void run() {
            ui.removeCallbacks(this);
            int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            home.setGreeting(h >= 5 && h < 12 ? "Good morning" : h >= 12 && h < 17 ? "Good afternoon" : "Good evening");
            updateScene();
            ui.postDelayed(this, MINUTE - System.currentTimeMillis() % MINUTE + 50);
        }
    };

    private void updateScene() {
        Backdrop.Scene want = pinnedScene();
        if (want == null) want = Backdrop.Scene.at(Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        final Photos.Photo next = Photos.at(photoKind(), want, System.currentTimeMillis());
        if (next == picture && (want == scene || !next.relight)) return;
        scene = want;
        picture = next;
        final Backdrop.Scene painting = want;
        DisplayMetrics d = getResources().getDisplayMetrics();
        final int w = Math.min(1920, d.widthPixels), h = Math.round((float) w * d.heightPixels / d.widthPixels);
        io.execute(() -> {
            Bitmap b = Backdrop.paintPhoto(this, next, w, h, painting);
            if (b == null) b = Backdrop.paintPhoto(this, Photos.HOME, w, h, painting);
            final Bitmap ready = b;
            ui.post(() -> {
                if (ready == null || next != picture || next.relight && painting != scene) return;
                photo = ready;
                if (focusedShow == null) backdrop.show(photo, SLOW_FADE);
            });
        });
    }

    /** The light chosen in Settings, or null to follow the time of day. */
    private Backdrop.Scene pinnedScene() {
        String s = prefs.getString(KEY_SCENE, "");
        for (Backdrop.Scene x : Backdrop.Scene.values()) if (x.name().equals(s)) return x;
        return null;
    }

    Photos.Kind photoKind() {
        String s = prefs.getString(KEY_PHOTOS, "");
        for (Photos.Kind k : Photos.Kind.values()) if (k.name().equals(s)) return k;
        return Photos.Kind.ALL;
    }

    void nextPhotoKind() {
        Photos.Kind[] all = Photos.Kind.values();
        prefs.edit().putString(KEY_PHOTOS, all[(photoKind().ordinal() + 1) % all.length].name()).apply();
        updateScene();
    }

    String sceneName() {
        Backdrop.Scene s = pinnedScene();
        return s == null ? "Automatic" : s.title;
    }

    boolean sceneIsAutomatic() { return pinnedScene() == null; }

    void nextScene() {
        Backdrop.Scene s = pinnedScene();
        int next = s == null ? 0 : s.ordinal() + 1;
        Backdrop.Scene[] all = Backdrop.Scene.values();
        prefs.edit().putString(KEY_SCENE, next < all.length ? all[next].name() : "").apply();
        updateScene();
    }

    private final Runnable weatherTick = new Runnable() {
        @Override
        public void run() {
            ui.removeCallbacks(this);
            ui.postDelayed(this, WEATHER_EVERY);
            io.execute(() -> {
                Weather w = Weather.load();
                ui.post(() -> {
                    if (w != null) {
                        home.setWeather(w);
                    } else if (started) { // keep the last reading, and try again soon
                        ui.removeCallbacks(this);
                        ui.postDelayed(this, WEATHER_RETRY);
                    }
                });
            });
        }
    };

    // ---------- continue watching ----------

    boolean plexOn() { return prefs.getBoolean(KEY_PLEX_ON, false); }

    void setPlexOn(boolean on) {
        prefs.edit().putBoolean(KEY_PLEX_ON, on).apply();
        plexTries = 0;
        loadPlex();
    }

    private final Runnable plexRetry = this::loadPlex;

    private void loadPlex() {
        final int load = ++plexLoad;
        ui.removeCallbacks(plexRetry);
        if (!plexOn()) {
            setShows(new ArrayList<>());
            return;
        }
        io.execute(() -> {
            List<Plex.Item> found = plex.load();
            ui.post(() -> {
                if (load != plexLoad) return; // a newer load is on its way
                if (found != null) {
                    setShows(found);
                } else if (started && plexTries++ < PLEX_RETRIES) { // after a power cut the TV is up before the network
                    ui.postDelayed(plexRetry, PLEX_RETRY);
                }
            });
            if (found != null) plex.askAhead(found);
        });
    }

    private void setShows(List<Plex.Item> now) {
        boolean same = now.size() == shows.size();
        for (int i = 0; same && i < now.size(); i++) {
            same = now.get(i).key.equals(shows.get(i).key) && now.get(i).progress == shows.get(i).progress;
        }
        if (same) return;
        shows = now;
        if (moving == null) bindHome(); // else when it is dropped
    }

    @Override
    public void onShowFocus(Plex.Item show) {
        focusedShow = show;
        ui.removeCallbacks(settleBackdrop);
        ui.postDelayed(settleBackdrop, ART_DELAY);
    }

    private final Runnable settleBackdrop = () -> {
        final Plex.Item show = focusedShow;
        if (show == null) {
            backdrop.show(photo);
            return;
        }
        final int w = 1280, h = 720;
        io.execute(() -> {
            Bitmap b = plex.backdrop(show, w, h);
            // no picture: the usual view, not the last show's artwork
            ui.post(() -> { if (show == focusedShow) backdrop.show(b != null ? b : photo); });
        });
    };

    // ---------- home screen events ----------

    @Override
    public void onOpen(TileView t) { openApp(t.key.startsWith("plex:") ? Plex.PACKAGE : t.key, t); }

    @Override
    public void onHold(TileView t) {
        holdNotReleased = true;
        pickUp(t);
    }

    @Override public void onInputs() { openPanel(pages.inputs()); }
    @Override public void onSearch() { openPanel(pages.search()); }
    @Override public void onSettings() { openPanel(pages.settings()); }

    @Override
    public void onScrolled(int y) { backdrop.setDim((float) y / Ui.dp(this, 260)); }

    private void openPanel(Panel.Page p) {
        home.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        home.animate().alpha(0f).scaleX(0.965f).scaleY(0.965f).setDuration(220).setInterpolator(Ui.EASE)
                .withEndAction(() -> home.setVisibility(View.INVISIBLE)).start();
        panel.open(p);
    }

    private void onPanelClosed() {
        home.animate().cancel();
        home.setVisibility(View.VISIBLE);
        home.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(Ui.EASE).withEndAction(null).start();
        home.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        bindHome();
        home.focusOn(null);
    }

    // ---------- moving an app ----------

    void moveFromSettings(String pkg) {
        panel.close();
        home.focusOn(pkg);
        home.post(() -> {
            TileView t = home.tile(pkg);
            if (t != null) {
                holdNotReleased = true; // the OK press that chose Move has not come up yet, or just did
                pickUp(t);
            }
        });
    }

    private void pickUp(TileView t) {
        moving = t;
        t.setPressed(false);
        t.setLifted(true);
        moveHint.setText("Moving " + t.label() + "   \u00B7   Arrows to move   \u00B7   OK when done");
        moveHint.setVisibility(View.VISIBLE);
        moveHint.setAlpha(0f);
        moveHint.setTranslationY(-Ui.dp(this, 24));
        moveHint.animate().alpha(1f).translationY(0).setDuration(340).setInterpolator(Ui.EASE).withEndAction(null).start();
    }

    private void drop() {
        if (moving == null) return;
        moving.setLifted(false);
        moving = null;
        moveHint.animate().alpha(0f).translationY(-Ui.dp(this, 24)).setDuration(220)
                .withEndAction(() -> moveHint.setVisibility(View.GONE)).start();
        if (home.shownShows() != shows) bindHome(); // Continue watching changed while the tile was in hand
    }

    /** While a tile is in hand the remote moves it, and nothing else sees the keys. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (moving == null) return super.dispatchKeyEvent(e);
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        TileGrid grid = (TileGrid) moving.getParent();
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:  if (down) shift(grid, -1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) shift(grid, 1); return true;
            case KeyEvent.KEYCODE_DPAD_UP:    if (down) shift(grid, -grid.columns()); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:  if (down) shift(grid, grid.columns()); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                // a fresh press drops it; letting go of the hold that picked it up does not
                if (down && e.getRepeatCount() == 0) holdNotReleased = false;
                else if (!down && !holdNotReleased) drop();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (!down) drop();
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    private void shift(TileGrid grid, int by) {
        if (!grid.move(moving, by)) return;
        store.reorder(grid.keys());
        home.keepInView(moving);
    }

    @Override
    public void onBackPressed() {
        if (panel.back()) return;
        home.focusOn(null); // there is nothing behind the home screen: back to the top
    }

    // ---------- opening things ----------

    void openApp(String pkg) { openApp(pkg, null); }

    private final Runnable stay = () -> home.stay();

    /** from: the tile the app opens out of, or null. */
    private void openApp(String pkg, TileView from) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) say(pkg.equals(Plex.PACKAGE) ? "Install the Plex app to watch this" : "This app can't be opened from here");
        else if (from == null) safeStart(i, null);
        else if (safeStart(i, ActivityOptions.makeClipRevealAnimation(from, 0, 0, from.getWidth(), Ui.dp(this, Ui.TILE_H)).toBundle())) {
            home.leave(from);
            ui.removeCallbacks(stay);
            ui.postDelayed(stay, 3000); // in case nothing comes up
        }
    }

    void safeStart(Intent i) { safeStart(i, null); }

    private boolean safeStart(Intent i, Bundle motion) {
        try {
            startActivity(i, motion);
            return true;
        } catch (Exception e) { // missing, or not open to other apps
            say("That isn't available on this TV");
            return false;
        }
    }

    void say(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    void startVoice() {
        try {
            startActivityForResult(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say an app, a show or a video"), REQ_VOICE);
        } catch (Exception e) {
            say("Voice search isn't available on this TV. You can type instead.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQ_VOICE || result != RESULT_OK || data == null) return;
        ArrayList<String> heard = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (heard == null || heard.isEmpty() || heard.get(0).trim().isEmpty()) return;
        String q = heard.get(0).trim();
        List<AppStore.App> hits = store.search(q);
        if (hits.isEmpty()) searchYouTube(q); else openApp(hits.get(0).pkg);
    }

    void searchYouTube(String q) {
        try {
            startActivity(new Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube.tv").putExtra("query", q));
        } catch (Exception e) {
            safeStart(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))));
        }
    }
}
