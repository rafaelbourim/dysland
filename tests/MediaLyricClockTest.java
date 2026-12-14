package com.bourim.lumapad;
public final class MediaLyricClockTest {
    static void eq(long a,long b){if(a!=b)throw new AssertionError(a+" != "+b);}
    public static void main(String[] args) {
      eq(1450,MediaLyricClock.at(1000,10000,10450,1,true,6000));
      eq(1000,MediaLyricClock.at(1000,10000,10450,1,false,6000));
      eq(1900,MediaLyricClock.at(1000,10000,10450,2,true,6000));
      eq(400,MediaLyricClock.at(400,10450,10442,1,true,6000));
      eq(6000,MediaLyricClock.at(5800,10000,10450,1,true,6000));
      eq(-1,MediaLyricClock.at(-1,10000,10450,1,true,6000));
      SyncedLrc cues=SyncedLrc.parse("[00:01.40]primeira\n[00:01.45]segunda\n[00:02.00]terceira",6000);
      if(!"primeira".equals(cues.window(MediaLyricClock.at(1000,10000,10449,1,true,6000))[1])
          ||!"segunda".equals(cues.window(MediaLyricClock.at(1000,10000,10450,1,true,6000))[1]))
        throw new AssertionError("cue threshold");
      System.out.println("7 verificações do relógio e limiares de letra passaram");
    }
}
