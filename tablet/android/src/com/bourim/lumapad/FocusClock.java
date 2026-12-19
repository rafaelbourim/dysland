package com.bourim.lumapad;

/** Pure monotonic timer model. Durations are milliseconds. */
final class FocusClock {
    static final int IDLE=0, TIMER=1, STOPWATCH=2;
    static final long LIMIT=24*60*60*1000L;
    int mode=IDLE;
    boolean running;
    long accumulated, startedAt, target;
    long elapsed(long now){return Math.min(LIMIT,accumulated+(running?Math.max(0,now-startedAt):0));}
    long value(long now){return mode==TIMER?Math.max(0,target-elapsed(now)):elapsed(now);}
    boolean finished(long now){return mode==TIMER&&value(now)==0;}
    boolean hasChip(long now){return mode!=IDLE&&(running||finished(now));}
    void start(int kind,long length,long now){
        mode=kind;target=Math.min(LIMIT,Math.max(1000,length));
        accumulated=0;startedAt=now;running=true;
    }
    void reset(){mode=IDLE;running=false;accumulated=0;startedAt=0;target=0;}
    void toggle(long now){
        if(mode==IDLE)return;
        if(finished(now)){start(TIMER,target,now);return;}
        if(running){accumulated=elapsed(now);running=false;}
        else{startedAt=now;running=true;}
    }
    boolean settle(long now){
        if(running&&finished(now)){accumulated=target;running=false;return true;}
        return false;
    }
    void addFive(long now){
        if(mode!=TIMER)return;
        if(finished(now)){start(TIMER,300000,now);return;}
        target=Math.min(LIMIT,target+300000);
    }
    static String label(int kind,long ms){
        long s=kind==TIMER?(ms+999)/1000:ms/1000;
        return s>=3600?String.format(java.util.Locale.ROOT,"%d:%02d:%02d",s/3600,(s/60)%60,s%60)
                :String.format(java.util.Locale.ROOT,"%02d:%02d",s/60,s%60);
    }
}