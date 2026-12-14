package app.luma.remote;

/** Presentation-only geometry, with no reference to a host, input sink or session. */
final class MonitorZoom {
    static final double MIN=1, MAX=4, PINCH_EXPONENT=.65;
    static final class Frame {
        final double scale, x, y;
        Frame(double scale,double x,double y){this.scale=scale;this.x=x;this.y=y;}
    }
    static final class Anchor {
        final double u,v,scale;
        Anchor(double u,double v,double scale){this.u=u;this.v=v;this.scale=scale;}
    }
    private double stageW,stageH,fittedW,fittedH;
    private Frame frame=new Frame(1,0,0);

    Frame frame(){ return frame; }
    Frame reset(){ return frame=new Frame(1,0,0); }
    boolean viewport(int width,int height,int fittedWidth,int fittedHeight){
        if(width<=0||height<=0||fittedWidth<=0||fittedHeight<=0) return false;
        if(stageW!=width||stageH!=height||fittedW!=fittedWidth||fittedH!=fittedHeight){
            stageW=width;stageH=height;fittedW=fittedWidth;fittedH=fittedHeight;
            reset();
            return true;
        }
        return false;
    }

    Anchor anchor(double x,double y){
        if(fittedW<=0||fittedH<=0||!Double.isFinite(x)||!Double.isFinite(y)) return null;
        return new Anchor(
            clamp((x-stageW*.5-frame.x)/(fittedW*frame.scale),-.5,.5),
            clamp((y-stageH*.5-frame.y)/(fittedH*frame.scale),-.5,.5),frame.scale);
    }

    Frame pinch(Anchor anchor,double ratio,double x,double y){
        if(anchor==null||!Double.isFinite(ratio)||ratio<=0||!Double.isFinite(x)||!Double.isFinite(y))
            return frame;
        return anchored(anchor,anchor.scale*Math.pow(ratio,PINCH_EXPONENT),x,y);
    }

    Frame step(double factor){
        if(!Double.isFinite(factor)||factor<=0) return frame;
        Anchor center=anchor(stageW*.5,stageH*.5);
        return center==null?frame:anchored(center,frame.scale*factor,stageW*.5,stageH*.5);
    }

    Frame pan(double dx,double dy){
        if(!Double.isFinite(dx)||!Double.isFinite(dy)) return frame;
        return bounded(frame.scale,frame.x+dx,frame.y+dy);
    }

    private Frame anchored(Anchor a,double scale,double x,double y){
        scale=clamp(scale,MIN,MAX);
        return bounded(scale,x-stageW*.5-a.u*fittedW*scale,y-stageH*.5-a.v*fittedH*scale);
    }

    private Frame bounded(double scale,double x,double y){
        if(scale<=1) return reset();
        double maxX=Math.max(0,(fittedW*scale-stageW)*.5);
        double maxY=Math.max(0,(fittedH*scale-stageH)*.5);
        return frame=new Frame(scale,clamp(x,-maxX,maxX),clamp(y,-maxY,maxY));
    }

    private static double clamp(double value,double low,double high){
        return Math.min(high,Math.max(low,value));
    }
}
