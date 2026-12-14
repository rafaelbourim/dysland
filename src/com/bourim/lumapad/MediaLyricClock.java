package com.bourim.lumapad;

final class MediaLyricClock {
    static long at(long position,long reportedAt,long now,float speed,boolean advancing,long duration) {
        if(position<0)return -1;
        long value=position;
        if(advancing&&reportedAt>0&&now>=reportedAt&&Float.isFinite(speed)&&Math.abs(speed)<=16f)
            value+=(long)((now-reportedAt)*(double)speed);
        return Math.max(0,duration>0?Math.min(value,duration):value);
    }
}
