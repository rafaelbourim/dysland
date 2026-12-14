package com.bourim.lumapad;

import android.content.Context;
import android.os.SystemClock;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

/** Opt-in official LRCLIB v1; exact matching, no library scanning, never logs or saves track data. */
public final class AutoLyrics {
    private static final String PREFS = "luma_lyrics_online", KEY = "enabled";
    private static final String HOST = "https://lrclib.net/api/get";
    private static final String UA = "Luma Pad/0.3 (https://github.com/rafaelbourim)";
    private static final long SUCCESS = 2 * 60 * 60_000L, MISS = 30 * 60_000L, TRANSIENT = 2 * 60_000L;
    private static final int MAX_BODY = 384_000;
    private static final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "luma-lyrics");
        thread.setDaemon(true);
        return thread;
    });
    static { worker.setRemoveOnCancelPolicy(true); worker.setKeepAliveTime(30, TimeUnit.SECONDS); worker.allowCoreThreadTimeOut(true); }
    private static final LinkedHashMap<String, Hit> cache = new LinkedHashMap<String, Hit>(20, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Hit> eldest) { return size() > 16; }
    };
    private static String requestKey;
    private static long generation, nextRequestAt;
    private static Future<?> pending;
    private AutoLyrics() {}

    public static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false);
    }

    public static synchronized void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply();
        if (!enabled) {
            cancelPending();
            cache.clear();
        }
    }

    public static synchronized void cancelPending() {
        generation++;
        requestKey = null;
        if (pending != null) pending.cancel(true);
        pending = null;
    }

    /** Call from the UI tick only when the panel is visible and no imported LRC is present. */
    static synchronized SyncedLrc source(Context context, String title, String artist, String album,
                                           long durationMs) {
        if (!isEnabled(context) || !sane(title, true) || !sane(artist, true) || !sane(album, false)
                || durationMs < 1000 || durationMs > 3600000) {
            if (requestKey != null) cancelPending();
            return null;
        }
        String t = title.trim(), a = artist.trim(), b = album == null ? "" : album.trim();
        String id = trackKey(t, a, b, durationMs);
        if (requestKey != null && !requestKey.equals(id)) cancelPending();
        long now = SystemClock.elapsedRealtime();
        Hit known = cache.get(id);
        if (known != null && now < known.expires) return known.lrc;
        if (known != null) cache.remove(id);
        if (requestKey == null && now >= nextRequestAt) {
            requestKey = id;
            long ticket = ++generation;
            Context app = context.getApplicationContext();
            pending = worker.schedule(() -> load(app, id, t, a, b, durationMs, ticket), 650, TimeUnit.MILLISECONDS);
        }
        return null;
    }

    static synchronized boolean isLookupPending(String title,String artist,String album,long durationMs){
        return requestKey!=null&&pending!=null&&!pending.isDone()
                &&requestKey.equals(trackKey(title,artist,album,durationMs));
    }

    private static String trackKey(String title,String artist,String album,long durationMs) {
        return SyncedLrc.normalized(title) + "\u0000" + SyncedLrc.normalized(artist) + "\u0000"
                + SyncedLrc.normalized(album) + "\u0000" + durationMs;
    }

    private static boolean sane(String value, boolean required) {
        if (value == null || value.trim().isEmpty()) return !required;
        if (value.length() > 220) return false;
        for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i))) return false;
        return true;
    }

    private static void load(Context app, String id, String title, String artist, String album, long duration, long ticket) {
        synchronized (AutoLyrics.class) {
            if (ticket != generation || !isEnabled(app)) return;
            nextRequestAt = Math.max(nextRequestAt, SystemClock.elapsedRealtime() + 750);
        }
        Reply found;
        try { found = request(title, artist, album, duration); }
        catch (Exception ignored) { found = new Reply(null, TRANSIENT, 0L); }
        synchronized (AutoLyrics.class) {
            long now = SystemClock.elapsedRealtime();
            nextRequestAt = Math.max(nextRequestAt, now + 500);
            if (found.delay > 0) {
                long end = Long.MAX_VALUE - now < found.delay ? Long.MAX_VALUE : now + found.delay;
                nextRequestAt = Math.max(nextRequestAt, end);
            }
            if (ticket != generation || !isEnabled(app)) return;
            pending = null;
            requestKey = null;
            cache.put(id, new Hit(found.lrc, now + found.ttl));
        }
    }

    private static Reply request(String title, String artist, String album, long duration) throws Exception {
        String query = "?track_name=" + enc(title) + "&artist_name=" + enc(artist)
                + (album.isEmpty() ? "" : "&album_name=" + enc(album))
                + "&duration=" + String.format(Locale.ROOT, "%.3f", duration / 1000.0);
        HttpsURLConnection connection = (HttpsURLConnection) new URL(HOST + query).openConnection();
        try {
            if (Thread.currentThread().isInterrupted()) return new Reply(null, TRANSIENT, 0L);
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(5000);
            connection.setRequestProperty("User-Agent", UA);
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            if (code == 429 || code == 503) return new Reply(null, 0L, retry(connection));
            if (code == 404) return new Reply(null, MISS, 0L);
            if (code != 200) return new Reply(null, TRANSIENT, 0L);
            String type = connection.getContentType();
            if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("application/json")) {
                return new Reply(null, TRANSIENT, 0L);
            }
            if (connection.getContentLength() > MAX_BODY) return new Reply(null, MISS, 0L);
            JSONObject response;
            try (InputStream in = connection.getInputStream()) {
                response = new JSONObject(read(in));
            }
            if (!response.has("instrumental") || response.optBoolean("instrumental", true)
                    || response.isNull("syncedLyrics")
                    || !SyncedLrc.exact(title, artist, album, duration, response.optString("trackName", ""),
                        response.optString("artistName", ""), response.optString("albumName", ""),
                        response.optDouble("duration", Double.NaN))) return new Reply(null, MISS, 0L);
            SyncedLrc lrc = SyncedLrc.parse(response.optString("syncedLyrics", null), duration);
            return new Reply(lrc, lrc == null ? MISS : SUCCESS, 0L);
        } finally { connection.disconnect(); }
    }

    private static long retry(HttpsURLConnection connection) {
        String header = connection.getHeaderField("Retry-After");
        long seconds = 60;
        try {
            if (header != null) seconds = Math.max(seconds, Long.parseLong(header.trim()));
        } catch (NumberFormatException bad) {
            try {
                java.text.SimpleDateFormat httpDate = new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
                httpDate.setLenient(false);
                java.util.Date date = httpDate.parse(header);
                if (date != null) seconds = Math.max(seconds, (date.getTime() - System.currentTimeMillis() + 999) / 1000);
            } catch (Exception ignored) { /* Conservative default if malformed. */ }
        }
        if (seconds >= Long.MAX_VALUE / 1000L - 30L) return Long.MAX_VALUE;
        return seconds * 1000 + ThreadLocalRandom.current().nextLong(250L, 1400L);
    }

    private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] bytes = new byte[4096];
        int total = 0, n;
        long until = SystemClock.elapsedRealtime() + 6000;
        while ((n = in.read(bytes)) != -1) {
            if ((total += n) > MAX_BODY || Thread.currentThread().isInterrupted()
                    || SystemClock.elapsedRealtime() > until) throw new IOException("Invalid response");
            out.write(bytes, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static final class Hit {
        final SyncedLrc lrc; final long expires;
        Hit(SyncedLrc lrc, long expires) { this.lrc = lrc; this.expires = expires; }
    }

    private static final class Reply {
        final SyncedLrc lrc; final long ttl, delay;
        Reply(SyncedLrc lrc, long ttl, long delay) { this.lrc = lrc; this.ttl = ttl; this.delay = delay; }
    }
}
