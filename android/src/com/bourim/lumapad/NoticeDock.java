package com.bourim.lumapad;

/** Geometry in screen coordinates, independent of the notification text. */
final class NoticeDock {
    static int islandLimit(int screen,int gap,int margin,int reserve) {
        return Math.max(1,screen-2*(gap+margin+reserve));
    }
    static int x(int screen,int width,int gap){return (screen+width+1)/2+gap;}
    static int width(int screen,int x,int margin,int desired){
        return Math.max(1,Math.min(desired,screen-margin-x));
    }
    static int y(int islandY,int islandHeight,int noticeHeight){
        return islandY+(islandHeight-noticeHeight)/2;
    }
}
