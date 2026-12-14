package com.bourim.lumapad;

/** A side/below change goes around the bottom-right corner, never through the island. */
final class NoticeRoute {
    final int screen,pad,gap,top,width,sideY,fromW,fromH,toW,toH,x0,y0;
    final boolean startSide,endSide;
    NoticeRoute(int screen,int pad,int gap,int top,int width,int sideY,int fromW,int fromH,int toW,int toH,int x,int y){
        this.screen=screen;this.pad=pad;this.gap=gap;this.top=top;this.width=width;this.sideY=sideY;
        this.fromW=fromW;this.fromH=fromH;this.toW=toW;this.toH=toH;x0=x;y0=y;
        startSide=y<below(fromH)&&x>=right(fromW);
        endSide=fits(toW);
    }
    int right(int w){return screen/2+(w+1)/2+gap;}
    int below(int h){return top+h+gap;}
    boolean fits(int w){return right(w)+width<=screen-pad;}
    int underX(int w){return Math.max(pad,Math.min(right(w)-gap-width,screen-pad-width));}
    boolean changesDock(){return startSide!=endSide;}
    float shell(float t){
        if(!changesDock())return t;
        return endSide?Math.min(1,t/.74f):Math.max(0,(t-.26f)/.74f);
    }
    int[] position(float t,int w,int h){
        if(startSide&&!endSide){
            if(t<=.26f)return new int[]{x0,mix(y0,below(fromH),ease(t/.26f))};
            return new int[]{mix(x0,underX(w),ease((t-.26f)/.74f)),below(h)};
        }
        if(!startSide&&endSide){
            if(t<=.74f)return new int[]{mix(x0,right(toW),ease(t/.74f)),below(h)};
            return new int[]{right(toW),mix(below(toH),sideY,ease((t-.74f)/.26f))};
        }
        return endSide?new int[]{right(w)+mix(x0-right(fromW),0,t),mix(y0,sideY,t)}
            :new int[]{mix(x0,underX(w),ease(t)),Math.max(below(h),below(h)+mix(y0-below(fromH),0,t))};
    }
    static int mix(int a,int b,float t){return Math.round(a+(b-a)*t);}
    static float ease(float t){return t*t*(3-2*t);}
}
