package com.bourim.lumapad;

/** Two overlapping soft swells moving along the played segment, not a sound meter. */
final class WaveMotion {
    private WaveMotion() {}
    private static double fract(double x){return x-Math.floor(x);}
    private static double startEnd(double x){return Math.pow(Math.sin(Math.PI*Math.max(0,Math.min(1,x))),.70);}
    static double height(double t,double milliseconds,int layer){
        if(t<=0||t>=1)return 0;
        double clock=Math.max(0,milliseconds)/(layer==0?1630.0:1870.0);
        double spread=layer==0?.171:.196;
        double x=1.18-1.37*fract(clock+(layer==0?.26:.60));
        double span=(t-x)/spread;
        double h=Math.exp(-.5*span*span);
        return startEnd(t)*h*(layer==0?1:.64);
    }
}
