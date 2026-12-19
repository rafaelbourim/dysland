package com.bourim.lumapad;
import java.util.Arrays;
public final class WindowsLyricsParity{
 static LyricMatch.Record r(String artist,String album,double sec,String text){
   return new LyricMatch.Record("Faixa",artist,album,sec,false,text==null?null:"[00:04]"+text);
 }
 static SyncedLrc pick(String artist,String album,LyricMatch.Record... a){return LyricMatch.search("Faixa",artist,album,180000,Arrays.asList(a));}
 static void req(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] a){
   req(pick("MC Exemplo; DJ Norte","Edição A",r("MC Exemplo, DJ Norte","Edição A",184.8,"um"))!=null);
   req(pick("MC Exemplo; DJ Norte","Edição A",r("MC Exemplo","Edição A",181,"um"))!=null);
   req(pick("MC Exemplo; DJ Norte","Edição B",r("MC Exemplo","Edição A",181,"um"))==null);
   req(pick("MC Exemplo","Edição B",r("MC Exemplo","Edição A",184.8,"um"))==null);
   req(pick("MC Exemplo","Edição A",r("MC Exemplo","Edição A",181.6,"outro"),r("MC Exemplo","Edição A",180.9,"dois"),r("MC Exemplo","Edição A",180.6,"um"))==null);
   req("um".equals(pick("MC Exemplo","Edição A",r("MC Exemplo","Edição A",181.6,"outro"),r("MC Exemplo","Edição A",180.6,"um")).line(4000)));
   req("um".equals(pick("MC Exemplo","Edição A",r("MC Exemplo","Edição A",180.6,null),r("MC Exemplo","Edição B",181,"um")).line(4000)));
   req(pick("MC Exemplo & DJ Norte","Edição A",r("MC Exemplo & DJ Outro","Edição A",181,"um"))==null);
   req("MC Exemplo".equals(LyricMatch.firstArtist("MC Exemplo feat. DJ Norte")));
   System.out.println("9 verificações de paridade: colaboração, edição, duração e conflitos");
 }
}
