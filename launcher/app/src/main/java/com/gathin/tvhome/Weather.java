package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Current weather beside the date (Home settings: Weather, off by default). The TV has no GPS, so the
 * place comes from the connection's public IP (geojs.io), and the weather from Open-Meteo; neither needs
 * an account or key. At most one request pair an hour, and the last reading is kept so Home shows it at
 * once, offline too. Behind a VPN the place is the VPN server's.
 */
final class Weather {

    static final long MAX_AGE_MS = 60 * 60 * 1000L;
    private static final String FILE = "weather";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static boolean busy;

    interface Listener {
        void onWeather();
    }

    private Weather() {
    }

    private static SharedPreferences store(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** "☀︎ 28°", or null before the first reading. */
    static String label(Context ctx, boolean fahrenheit) {
        SharedPreferences sp = store(ctx);
        if (!sp.contains("temp")) return null;
        float c = sp.getFloat("temp", 0f);
        int t = Math.round(fahrenheit ? c * 9f / 5f + 32f : c);
        return glyph(sp.getInt("code", 0), sp.getBoolean("day", true)) + "  " + t + "°";
    }

    /** Fetches in the background when the reading is older than an hour; calls back on the main thread. */
    static void refreshIfStale(Context ctx, Listener done) {
        Context app = ctx.getApplicationContext();
        if (busy || System.currentTimeMillis() - store(app).getLong("at", 0) < MAX_AGE_MS) return;
        busy = true;
        Handler main = new Handler(Looper.getMainLooper());
        IO.execute(() -> {
            boolean ok = false;
            try {
                JSONObject geo = new JSONObject(get("https://get.geojs.io/v1/ip/geo.json"));
                double lat = Double.parseDouble(geo.getString("latitude"));
                double lon = Double.parseDouble(geo.getString("longitude"));
                JSONObject cur = new JSONObject(get(String.format(Locale.ROOT,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f"
                                + "&current=temperature_2m,weather_code,is_day", lat, lon)))
                        .getJSONObject("current");
                store(app).edit()
                        .putFloat("temp", (float) cur.getDouble("temperature_2m"))
                        .putInt("code", cur.getInt("weather_code"))
                        .putBoolean("day", cur.optInt("is_day", 1) == 1)
                        .putString("city", geo.optString("city", ""))
                        .putLong("at", System.currentTimeMillis())
                        .apply();
                ok = true;
            } catch (Exception e) {
                // Offline or a service down: keep the last reading and try again on the next refresh.
                android.util.Log.w("Weather", "refresh failed", e);
            }
            boolean changed = ok;
            main.post(() -> {
                busy = false;
                if (changed) done.onWeather();
            });
        });
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "glassOS-tv");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** A monochrome symbol for a WMO weather code (U+FE0E asks for the text form, not a colour emoji). */
    static String glyph(int code, boolean day) {
        String s;
        if (code == 0 || code == 1) s = day ? "☀" : "☾";   // clear: sun / moon
        else if (code <= 48) s = "☁";                          // cloudy, fog
        else if (code >= 71 && code <= 77 || code == 85 || code == 86) s = "❄";   // snow
        else if (code >= 95) s = "⚡";                          // thunderstorm
        else s = "☂";                                          // drizzle, rain, showers
        return s + "︎";
    }
}
