package com.bourim.lumapad;
import java.util.Arrays;
public final class LyricCarouselTest {
    static void rows(SyncedLrc src,long pos,String... expected) {
        String[] actual=src.rolling(pos);if(!Arrays.equals(expected,actual))throw new AssertionError(Arrays.toString(actual));
    }
    public static void main(String[] args){
        SyncedLrc src=SyncedLrc.parse("[00:01.00]Um\n[00:02.00]Dois\n[00:03.00]Três\n[00:03.50]\n[00:04.00]Quatro\n[00:05.50]",9000);
        rows(src,0,"Um","Dois","Três","-1");
        rows(src,1000,"Um","Dois","Três","0");
        rows(src,2000,"Um","Dois","Três","1");
        rows(src,3000,"Dois","Três","Quatro","1");
        rows(src,3500,"Dois","Três","Quatro","-1");
        rows(src,4000,"Dois","Três","Quatro","2");
        rows(src,5500,"Dois","Três","Quatro","-1");
        System.out.println("7 verificações passaram: três versos em ordem, início, fim e pausas instrumentais");
    }
}
