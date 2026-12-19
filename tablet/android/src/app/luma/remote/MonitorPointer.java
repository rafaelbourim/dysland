package app.luma.remote;

/** Absolute coordinates in the displayed picture, independent of Android or networking. */
final class MonitorPointer {
    static final int CLICK=0,PRESS=1,MOVE=2,RELEASE=3,SCROLL=4,HOVER=5;
    interface Sender { boolean send(int phase,int x,int y,int wheel); }
    private final Sender send;
    private final double slop;
    private double width,height,scale=1,ox,oy,lastY,remainder;
    private boolean candidate,drag,multi;
    private long nextMove;

    MonitorPointer(Sender sender,double slop) {send=sender;this.slop=Math.max(1,slop);}

    void viewport(double w,double h,double videoHeight){
        if(w==width&&h==height&&videoHeight/Math.max(1,h)==scale)return;
        cancel();width=w;height=h;scale=Math.min(16,Math.max(.01,videoHeight/Math.max(1,h)));
    }
    private boolean emit(int kind,double x,double y,int wheel,boolean clamp){
        if(!Double.isFinite(x)||!Double.isFinite(y)||width<=0||height<=0||
            (!clamp&&(x<0||y<0||x>=width||y>=height)))return false;
        return send.send(kind,normalized(x,width),normalized(y,height),wheel);
    }
    private static int normalized(double x,double span){
        return (int)Math.round(65535d*Math.max(0d,Math.min(1d,x/span)));
    }
    void down(double x,double y){
        cancel();
        candidate=Double.isFinite(x)&&Double.isFinite(y)&&x>=0&&y>=0&&x<width&&y<height;
        ox=x;oy=y;
    }
    void move(double x,double y,long time){
        if(multi||!candidate||!Double.isFinite(x)||!Double.isFinite(y))return;
        if(!drag&&Math.hypot(x-ox,y-oy)>=slop){
            drag=emit(PRESS,ox,oy,0,false);
            if(!drag){candidate=false;return;}
        }
        if(drag&&time>=nextMove){
            nextMove=time+16;
            if(!emit(MOVE,x,y,0,true))cancel();
        }
    }
    void up(double x,double y){
        if(drag&&!multi)emit(MOVE,x,y,0,true);
        else if(candidate&&!multi)emit(CLICK,x,y,0,false);
        cancel();
    }
    void twoDown(double x,double y){
        cancel();multi=true;
        ox=x;oy=y;lastY=y;remainder=0;
    }
    boolean twoMove(double y,long time){
        if(!multi||!Double.isFinite(y)||Math.abs(y-oy)<slop&&lastY==oy||time<nextMove)return false;
        remainder+=(lastY-y)*scale;lastY=y;nextMove=time+16;
        int delta=(int)Math.max(-240,Math.min(240,remainder));
        if(delta!=0&&emit(SCROLL,ox,oy,delta,false)){remainder-=delta;return true;}
        return false;
    }
    void hover(double x,double y,long time){
        if(candidate||multi||time<nextMove)return;
        nextMove=time+16;emit(HOVER,x,y,0,false);
    }
    boolean wheel(double x,double y,double delta){
        if(!Double.isFinite(delta))return false;
        int d=(int)Math.max(-240,Math.min(240,Math.round(delta*40)));
        return d!=0&&emit(SCROLL,x,y,d,false);
    }
    void cancel(){
        if(drag)send.send(RELEASE,0,0,0);
        drag=candidate=multi=false;nextMove=0;remainder=0;
    }
}
