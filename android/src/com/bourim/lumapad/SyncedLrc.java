package com.bourim.lumapad;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Independent, size-bounded parser. Blank timestamped cues intentionally clear the overlay. */
final class SyncedLrc {
    static final int MAX_LRC = 120_000;
    private static final Pattern CUE = Pattern.compile("^\\[(\\d{1,3}):([0-5]\\d)(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET = Pattern.compile("^\\[offset:\\s*([+-]?\\d{1,6})\\]$", Pattern.CASE_INSENSITIVE);
    private final long[] times;
    private final String[] values;
    private final TreeMap<Long,String> cues=new TreeMap<>();
    private SyncedLrc(long[] times, String[] values) {
        this.times=times;this.values=values;
        for(int i=0;i<times.length;i++)cues.put(times[i],values[i]);
    }
    String[] rolling(long ms){return LyricCarousel.at(cues,ms);}

    static SyncedLrc parse(String raw, long durationMs) {
        if (raw == null || raw.isEmpty() || raw.length() > MAX_LRC) return null;
        TreeMap<Long, String> cues = new TreeMap<>();
        int offset = 0;
        boolean anyText = false;
        for (String input : raw.split("\\r?\\n")) {
            String line = input.trim();
            if (line.startsWith("\ufeff")) line = line.substring(1);
            Matcher o = OFFSET.matcher(line);
            if (o.matches()) { offset = Integer.parseInt(o.group(1)); continue; }
            Matcher m = CUE.matcher(line);
            long[] cueTimes = new long[12];
            int count = 0;
            while (count < cueTimes.length && m.find()) {
                String fraction = m.group(3);
                int ms = fraction == null ? 0 : Integer.parseInt(fraction) * (fraction.length() == 1 ? 100
                        : fraction.length() == 2 ? 10 : 1);
                cueTimes[count++] = (60L * Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(2))) * 1000 + ms;
                line = line.substring(m.end());
                m = CUE.matcher(line);
            }
            if (count == 0 || m.find()) continue;
            line = cleanCue(line);
            if (line.length() > 260) continue;
            for (int i = 0; i < count; i++) {
                if (cueTimes[i] <= durationMs + 2000) {
                    if (!line.isEmpty()) anyText = true;
                    cues.put(cueTimes[i], line);
                }
            }
            if (cues.size() > 2048) return null;
        }
        if (!anyText || cues.isEmpty()) return null;
        long[] times = new long[cues.size()];
        String[] values = new String[cues.size()];
        int i = 0;
        for (Map.Entry<Long, String> cue : cues.entrySet()) {
            // LRC positive offset advances presentation by that many milliseconds.
            times[i] = cue.getKey() - offset;
            values[i++] = cue.getValue();
        }
        return new SyncedLrc(times, values);
    }

    private static String cleanCue(String line) {
        return line.replaceAll("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069]", "").trim();
    }

    String line(long ms) {
        String[] v=window(ms);return v==null||v[1].isEmpty()?null:v[1];
    }
    String[] window(long ms) {
        if (ms < 0) return null;
        int low = 0, high = times.length - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (times[mid] <= ms) low = mid + 1;
            else high = mid - 1;
        }
        return new String[]{high>0?values[high-1]:"",high>=0?values[high]:"",high+1<values.length?values[high+1]:""};
    }

    boolean sameCues(SyncedLrc other) {
        return other!=null&&java.util.Arrays.equals(times,other.times)&&java.util.Arrays.equals(values,other.values);
    }

    static String normalized(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFKC)
                .replaceAll("[\\s\\p{Z}]+", " ").trim().toLowerCase(Locale.ROOT);
    }

    static boolean exact(String title, String artist, String album, long duration,
                         String resultTitle, String resultArtist, String resultAlbum, double resultSec) {
        String keyTitle = normalized(title), keyArtist = normalized(artist), keyAlbum = normalized(album);
        return !keyTitle.isEmpty() && !keyArtist.isEmpty()
                && keyTitle.equals(normalized(resultTitle)) && keyArtist.equals(normalized(resultArtist))
                && (keyAlbum.isEmpty() || keyAlbum.equals(normalized(resultAlbum)))
                && Double.isFinite(resultSec) && resultSec > 0 && Math.abs(resultSec * 1000 - duration) <= 2000;
    }
}
