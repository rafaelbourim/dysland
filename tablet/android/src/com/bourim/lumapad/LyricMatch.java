package com.bourim.lumapad;

import java.text.Normalizer;
import java.util.List;
import java.util.regex.Pattern;

/** A conservative second opinion: never strip recording qualifiers, never guess timestamps. */
final class LyricMatch {
    private static final Pattern VERSION = Pattern.compile("\\b(live|ao vivo|acoustic|acoustic version|ac[uú]stico|remix|remaster(?:ed)?|demo|karaoke|instrumental|sped up|slowed|radio edit|extended mix)\\b");
    private LyricMatch(){}

    static final class Record {
        final String title,artist,album,lrc;
        final double seconds;
        final boolean instrumental;
        Record(String title,String artist,String album,double seconds,boolean instrumental,String lrc){
            this.title=title;this.artist=artist;this.album=album;this.seconds=seconds;
            this.instrumental=instrumental;this.lrc=lrc;
        }
        SyncedLrc cues(long duration){return instrumental?null:SyncedLrc.parse(lrc,duration);}
    }

    /** Loosen only orthography, never delete 'live', 'remix', 'feat', etc. */
    static String comparison(String text) {
        return Normalizer.normalize(SyncedLrc.normalized(text),Normalizer.Form.NFD)
                .replaceAll("\\p{Mn}+","").replace('\u2019','\'').replace('\u2018','\'')
                .replace('\u2010','-').replace('\u2011','-').replace('\u2012','-').replace('\u2013','-')
                .replace('\u2014','-').replace('\u2212','-').replaceAll("\\s*-\\s*","-");
    }

    private static final Pattern COLLAB=Pattern.compile("(?i)\\s+(?:feat\\.?|featuring|ft\\.?)\\s+|\\s*[,;&]\\s*");
    static String firstArtist(String artist) {
        return artist==null?"":COLLAB.split(artist.trim(),2)[0].trim();
    }
    static boolean comparableArtist(String wanted,String got,boolean albumProof){
        String a=comparison(wanted),b=comparison(got);
        if(a.isEmpty()||b.isEmpty())return false;
        if(a.equals(b))return true;
        String[] xa=COLLAB.split(a),xb=COLLAB.split(b);
        if(xa.length==xb.length&&xa.length>1){
            return new java.util.HashSet<>(java.util.Arrays.asList(xa)).equals(new java.util.HashSet<>(java.util.Arrays.asList(xb)));
        }
        // Omitted credit is tolerated only when the same album and recording length corroborate it.
        return albumProof&&((xa.length==1)!=(xb.length==1))&&xa[0].equals(xb[0]);
    }
    private static boolean closeDuration(long duration,double seconds,long limit) {
        return Double.isFinite(seconds)&&seconds>0&&Math.abs(seconds*1000-duration)<=limit;
    }
    static boolean exactRecord(String title,String artist,String album,long duration,Record r){
        String b=comparison(album),candidate=comparison(r.album);
        return !b.isEmpty()&&b.equals(candidate)&&!comparison(title).isEmpty()&&comparison(title).equals(comparison(r.title))
                &&comparableArtist(artist,r.artist,true)&&closeDuration(duration,r.seconds,5000);
    }

    static SyncedLrc search(String title,String artist,String album,long duration,List<Record> records){
        String t=comparison(title),a=comparison(artist),b=comparison(album);
        if(t.isEmpty()||a.isEmpty()||records==null||records.size()>20)return null;
        SyncedLrc exactAlbum=null, alternate=null;
        double exactDistance=Double.POSITIVE_INFINITY;
        java.util.ArrayList<SyncedLrc> sameEdition=new java.util.ArrayList<>();
        java.util.ArrayList<Double> distances=new java.util.ArrayList<>();
        boolean alternateConflict=false,alternateUnsynced=false,exactInstrumental=false;
        for(Record r:records){
            if(r==null||!t.equals(comparison(r.title)))continue;
            String candidate=comparison(r.album);
            boolean sameAlbum=!b.isEmpty()&&b.equals(candidate);
            if(!comparableArtist(artist,r.artist,sameAlbum)||!closeDuration(duration,r.seconds,sameAlbum?5000:2000))continue;
            if(!sameAlbum&&(VERSION.matcher(b).find()||VERSION.matcher(candidate).find()))continue;
            SyncedLrc cues=r.cues(duration);
            if(sameAlbum){
                if(r.instrumental){exactInstrumental=true;continue;}
                // Select the closer runtime only if the difference clearly exceeds metadata rounding.
                if(cues==null)continue;
                double distance=Math.abs(r.seconds*1000-duration);
                sameEdition.add(cues);distances.add(distance);
                if(distance<exactDistance){exactAlbum=cues;exactDistance=distance;}
            }else{
                if(cues==null)alternateUnsynced=true;
                else if(alternate==null)alternate=cues;
                else if(!alternate.sameCues(cues))alternateConflict=true;
            }
        }
        if(exactInstrumental)return null;
        if(exactAlbum!=null){
            for(int i=0;i<sameEdition.size();i++)
                if(distances.get(i)-exactDistance<=800&&!exactAlbum.sameCues(sameEdition.get(i)))return null;
            return exactAlbum;
        }
        // Without album evidence, require a unique synchronized timing/content. A second
        // plausible recording with no timestamps is ambiguity, not evidence for the first.
        return alternateConflict||alternateUnsynced?null:alternate;
    }
}
