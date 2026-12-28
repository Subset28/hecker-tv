package com.hecking.tvlauncher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The TV's apps, plus what this house decided about them: order, hidden apps and groups. UI thread only. */
final class AppStore {

    static final class App {
        final String pkg, label;
        final boolean removable;
        final ApplicationInfo info;
        Bitmap art;

        App(ResolveInfo ri, PackageManager pm) {
            pkg = ri.activityInfo.packageName;
            label = ri.loadLabel(pm).toString();
            info = ri.activityInfo.applicationInfo;
            removable = (info.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        }
    }

    static final class Group {
        final String name;
        final List<String> pkgs = new ArrayList<>();
        Group(String name) { this.name = name; }
    }

    /** One titled block of tiles on the home screen. */
    static final class Section {
        final String title;
        final List<App> apps = new ArrayList<>();
        Section(String title) { this.title = title; }
    }

    static final int MAX_GROUPS = 8;
    static final String[] PRESETS = { "Games", "Streaming", "Kids", "Music", "Favourites" };

    private static final String KEY_HIDDEN = "hidden", KEY_ORDER = "order", KEY_GROUPS = "groups";
    // starting order on a fresh install: the top row
    private static final String[] DEFAULT_ORDER = {
            "com.google.android.youtube.tv", "com.netflix.ninja",
            "com.plexapp.android", "com.amazon.amazonvideo.livingroom",
    };
    // hidden until changed in Settings. Reversible: nothing is uninstalled.
    private static final String[] DEFAULT_HIDDEN = {
            "com.android.tv",                        // Live TV (emulator)
            "com.sony.dtv.tvx",                      // Live TV (Sony BRAVIA), reachable from Inputs
            "com.sony.dtv.seeds.iot",                // Smart Speaker setup: kept installed for HomeKit
            "com.google.android.play.games",         // Play Games
            "com.google.android.youtube.tvmusic",    // YouTube Music
    };

    final List<App> apps = new ArrayList<>();
    final List<Group> groups = new ArrayList<>();
    private final Map<String, Bitmap> art = new HashMap<>();
    private final Context context;
    private final SharedPreferences prefs;

    AppStore(Context c, SharedPreferences prefs) {
        context = c;
        this.prefs = prefs;
    }

    void load() {
        apps.clear();
        PackageManager pm = context.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(main, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(context.getPackageName()) || !seen.add(pkg)) continue;
            App a = new App(ri, pm);
            a.art = art.get(pkg);
            apps.add(a);
        }
        final Map<String, Integer> rank = new HashMap<>();
        for (String p : savedOrder()) rank.put(p, rank.size());
        // saved order first; anything new goes to the end, A-Z
        Collections.sort(apps, (a, b) -> {
            Integer ra = rank.get(a.pkg), rb = rank.get(b.pkg);
            if (ra != null && rb != null) return Integer.compare(ra, rb);
            if (ra != null) return -1;
            if (rb != null) return 1;
            return a.label.compareToIgnoreCase(b.label);
        });
        loadGroups();
    }

    private List<String> savedOrder() {
        List<String> out = new ArrayList<>();
        for (String p : prefs.getString(KEY_ORDER, "").split(",")) {
            if (!p.trim().isEmpty() && !out.contains(p.trim())) out.add(p.trim());
        }
        // one time only: put the usual top row first. Later moves are kept as they are made.
        if (!prefs.getBoolean("order_v2", false)) {
            List<String> merged = new ArrayList<>(Arrays.asList(DEFAULT_ORDER));
            for (String p : out) if (!merged.contains(p)) merged.add(p);
            out = merged;
            prefs.edit().putString(KEY_ORDER, TextUtils.join(",", out)).putBoolean("order_v2", true).apply();
        }
        return out;
    }

    App find(String pkg) {
        for (App a : apps) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    void keepArt(App a, Bitmap b) {
        a.art = b;
        art.put(a.pkg, b);
    }

    /** An app was installed, updated or removed: its picture may have changed. */
    void forgetArt(String pkg) { art.remove(pkg); }

    // ---------- the home screen's blocks ----------

    /** Groups in the order they were made, then everything else. Empty blocks are left out. */
    List<Section> sections() {
        List<Section> out = new ArrayList<>();
        Set<String> hidden = hidden(), grouped = new HashSet<>();
        for (Group g : groups) {
            Section s = new Section(g.name);
            for (App a : apps) if (g.pkgs.contains(a.pkg) && !hidden.contains(a.pkg)) s.apps.add(a);
            grouped.addAll(g.pkgs);
            if (!s.apps.isEmpty()) out.add(s);
        }
        Section rest = new Section("Apps");
        for (App a : apps) if (!grouped.contains(a.pkg) && !hidden.contains(a.pkg)) rest.apps.add(a);
        if (!rest.apps.isEmpty()) out.add(rest);
        return out;
    }

    /**
     * Saves a new order for the tiles of one block. They trade places among themselves only, so hidden
     * apps and apps in other blocks stay where they were.
     */
    void reorder(List<String> block) {
        List<App> moved = new ArrayList<>();
        for (String p : block) {
            App a = find(p);
            if (a != null) moved.add(a);
        }
        int next = 0;
        for (int i = 0; i < apps.size() && next < moved.size(); i++) {
            if (block.contains(apps.get(i).pkg)) apps.set(i, moved.get(next++));
        }
        // apps that are not installed right now keep their place in line after the installed ones
        List<String> out = new ArrayList<>();
        for (App a : apps) out.add(a.pkg);
        for (String p : savedOrder()) if (!out.contains(p)) out.add(p);
        prefs.edit().putString(KEY_ORDER, TextUtils.join(",", out)).apply();
    }

    // ---------- hidden ----------

    Set<String> hidden() {
        Set<String> saved = prefs.getStringSet(KEY_HIDDEN, null);
        return new HashSet<>(saved == null ? Arrays.asList(DEFAULT_HIDDEN) : saved);
    }

    void setHidden(String pkg, boolean hide) {
        Set<String> set = hidden();
        if (hide) set.add(pkg); else set.remove(pkg);
        prefs.edit().putStringSet(KEY_HIDDEN, set).apply();
    }

    void showAll() { prefs.edit().putStringSet(KEY_HIDDEN, new HashSet<>()).apply(); }

    int hiddenCount() {
        Set<String> h = hidden();
        int n = 0;
        for (App a : apps) if (h.contains(a.pkg)) n++;
        return n;
    }

    // ---------- groups (an app is in one group at most) ----------

    private void loadGroups() {
        groups.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_GROUPS, "[]"));
            for (int i = 0; i < arr.length() && groups.size() < MAX_GROUPS; i++) {
                JSONObject o = arr.getJSONObject(i);
                String name = o.optString("name", "");
                if (name.isEmpty()) continue;
                Group g = new Group(name);
                JSONArray p = o.optJSONArray("pkgs");
                for (int j = 0; p != null && j < p.length(); j++) {
                    String s = p.optString(j, "");
                    if (!s.isEmpty() && groupOf(s) == null) g.pkgs.add(s);
                }
                groups.add(g);
            }
        } catch (Exception e) {
            groups.clear(); // unreadable saved data: start with no groups
        }
    }

    private void saveGroups() {
        JSONArray arr = new JSONArray();
        try {
            for (Group g : groups) {
                arr.put(new JSONObject().put("name", g.name).put("pkgs", new JSONArray(g.pkgs)));
            }
        } catch (Exception ignored) {
            // names and package names are plain strings: this does not happen
        }
        prefs.edit().putString(KEY_GROUPS, arr.toString()).apply();
    }

    Group groupOf(String pkg) {
        for (Group g : groups) if (g.pkgs.contains(pkg)) return g;
        return null;
    }

    Group group(String name) {
        for (Group g : groups) if (g.name.equals(name)) return g;
        return null;
    }

    /** target = null takes the app out of its group. */
    void putInGroup(String pkg, Group target) {
        for (Group g : groups) g.pkgs.remove(pkg);
        if (target != null) target.pkgs.add(pkg);
        saveGroups();
    }

    void addGroup(String name) {
        if (groups.size() >= MAX_GROUPS || group(name) != null) return;
        groups.add(new Group(name));
        saveGroups();
    }

    void deleteGroup(String name) {
        groups.remove(group(name));
        saveGroups();
    }

    // ---------- search ----------

    /** Best match first: same name, then names (or words in them) that start with it, then any that contain it. */
    List<App> search(String query) {
        final String q = query.trim().toLowerCase(Locale.ROOT);
        List<App> out = new ArrayList<>();
        if (q.isEmpty()) return out;
        for (int pass = 0; pass < 3; pass++) {
            for (App a : apps) {
                String l = a.label.toLowerCase(Locale.ROOT);
                boolean hit = pass == 0 ? l.equals(q)
                        : pass == 1 ? l.startsWith(q) || l.contains(" " + q) : l.contains(q);
                if (hit && !out.contains(a)) out.add(a);
            }
        }
        return out;
    }
}
