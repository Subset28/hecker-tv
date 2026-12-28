package com.hecking.tvlauncher;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Keeps a copy of the settings outside the app's private storage, so the layout survives an uninstall.
 * Copies go to the app's folder, /sdcard/tvhome and Downloads/tvhome: whichever this TV allows.
 * The Plex token is never copied; it stays in plex.json.
 */
final class SettingsBackup {

    private static final String SHARED = "/sdcard/tvhome/settings.json";
    private static final String MS_NAME = "tvhome-settings.json", MS_DIR = "Download/tvhome/";
    private static final int MAX = 1024 * 1024;

    private SettingsBackup() { }

    static JSONObject snapshot(SharedPreferences prefs) {
        JSONObject out = new JSONObject();
        try {
            for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                if (e.getKey().startsWith("plex_")) continue;
                Object v = e.getValue();
                out.put(e.getKey(), v instanceof Set ? new JSONObject().put("set", new JSONArray((Set<?>) v)) : v);
            }
        } catch (Exception ignored) {
            // plain values only: this does not happen
        }
        return out;
    }

    /** Background thread. */
    static void save(Context c, JSONObject settings) {
        byte[] data;
        try {
            data = settings.toString().getBytes("UTF-8");
        } catch (Exception e) {
            return;
        }
        for (String path : paths(c)) {
            File f = new File(path);
            f.getParentFile().mkdirs();
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(data);
            } catch (Exception ignored) {
                // not writable on this TV: the other copies still hold the settings
            }
        }
        if (Build.VERSION.SDK_INT < 29) return;
        try {
            ContentResolver r = c.getContentResolver();
            Uri u = find(r);
            if (u == null) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, MS_NAME);
                v.put(MediaStore.Downloads.RELATIVE_PATH, MS_DIR);
                u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            }
            if (u == null) return;
            try (OutputStream o = r.openOutputStream(u, "wt")) {
                if (o != null) o.write(data);
            }
        } catch (Exception ignored) {
            // no MediaStore: the other copies still hold the settings
        }
    }

    /** Brings the saved settings back on a fresh install. force: even when there are settings already. */
    static void restore(Context c, SharedPreferences prefs, boolean force) {
        if (!force && !prefs.getAll().isEmpty()) return;
        JSONObject saved = read(c);
        if (saved == null) return;
        SharedPreferences.Editor ed = prefs.edit();
        for (Iterator<String> it = saved.keys(); it.hasNext(); ) {
            String k = it.next();
            Object v = saved.opt(k);
            if (v instanceof JSONObject) {
                JSONArray a = ((JSONObject) v).optJSONArray("set");
                if (a == null) continue;
                Set<String> set = new HashSet<>();
                for (int i = 0; i < a.length(); i++) set.add(a.optString(i));
                ed.putStringSet(k, set);
            } else if (v instanceof Boolean) {
                ed.putBoolean(k, (Boolean) v);
            } else if (v instanceof String) {
                ed.putString(k, (String) v);
            }
        }
        ed.commit();
    }

    private static JSONObject read(Context c) {
        for (String path : paths(c)) {
            try (InputStream in = new FileInputStream(path)) {
                return new JSONObject(new String(Net.readAll(in, MAX), "UTF-8"));
            } catch (Exception ignored) {
                // not there or damaged: try the next copy
            }
        }
        if (Build.VERSION.SDK_INT < 29) return null;
        try {
            Uri u = find(c.getContentResolver());
            if (u == null) return null;
            try (InputStream in = c.getContentResolver().openInputStream(u)) {
                return in == null ? null : new JSONObject(new String(Net.readAll(in, MAX), "UTF-8"));
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String[] paths(Context c) {
        File own = c.getExternalFilesDir(null);
        return own == null ? new String[] { SHARED }
                : new String[] { new File(own, "settings.json").getPath(), SHARED };
    }

    private static Uri find(ContentResolver r) {
        try (Cursor c = r.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, new String[] { MediaStore.Downloads._ID },
                MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?",
                new String[] { MS_NAME, MS_DIR }, null)) {
            return c != null && c.moveToFirst()
                    ? ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)) : null;
        }
    }
}
