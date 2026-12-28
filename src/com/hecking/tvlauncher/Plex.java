package com.hecking.tvlauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Continue watching, read straight from the Plex server at home.
 *
 * Server settings live in one file you control, plex.json: {"url": "http://192.168.x.x:32400", "token": "..."}.
 * Nothing is read from intents, so no other app can change them. The token travels in a header, only to
 * home-network addresses, and is never logged. All methods except configured() run on background threads.
 */
final class Plex {

    static final String PACKAGE = "com.plexapp.android";
    private static final String SHARED_CONFIG = "/sdcard/tvhome/plex.json";
    private static final int MAX_ITEMS = 10, TIMEOUT_MS = 5000, MAX_BYTES = 12 * 1024 * 1024;
    private static final int ART_W = 1280; // one size for tiles and backdrops, so Plex only has to make it once

    private final Set<String> asked = ConcurrentHashMap.newKeySet();

    static final class Item {
        final String key, title, subtitle, detail, thumbPath, artPath;
        final boolean film;
        final float progress; // 0..1, or -1 when it has not been started
        Bitmap tile;

        Item(JSONObject m) {
            String own = str(m, "title"), show = str(m, "grandparentTitle");
            film = show.isEmpty();
            title = film ? own : show;
            subtitle = show.isEmpty() ? str(m, "year") : own;
            long at = m.optLong("viewOffset", 0), all = m.optLong("duration", 0);
            progress = at > 0 && all > 0 ? Math.min(1f, (float) at / all) : -1f;
            StringBuilder d = new StringBuilder();
            int season = m.optInt("parentIndex", -1), episode = m.optInt("index", -1);
            if (!show.isEmpty() && season >= 0 && episode >= 0) d.append("Season ").append(season).append(", episode ").append(episode);
            if (all > 0) {
                long min = Math.max(1, Math.round((all - Math.max(0, at)) / 60000.0));
                if (d.length() > 0) d.append("  \u00B7  ");
                d.append(min >= 60 ? (min / 60) + " h " + (min % 60) + " min" : min + " min").append(at > 0 ? " left" : "");
            }
            detail = d.toString();
            thumbPath = str(m, "thumb");
            String art = str(m, "art");
            artPath = art.isEmpty() ? str(m, "grandparentArt") : art;
            key = "plex:" + (str(m, "ratingKey").isEmpty() ? title + "/" + own : str(m, "ratingKey"));
        }
    }

    private final Context context;
    private final LruCache<String, Bitmap> tiles = new LruCache<>(24);
    private final LruCache<String, Bitmap> backdrops = new LruCache<>(3); // about 8 MB each at 1080p

    Plex(Context c) { context = c; }

    private static String str(JSONObject o, String k) { return o.isNull(k) ? "" : o.optString(k, "").trim(); }

    /** {base url, token}, or null. The app's own folder first: it needs no storage permission. */
    private String[] server() {
        File own = context.getExternalFilesDir(null);
        String[] paths = { own == null ? SHARED_CONFIG : new File(own, "plex.json").getPath(), SHARED_CONFIG };
        for (String path : paths) {
            try (InputStream in = new FileInputStream(path)) {
                JSONObject o = new JSONObject(new String(Net.readAll(in, 64 * 1024), "UTF-8"));
                String url = str(o, "url"), token = str(o, "token");
                while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
                if (!url.isEmpty() && !token.isEmpty()) return new String[] { url, token };
            } catch (Exception ignored) {
                // not there, or not readable: try the next place
            }
        }
        return null;
    }

    /** Up to three full-screen pictures. The next look at a show fetches its own again. */
    void dropBackdrops() { backdrops.evictAll(); }

    boolean configured() { return server() != null; }

    /** What to continue watching, or null when the server could not be reached. */
    List<Item> load() {
        String[] s = server();
        if (s == null) return new ArrayList<>();
        try {
            JSONObject box;
            try {
                box = container(s, "/hubs/continueWatching");
            } catch (FileNotFoundException e) {
                // an old server without that list. Never when the list is just empty: On Deck keeps things for years
                box = container(s, "/library/onDeck");
            }
            List<Item> out = new ArrayList<>();
            addItems(s, box.optJSONArray("Metadata"), out);
            JSONArray hubs = box.optJSONArray("Hub"); // current servers put the list inside a hub
            for (int i = 0; hubs != null && i < hubs.length(); i++) {
                addItems(s, hubs.getJSONObject(i).optJSONArray("Metadata"), out);
            }
            return out;
        } catch (Exception e) {
            Log.w("HeckerTV", "plex: " + e.getClass().getSimpleName()); // never the address or the token
            return null;
        }
    }

    private JSONObject container(String[] s, String path) throws Exception {
        return new JSONObject(new String(get(s, path, true), "UTF-8")).getJSONObject("MediaContainer");
    }

    private void addItems(String[] s, JSONArray list, List<Item> out) throws Exception {
        for (int i = 0; list != null && i < list.length() && out.size() < MAX_ITEMS; i++) {
            Item item = new Item(list.getJSONObject(i));
            if (item.title.isEmpty()) continue;
            item.tile = tile(s, item);
            out.add(item);
        }
    }

    private Bitmap tile(String[] s, Item item) {
        Bitmap b = tiles.get(item.thumbPath);
        if (b != null) return b;
        int want = Ui.dp(context, Ui.TILE_W);
        // a film's own picture is a tall poster: cut to a wide tile it loses heads and titles
        Bitmap raw = item.film ? picture(s, item.artPath, want, ART_W) : null;
        if (raw == null || TileArt.isPlain(raw)) { // some artwork is a dark, empty scene that says nothing this small
            Bitmap poster = picture(s, item.thumbPath, want, want);
            if (poster != null) raw = poster;
        }
        if (raw == null) return TileArt.forTitle(context, item.title); // not kept: the next load tries again
        b = TileArt.forPicture(context, raw);
        tiles.put(item.thumbPath, b);
        return b;
    }

    /** The show's artwork, ready to go behind the home screen; its still, softened, when it has none. */
    Bitmap backdrop(Item item, int w, int h) {
        Bitmap b = backdrops.get(item.key);
        if (b != null) return b;
        String[] s = server();
        if (s == null) return null;
        Bitmap art = picture(s, item.artPath, w, ART_W);
        boolean small = art == null || art.getWidth() < w / 3;
        if (art == null) art = picture(s, item.thumbPath, w / 4, w / 4);
        if (art == null) return null;
        b = Backdrop.paintArt(art, w, h, small);
        backdrops.put(item.key, b);
        return b;
    }

    private static String sized(String path, int width) throws IOException {
        return "/photo/:/transcode?width=" + width + "&height=" + width * 9 / 16
                + "&minSize=1&upscale=0&url=" + URLEncoder.encode(path, "UTF-8");
    }

    /**
     * Plex needs a second or so to make its first small copy of a picture, then keeps it. Asking ahead of time
     * means the last show's artwork does not linger behind the next show's name. Films were asked for as tiles.
     */
    void askAhead(List<Item> items) {
        String[] s = server();
        if (s == null) return;
        for (Item item : items) {
            if (item.film || !item.artPath.startsWith("/library/") || !asked.add(item.artPath)) continue;
            try {
                get(s, sized(item.artPath, ART_W), false);
            } catch (Exception e) {
                asked.remove(item.artPath); // next time, then
            }
        }
    }

    /** Asks Plex for a copy askWidth wide (originals can be 4K and 8 MB), then decodes it no larger than needed. */
    private Bitmap picture(String[] s, String path, int wantWidth, int askWidth) {
        if (!path.startsWith("/library/")) return null;
        try {
            byte[] data;
            try {
                data = get(s, sized(path, askWidth), false);
            } catch (IOException e) {
                data = get(s, path, false); // a server that cannot resize
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            o.inSampleSize = 1;
            while (o.outWidth / (o.inSampleSize * 2) >= wantWidth) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Exception e) {
            return null;
        }
    }

    /** One more try when the connection drops halfway, which home networks do now and then. */
    private byte[] get(String[] s, String path, boolean json) throws Exception {
        try {
            return getOnce(s, path, json);
        } catch (ProtocolException | EOFException e) {
            return getOnce(s, path, json);
        }
    }

    private byte[] getOnce(String[] s, String path, boolean json) throws Exception {
        URL url = new URL(s[0] + path);
        if (!isPrivateHost(url.getHost())) throw new IOException("not on the home network");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setInstanceFollowRedirects(false); // a redirect could carry the token out of the house
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestProperty("X-Plex-Token", s[1]);
        if (json) c.setRequestProperty("Accept", "application/json");
        return Net.body(c, MAX_BYTES);
    }

    /** True for localhost and private IPv4 addresses. Hostnames are refused. */
    static boolean isPrivateHost(String host) {
        if (host == null) return false;
        if (host.equals("localhost")) return true;
        String[] p = host.split("\\.", -1);
        if (p.length != 4) return false;
        int[] n = new int[4];
        for (int i = 0; i < 4; i++) {
            if (!p[i].matches("[0-9]{1,3}")) return false;
            n[i] = Integer.parseInt(p[i]);
            if (n[i] > 255) return false;
        }
        return n[0] == 10 || n[0] == 127 || (n[0] == 172 && n[1] >= 16 && n[1] <= 31) || (n[0] == 192 && n[1] == 168);
    }
}
