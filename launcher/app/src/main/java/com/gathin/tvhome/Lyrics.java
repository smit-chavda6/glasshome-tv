package com.gathin.tvhome;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lyrics for music mode, from LRCLIB (lrclib.net: free, open, no account or key). Looks the song up by
 * title and artist, tidies titles that players decorate ("(From "Film")", "Song | Film | Singers"), and
 * picks the version whose length matches the song. Synced lyrics come with a time per line; plain lyrics
 * get times spread over the song. Results (found or not) are remembered for the session.
 */
final class Lyrics {

    /** One line: when it starts (ms) and what it says. */
    static final class Line {
        final long time;
        final String text;

        Line(long time, String text) {
            this.time = time;
            this.text = text;
        }
    }

    interface Callback {
        /** On the main thread; lines is null when nothing was found. synced: the times are real. */
        void onLyrics(String key, List<Line> lines, boolean synced);
    }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** key -> result; a null list is remembered too, so a song without lyrics is asked about once. */
    private static final Map<String, Object[]> CACHE = new LinkedHashMap<String, Object[]>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> e) {
            return size() > 40;
        }
    };

    private Lyrics() {
    }

    static String key(String title, String artist) {
        return title + "\u0001" + (artist == null ? "" : artist);
    }

    @SuppressWarnings("unchecked")
    /** script: 0 whichever matches best, 1 prefer Roman letters (Hinglish), 2 prefer the native script. */
    static void find(String title, String artist, long durationMs, int script, Callback cb) {
        String key = key(title, artist);
        String cacheKey = key + "\u0002" + script;
        Object[] hit;
        synchronized (CACHE) {
            hit = CACHE.get(cacheKey);
        }
        if (hit != null) {
            cb.onLyrics(key, (List<Line>) hit[0], (Boolean) hit[1]);
            return;
        }
        IO.execute(() -> {
            List<Line> lines = null;
            boolean synced = false;
            try {
                JSONObject best = lookup(title, artist, durationMs / 1000.0, script);
                if (best != null && !best.optBoolean("instrumental")) {
                    String lrc = best.optString("syncedLyrics", "");
                    if (!lrc.isEmpty() && !"null".equals(lrc)) {
                        lines = parseSynced(lrc);
                        synced = lines != null && !lines.isEmpty();
                    }
                    if (!synced) {
                        String plain = best.optString("plainLyrics", "");
                        if (!plain.isEmpty() && !"null".equals(plain)) lines = spread(plain, durationMs);
                    }
                }
            } catch (Exception e) {
                android.util.Log.w("Lyrics", "lookup failed", e);
            }
            List<Line> result = lines == null || lines.isEmpty() ? null : lines;
            boolean s = synced;
            synchronized (CACHE) {
                CACHE.put(cacheKey, new Object[]{result, s});
            }
            MAIN.post(() -> cb.onLyrics(key, result, s));
        });
    }

    // ---- lookup ------------------------------------------------------------------------------------

    private static JSONObject lookup(String title, String artist, double seconds, int script) throws Exception {
        String clean = cleanTitle(title);
        String who = artist == null ? "" : artist.split("[,&]| feat\\.? | ft\\.? ")[0].trim();
        List<String> tries = new ArrayList<>();
        if (!who.isEmpty()) {
            tries.add("track_name=" + Uri.encode(clean) + "&artist_name=" + Uri.encode(who));
            tries.add("q=" + Uri.encode(clean + " " + who));
        }
        tries.add("q=" + Uri.encode(clean));
        for (String q : tries) {
            JSONArray found = new JSONArray(get("https://lrclib.net/api/search?" + q));
            JSONObject best = pick(found, seconds, script);
            if (best != null) return best;
        }
        return null;
    }

    /** Synced first, then the length closest to the song's (within 8 s when the length is known). */
    private static JSONObject pick(JSONArray a, double seconds, int script) {
        JSONObject best = null;
        double bestScore = Double.MAX_VALUE;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            boolean synced = !o.optString("syncedLyrics", "").isEmpty() && !o.isNull("syncedLyrics");
            boolean plain = !o.optString("plainLyrics", "").isEmpty() && !o.isNull("plainLyrics");
            if (!synced && !plain && !o.optBoolean("instrumental")) continue;
            double diff = seconds > 0 ? Math.abs(o.optDouble("duration", 0) - seconds) : 0;
            if (seconds > 0 && diff > 8) continue;
            double score = diff + (synced ? 0 : 100);
            if (script != 0) {
                // Indic, Arabic and similar scripts against Roman letters (Hinglish).
                String text = synced ? o.optString("syncedLyrics") : o.optString("plainLyrics");
                boolean nativeScript = text.matches("(?s).*[\\u0900-\\u0DFF\\u0600-\\u06FF].*");
                if ((script == 1) == nativeScript) score += 50;   // the other script: only if nothing else
            }
            if (score < bestScore) {
                bestScore = score;
                best = o;
            }
        }
        return best;
    }

    /** "Mangal Rang (From "Ramayana")" -> "Mangal Rang"; "Shararat | Dhurandhar | …" -> "Shararat". */
    static String cleanTitle(String t) {
        String s = t;
        int bar = s.indexOf('|');
        if (bar > 0) s = s.substring(0, bar);
        s = s.replaceAll("(?i)\\s*[(\\[][^)\\]]*(from|official|lyric|video|audio|version|remaster|feat|ft\\.)[^)\\]]*[)\\]]", "");
        s = s.replaceAll("(?i)\\s+-\\s+(from|official|lyric|remaster|new version).*$", "");
        s = s.replaceAll("\\s{2,}", " ").trim();
        return s.isEmpty() ? t.trim() : s;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", "glassOS-tv");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    // ---- parsing -----------------------------------------------------------------------------------

    private static final Pattern STAMP = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]");

    /** LRC: "[mm:ss.xx] words", a line may carry several stamps; empty lines become pauses. */
    static List<Line> parseSynced(String lrc) {
        List<Line> out = new ArrayList<>();
        for (String raw : lrc.split("\n")) {
            Matcher m = STAMP.matcher(raw);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find() && m.start() == end) {
                long ms = Long.parseLong(m.group(1)) * 60000 + Long.parseLong(m.group(2)) * 1000;
                String frac = m.group(3);
                if (frac != null) {
                    ms += Long.parseLong(frac) * (frac.length() == 1 ? 100 : frac.length() == 2 ? 10 : 1);
                }
                times.add(ms);
                end = m.end();
            }
            if (times.isEmpty()) continue;
            String text = raw.substring(end).trim();
            for (long t : times) out.add(new Line(t, text));
        }
        Collections.sort(out, (a, b) -> Long.compare(a.time, b.time));
        return out;
    }

    /** Plain lyrics: lines spread evenly over the song, skipping the first and last few seconds. */
    static List<Line> spread(String plain, long durationMs) {
        List<String> text = new ArrayList<>();
        for (String l : plain.split("\n")) text.add(l.trim());
        while (!text.isEmpty() && TextUtils.isEmpty(text.get(text.size() - 1))) text.remove(text.size() - 1);
        if (text.isEmpty()) return null;
        long start = Math.min(8000, durationMs / 10), span = Math.max(1, durationMs - start - 8000);
        List<Line> out = new ArrayList<>();
        for (int i = 0; i < text.size(); i++) out.add(new Line(start + span * i / text.size(), text.get(i)));
        return out;
    }
}
