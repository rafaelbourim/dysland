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

    private static boolean closeDuration(long duration,double seconds) {
        return Double.isFinite(seconds)&&seconds>0&&Math.abs(seconds*1000-duration)<=2000;
    }

    static SyncedLrc search(String title,String artist,String album,long duration,List<Record> records){
        String t=comparison(title),a=comparison(artist),b=comparison(album);
        if(t.isEmpty()||a.isEmpty()||records==null||records.size()>20)return null;
        boolean exactAlbumPresent=false, publishedInstrumental=false;
        SyncedLrc exactAlbum=null, alternate=null;
        boolean exactConflict=false, alternateConflict=false;
        boolean alternateUnsynced=false;
        for(Record r:records){
            if(r==null||!t.equals(comparison(r.title))||!a.equals(comparison(r.artist))||!closeDuration(duration,r.seconds))continue;
            String candidate=comparison(r.album);
            boolean sameAlbum=!b.isEmpty()&&b.equals(candidate);
            // An album carrying a recording variant is not a safe alternate for an unqualified
            // album, even if the provider lists the same track title.
            if(!sameAlbum&&(VERSION.matcher(b).find()||VERSION.matcher(candidate).find()))continue;
            SyncedLrc cues=r.cues(duration);
            if(sameAlbum){
                exactAlbumPresent=true;
                if(r.instrumental)publishedInstrumental=true;
                if(cues!=null&&exactAlbum!=null&&!exactAlbum.sameCues(cues))exactConflict=true;
                if(cues!=null&&exactAlbum==null)exactAlbum=cues;
            }else{
                if(cues==null)alternateUnsynced=true;
                else if(alternate==null)alternate=cues;
                else if(!alternate.sameCues(cues))alternateConflict=true;
            }
        }
        if(exactAlbumPresent)return exactConflict||publishedInstrumental?null:exactAlbum;
        // Without album evidence, require a unique synchronized timing/content. A second
        // plausible recording with no timestamps is ambiguity, not evidence for the first.
        return alternateConflict||alternateUnsynced?null:alternate;
    }
}
