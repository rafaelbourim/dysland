package com.bourim.lumapad;
import android.content.Context;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

final class LyricsStore {
  static final Pattern TAG=Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
  static String raw="",track="";
  static int revision=0;
  static TreeMap<Long,String> lines=new TreeMap<>();
  static String normalize(String s){return Normalizer.normalize(s.trim().toLowerCase(Locale.ROOT),Normalizer.Form.NFD).replaceAll("\\p{M}","").replaceAll("\\s+"," ");}
  static TreeMap<Long,String> parse(String text) {
    TreeMap<Long,String> out=new TreeMap<>();
    Matcher offset=Pattern.compile("(?im)^\\[offset:([+-]?\\d{1,7})\\]").matcher(text);
    long shift=offset.find()?Long.parseLong(offset.group(1)):0;
    for(String l:text.split("\\r?\\n")){
      Matcher m=TAG.matcher(l);ArrayList<Long> times=new ArrayList<>();int end=0;
      while(m.find()&&m.start()==end){
        end=m.end();int seconds=Integer.parseInt(m.group(2));if(seconds>=60)continue;
        String fraction=m.group(3);int millis=fraction==null?0:Integer.parseInt((fraction+"000").substring(0,3));
        times.add(Math.max(0,60000L*Integer.parseInt(m.group(1))+1000L*seconds+millis-shift));
      }
      if(!times.isEmpty()){String value=l.substring(end).trim();if(value.length()>250)value=value.substring(0,250);for(Long time:times)out.put(time,value);}
    }
    return out;
  }
  static synchronized TreeMap<Long,String> source(Context c,String name){
    if(name==null||name.trim().isEmpty())return null;
    android.content.SharedPreferences p=c.getSharedPreferences("lyrics",0);
    String wanted=p.getString("track","");int next=p.getInt("revision",0);
    if(!normalize(name).equals(wanted)||wanted.isEmpty())return null;
    if(next!=revision||!wanted.equals(track)){raw=p.getString("data","");lines=parse(raw);revision=next;track=wanted;}
    return lines.isEmpty()?null:lines;
  }
  static String[] window(Context c,String name,long pos){
    TreeMap<Long,String> found=source(c,name);return found==null?null:around(found,pos);
  }
  static String[] around(TreeMap<Long,String> entries,long pos){
    Map.Entry<Long,String> line=entries.floorEntry(Math.max(0,pos));
    Map.Entry<Long,String> ahead=line==null?entries.firstEntry():entries.higherEntry(line.getKey());
    Map.Entry<Long,String> back=line==null?null:entries.lowerEntry(line.getKey());
    return new String[]{back==null?"":back.getValue(),line==null?"":line.getValue(),ahead==null?"":ahead.getValue()};
  }
  static synchronized String line(Context c,String name,long pos){
    String[] window=window(c,name,pos);
    return window==null||window[1].isEmpty()?null:window[1];
  }
}
