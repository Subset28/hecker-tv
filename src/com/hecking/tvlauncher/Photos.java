package com.hecking.tvlauncher;

import java.util.ArrayList;
import java.util.List;

/** The photos behind the home screen, and which one belongs to this moment. */
final class Photos {

    /** What the user wants to see. */
    enum Kind {
        ALL("Everything"), LAND("Landscapes"), CITY("Cities"), ONE("Mountains only");

        final String title;

        Kind(String title) { this.title = title; }
    }

    static final class Photo {
        final String asset;
        final Kind kind;
        final Backdrop.Scene[] when;
        final boolean relight; // one daylight photo painted in four kinds of light; the others keep their own

        Photo(String asset, Kind kind, boolean relight, Backdrop.Scene... when) {
            this.asset = asset;
            this.kind = kind;
            this.relight = relight;
            this.when = when;
        }
    }

    static final long EVERY = 15 * 60_000;

    static final Photo HOME = new Photo("home-background.jpg", Kind.LAND, true, Backdrop.Scene.values());

    // landscapes and cities take turns
    private static final Photo[] ALL = {
        HOME,
        city("new-york-bridge", Backdrop.Scene.DAY),
        land("coast-blue", Backdrop.Scene.DAY),
        city("new-york-pastel", Backdrop.Scene.DAWN, Backdrop.Scene.DAY, Backdrop.Scene.GOLDEN),
        land("coast-golden", Backdrop.Scene.DAWN, Backdrop.Scene.DAY, Backdrop.Scene.GOLDEN),
        city("new-york-sunset", Backdrop.Scene.DAWN, Backdrop.Scene.GOLDEN),
        land("lake-shore", Backdrop.Scene.DAWN, Backdrop.Scene.DAY),
        city("new-york-dusk", Backdrop.Scene.GOLDEN, Backdrop.Scene.NIGHT),
        city("paris-dusk", Backdrop.Scene.GOLDEN, Backdrop.Scene.NIGHT),
        land("aurora-lake", Backdrop.Scene.NIGHT),
        city("london-dusk", Backdrop.Scene.NIGHT),
        land("aurora-autumn", Backdrop.Scene.NIGHT),
        city("rome-night", Backdrop.Scene.NIGHT),
        land("aurora-forest", Backdrop.Scene.NIGHT),
    };

    private Photos() { }

    private static Photo land(String name, Backdrop.Scene... when) {
        return new Photo("bg-" + name + ".jpg", Kind.LAND, false, when);
    }

    private static Photo city(String name, Backdrop.Scene... when) {
        return new Photo("bg-" + name + ".jpg", Kind.CITY, false, when);
    }

    /** The photo for this light and time: each one that fits gets its turn before any comes back. */
    static Photo at(Kind kind, Backdrop.Scene light, long now) {
        if (kind == Kind.ONE) return HOME;
        List<Photo> fit = new ArrayList<>();
        for (Photo p : ALL) {
            if (kind != Kind.ALL && p.kind != kind) continue;
            for (Backdrop.Scene s : p.when) if (s == light) fit.add(p);
        }
        return fit.isEmpty() ? HOME : fit.get((int) (now / EVERY % fit.size()));
    }
}
