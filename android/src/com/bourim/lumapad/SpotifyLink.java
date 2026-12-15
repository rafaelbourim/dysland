package com.bourim.lumapad;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only well-formed Spotify content identifiers; never open metadata supplied links directly. */
final class SpotifyLink {
    static final String PACKAGE="com.spotify.music";
    private static final String TYPES="playlist|album|track|episode|show|artist|collection";
    private static final Pattern URI=Pattern.compile("^spotify:("+TYPES+"):([a-zA-Z0-9]{22})$");
    private static final Pattern URL=Pattern.compile("^https://open\\.spotify\\.com/("+TYPES+")/([a-zA-Z0-9]{22})(?:[?#][^\\s]*)?$");
    static String uri(String raw) {
        if(raw==null||raw.length()>500)return null;
        Matcher m=URI.matcher(raw);
        if(!m.matches()){m=URL.matcher(raw);if(!m.matches())return null;}
        return "spotify:"+m.group(1)+":"+m.group(2);
    }
}
