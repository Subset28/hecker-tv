package com.hecking.tvlauncher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** What is in the panel: settings, inputs and search. */
final class Pages {

    private static final String SONY_TV = "com.sony.dtv.tvx";

    private final MainActivity home;
    private final AppStore store;
    private final Panel panel;

    Pages(MainActivity home, AppStore store, Panel panel) {
        this.home = home;
        this.store = store;
        this.panel = panel;
    }

    private static String count(int n, String one) { return n + " " + one + (n == 1 ? "" : "s"); }

    // ---------- settings ----------

    Panel.Page settings() {
        return new Panel.Page("Settings", "Make this screen yours.") {
            @Override
            void rows(Panel p) {
                int hidden = store.hiddenCount();
                p.link("Apps", count(store.apps.size() - hidden, "app") + " on the home screen"
                        + (hidden > 0 ? ", " + hidden + " hidden" : ""), () -> p.open(apps()));
                p.link("Groups", store.groups.isEmpty() ? "Give some apps a row of their own"
                        : count(store.groups.size(), "group"), () -> p.open(groups()));
                p.value("Background", home.photoKind() == Photos.Kind.ONE ? "One photo that follows the light" : "A new photo every 15 minutes",
                        home.photoKind().title, () -> { home.nextPhotoKind(); p.refresh(); });
                p.value("Background light", home.sceneIsAutomatic() ? "Follows the time of day" : "Stays like this all day",
                        home.sceneName(), () -> { home.nextScene(); p.refresh(); });
                boolean on = home.plexOn();
                p.toggle("Continue watching", !on ? "Shows from your Plex server"
                        : home.plex.configured() ? "From your Plex server" : "On, but plex.json has no server yet", on,
                        () -> { home.setPlexOn(!on); p.refresh(); });
                p.link("Install an app file", "Choose an .apk from this TV's storage",
                        () -> home.safeStart(new Intent(home, InstallerActivity.class)));
                p.link("Default home screen", "Pick what the Home button opens",
                        () -> home.safeStart(new Intent(Settings.ACTION_HOME_SETTINGS)));
                p.link("TV settings", "Wi-Fi, sound, picture and accounts",
                        () -> home.safeStart(new Intent(Settings.ACTION_SETTINGS)));
                p.link("About", "Hecker TV " + version(), () -> p.open(about()));
            }
        };
    }

    private Panel.Page apps() {
        return new Panel.Page("Apps", "Choose an app to hide, group, move or remove it.\n\n"
                + "On the home screen you can also hold OK on an app to move it.") {
            @Override
            void rows(Panel p) {
                Set<String> hidden = store.hidden();
                for (AppStore.App a : store.apps) {
                    boolean off = hidden.contains(a.pkg);
                    AppStore.Group g = store.groupOf(a.pkg);
                    p.app(a, off ? "Hidden" : g != null ? "In " + g.name : null, off, () -> p.open(app(a.pkg)));
                }
                if (store.hiddenCount() > 0) {
                    p.action("Show all apps", "Bring back every hidden app", () -> { store.showAll(); p.refresh(); });
                }
            }
        };
    }

    private Panel.Page app(String pkg) {
        AppStore.App known = store.find(pkg);
        return new Panel.Page(known == null ? "App" : known.label, "") {
            @Override
            void rows(Panel p) {
                AppStore.App a = store.find(pkg);
                if (a == null) { // removed while this page was open
                    p.note("This app is no longer on the TV.");
                    p.action("Back", null, p::back);
                    return;
                }
                boolean shown = !store.hidden().contains(pkg);
                p.toggle("Show on home screen", null, shown, () -> { store.setHidden(pkg, shown); p.refresh(); });
                if (shown) p.action("Move", "Put it somewhere else on the home screen", () -> home.moveFromSettings(pkg));
                if (!store.groups.isEmpty()) {
                    AppStore.Group g = store.groupOf(pkg);
                    p.value("Group", null, g == null ? "None" : g.name, () -> {
                        int next = store.groups.indexOf(g) + 1; // none, then each group in turn, then none
                        store.putInGroup(pkg, next < store.groups.size() ? store.groups.get(next) : null);
                        p.refresh();
                    });
                }
                p.action("Open", null, () -> home.openApp(pkg));
                if (a.removable) {
                    p.action("Uninstall", "Android will ask you to confirm",
                            () -> home.safeStart(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg))));
                }
            }
        };
    }

    private Panel.Page groups() {
        return new Panel.Page("Groups", "A group is a row of apps with its own name, above the rest.") {
            @Override
            void rows(Panel p) {
                for (AppStore.Group g : store.groups) {
                    p.link(g.name, g.pkgs.isEmpty() ? "Empty: not shown until you add an app" : count(g.pkgs.size(), "app"),
                            () -> p.open(group(g.name)));
                }
                if (store.groups.size() < AppStore.MAX_GROUPS && store.groups.size() < AppStore.PRESETS.length) {
                    p.action("New group", null, () -> p.open(newGroup()));
                }
            }
        };
    }

    private Panel.Page newGroup() {
        return new Panel.Page("New group", "Pick a name, then choose its apps.") {
            @Override
            void rows(Panel p) {
                for (String name : AppStore.PRESETS) {
                    if (store.group(name) != null) continue;
                    p.link(name, null, () -> {
                        store.addGroup(name);
                        p.back();
                        p.open(group(name));
                    });
                }
            }
        };
    }

    private Panel.Page group(String name) {
        return new Panel.Page(name, "Switch on the apps that belong here. An app can be in one group.") {
            @Override
            void rows(Panel p) {
                Set<String> hidden = store.hidden();
                for (AppStore.App a : store.apps) {
                    if (hidden.contains(a.pkg)) continue;
                    AppStore.Group in = store.groupOf(a.pkg);
                    boolean here = in != null && in.name.equals(name);
                    p.appToggle(a, in != null && !here ? "In " + in.name : null, here, () -> {
                        store.putInGroup(a.pkg, here ? null : store.group(name));
                        p.refresh();
                    });
                }
                p.action("Delete this group", "Its apps go back to Apps", () -> { store.deleteGroup(name); p.back(); });
            }
        };
    }

    private Panel.Page about() {
        return new Panel.Page("Hecker TV", "Made by Armaan Yadav\nArmaan Tech Tips") {
            @Override
            void rows(Panel p) {
                ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
                ((ActivityManager) home.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
                p.value("Version", null, version(), () -> { });
                p.value("TV", null, Build.MODEL, () -> { });
                p.value("Android", null, Build.VERSION.RELEASE, () -> { });
                p.value("Free memory", null, (m.availMem >> 20) + " of " + (m.totalMem >> 20) + " MB", p::refresh);
                p.note("Weather by Open-Meteo.com. No tracking, no ads.");
            }
        };
    }

    private String version() {
        try {
            return home.getPackageManager().getPackageInfo(home.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- inputs ----------

    Panel.Page inputs() {
        return new Panel.Page("Inputs", "Switch to something plugged into the TV.") {
            @Override
            void rows(Panel p) {
                int found = 0;
                TvInputManager tm = (TvInputManager) home.getSystemService(Context.TV_INPUT_SERVICE);
                List<TvInputInfo> all = new ArrayList<>();
                try {
                    if (tm != null) all.addAll(tm.getTvInputList());
                } catch (Exception ignored) {
                    // this TV keeps its inputs to itself
                }
                List<String[]> list = new ArrayList<>();
                for (TvInputInfo in : all) {
                    if (!in.isPassthroughInput() || in.isHidden(home)) continue;
                    if (in.getParentId() != null) continue; // the device in a port: the port itself is already listed
                    CharSequence own = in.loadCustomLabel(home), port = in.loadLabel(home);
                    boolean named = own != null && own.length() > 0 && !own.toString().contentEquals(port);
                    int state = TvInputManager.INPUT_STATE_CONNECTED;
                    try {
                        state = tm.getInputState(in.getId());
                    } catch (Exception ignored) {
                        // state unknown: say nothing about it
                    }
                    boolean empty = state == TvInputManager.INPUT_STATE_DISCONNECTED;
                    String about = named ? port + (empty ? ", nothing connected" : "") : empty ? "Nothing connected" : null;
                    list.add(new String[] { String.valueOf(named ? own : port), in.getId(), about, String.valueOf(port) });
                }
                list.sort((a, b) -> a[3].compareToIgnoreCase(b[3])); // in the order of the sockets
                for (String[] in : list) {
                    found++;
                    p.action(in[0], in[2], () -> openInput(in[1]));
                }
                Intent sony = home.getPackageManager().getLaunchIntentForPackage(SONY_TV);
                if (sony != null) {
                    found++;
                    p.action("Live TV", "Antenna, cable and channels", () -> home.safeStart(sony));
                } else if (!all.isEmpty()) {
                    found++;
                    p.action("Live TV", "Antenna, cable and channels",
                            () -> home.safeStart(new Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI)));
                }
                if (found == 0) {
                    p.note("This TV doesn't share its inputs with other apps. Use the Input button on the remote.");
                    p.action("Back", null, p::back);
                }
            }
        };
    }

    private void openInput(String id) {
        try {
            home.startActivity(new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(id)));
        } catch (Exception e) {
            Intent sony = home.getPackageManager().getLaunchIntentForPackage(SONY_TV);
            if (sony != null) home.safeStart(sony);
            else home.say("This TV can't switch inputs from here. Use the Input button on the remote.");
        }
    }

    // ---------- search ----------

    Panel.Page search() {
        return new Panel.Page("Search", "Say or type an app, a show or a video.") {
            private String typed = "";

            @Override
            void rows(Panel p) {
                p.action("Speak", "Press OK and say it", home::startVoice);
                EditText box = new EditText(home);
                GradientDrawable bg = Ui.round(Ui.SURFACE, Ui.dp(home, 14));
                box.setBackground(bg);
                box.setTag("search-box");
                box.setHint("Type to search");
                box.setHintTextColor(Ui.MUTED);
                box.setTextColor(Ui.CREAM);
                box.setTextSize(17);
                box.setSingleLine(true);
                box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                box.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
                box.setPadding(Ui.dp(home, 18), 0, Ui.dp(home, 18), 0);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(home, 56));
                lp.topMargin = Ui.dp(home, 4);
                lp.bottomMargin = Ui.dp(home, 12);
                box.setOnFocusChangeListener((v, f) -> bg.setStroke(f ? Ui.dp(home, 2) : 0, Ui.CREAM));
                InputMethodManager keys = (InputMethodManager) home.getSystemService(Context.INPUT_METHOD_SERVICE);
                box.setOnClickListener(v -> keys.showSoftInput(box, 0));
                LinearLayout results = new LinearLayout(home);
                results.setOrientation(LinearLayout.VERTICAL);
                box.setText(typed);
                box.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                    @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                    @Override public void afterTextChanged(Editable s) { typed = s.toString(); fill(p, results); }
                });
                box.setOnEditorActionListener((v, id, e) -> {
                    if (typed.trim().isEmpty()) return false;
                    keys.hideSoftInputFromWindow(box.getWindowToken(), 0);
                    if (results.getChildCount() > 0) results.getChildAt(0).requestFocus();
                    return true;
                });
                p.add(box);
                box.setLayoutParams(lp);
                p.add(results);
                fill(p, results);
            }

            private void fill(Panel p, LinearLayout results) {
                results.removeAllViews();
                String q = typed.trim();
                if (q.isEmpty()) return;
                List<AppStore.App> hits = store.search(q);
                for (AppStore.App a : hits.subList(0, Math.min(4, hits.size()))) {
                    results.addView(p.row(a.label, "Open app", () -> home.openApp(a.pkg)));
                }
                results.addView(p.row("Search YouTube", "\u201C" + q + "\u201D", () -> home.searchYouTube(q)));
            }
        };
    }
}
