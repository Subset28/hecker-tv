package com.hecking.tvlauncher;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;

/** Current weather from Open-Meteo, which needs no key and no account. */
final class Weather {

    // Ashburn, VA (confirmed by the owner)
    private static final double LAT = 39.04, LON = -77.49;

    final String text;
    final Icon.Kind icon;

    private Weather(String text, Icon.Kind icon) {
        this.text = text;
        this.icon = icon;
    }

    /** Background thread only. Null when it could not be read. */
    static Weather load() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://api.open-meteo.com/v1/forecast?latitude=" + LAT
                    + "&longitude=" + LON + "&current=temperature_2m,weather_code,is_day&temperature_unit=fahrenheit").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            JSONObject now = new JSONObject(new String(Net.body(c, 64 * 1024), "UTF-8")).getJSONObject("current");
            int code = now.getInt("weather_code");
            boolean day = now.optInt("is_day", 1) == 1;
            return new Weather(Math.round(now.getDouble("temperature_2m")) + "\u00B0  " + name(code), icon(code, day));
        } catch (Exception e) {
            return null;
        }
    }

    // WMO weather codes
    private static String name(int c) {
        if (c == 0) return "Clear";
        if (c == 1) return "Mostly clear";
        if (c == 2) return "Partly cloudy";
        if (c == 3) return "Overcast";
        if (c == 45 || c == 48) return "Fog";
        if (c <= 57) return "Drizzle";
        if (c <= 67) return "Rain";
        if (c <= 77) return "Snow";
        if (c <= 82) return "Showers";
        if (c <= 86) return "Snow showers";
        return "Storms";
    }

    private static Icon.Kind icon(int c, boolean day) {
        if (c <= 1) return day ? Icon.Kind.SUN : Icon.Kind.MOON;
        if (c == 2) return day ? Icon.Kind.PARTLY : Icon.Kind.CLOUD;
        if (c == 3) return Icon.Kind.CLOUD;
        if (c == 45 || c == 48) return Icon.Kind.FOG;
        if (c <= 67 || (c >= 80 && c <= 82)) return Icon.Kind.RAIN;
        if (c <= 86) return Icon.Kind.SNOW;
        return Icon.Kind.STORM;
    }
}
