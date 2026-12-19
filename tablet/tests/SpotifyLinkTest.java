package com.bourim.lumapad;
public final class SpotifyLinkTest {
    static void same(Object a,Object b){if(a==null?b!=null:!a.equals(b))throw new AssertionError(a+" != "+b);}
    public static void main(String[] args){
        String id="55fmthmn3rgnk9Wyx7G5dU";
        same("spotify:track:"+id,SpotifyLink.uri("spotify:track:"+id));
        same("spotify:playlist:"+id,SpotifyLink.uri("https://open.spotify.com/playlist/"+id+"?si=discard-this"));
        same("spotify:episode:"+id,SpotifyLink.uri("https://open.spotify.com/episode/"+id));
        same(null,SpotifyLink.uri("https://open.spotify.com.bad.example/track/"+id));
        same(null,SpotifyLink.uri("https://open.spotify.com@bad.example/track/"+id));
        same(null,SpotifyLink.uri("https://open.spotify.com/track/"+id+"/other"));
        same(null,SpotifyLink.uri("intent://open.spotify.com/track/"+id));
        same(null,SpotifyLink.uri("spotify:playlist:invalid"));
        same(null,SpotifyLink.uri(null));
        System.out.println("9 Spotify URI assertions passed");
    }
}
