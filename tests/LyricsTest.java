package com.bourim.lumapad;
public class LyricsTest {
  static void same(Object actual,Object desired){if(!actual.equals(desired))throw new AssertionError(actual+" vs "+desired);}
  public static void main(String[] args){
    java.util.TreeMap<Long,String> items=LyricsStore.parse("[ar:Som]\n[offset:100]\n[00:01.30]Oi\n[00:02.40][00:05.3]Refrão\n[00:63.23]Inválido\n[00:08.00]");
    same(items.size(),4);
    same(items.get(1200L),"Oi");
    same(items.get(2300L),"Refrão");
    same(items.get(5200L),"Refrão");
    same(items.get(7900L),"");
    same(items.floorEntry(4000L).getValue(),"Refrão");
    same(LyricsStore.normalize(" ÚLTIMA   Canção  "),"ultima cancao");
    same(LyricsStore.parse("[00:00.004]Cena").get(4L),"Cena");
    System.out.println("8 verificações LRC passaram");
  }
}
