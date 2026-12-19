package com.bourim.lumapad;

/** Counts distinct MediaCodec presentation callbacks in a recent two-second window. */
final class RenderedCadence {
    private static final long WINDOW=2_000_000_000L;
    private final long[] times=new long[512];
    private long first, lastPts=Long.MIN_VALUE;
    private int next, count;
    void reset(){first=0;lastPts=Long.MIN_VALUE;next=count=0;}
    void record(long pts,long nanos){
        if(pts<=lastPts || nanos<=0)return;
        if(count!=0 && nanos<times[(next+times.length-1)%times.length])return;
        if(count==0)first=nanos;
        lastPts=pts;
        times[next]=nanos; next=(next+1)%times.length;
        count=Math.min(count+1,times.length);
    }
    int fps(long now){
        if(count==0||now<first||now-first<WINDOW)return -1;
        int recent=0;
        for(int i=0;i<count;i++){
            long t=times[(next-1-i+times.length)%times.length];
            if(t>now)continue;
            if(t<=now-WINDOW)break;
            recent++;
        }
        return (recent+1)/2;
    }
}