package com.bourim.lumapad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.text.Layout;
import android.text.TextPaint;
import android.view.Gravity;
import android.widget.TextView;

/** Composes translucent glyph samples, not a RenderEffect on a rectangular RenderNode. */
final class GlyphMotionText extends TextView {
    private float rx,ry;
    GlyphMotionText(Context c){super(c);}
    void motion(float horizontal,float vertical){
        if(Math.abs(rx-horizontal)<.08f&&Math.abs(ry-vertical)<.08f)return;
        rx=horizontal;ry=vertical;invalidate();
    }
    @Override protected void onDraw(Canvas canvas){
        Layout lines=getLayout();
        if(lines==null||length()==0||Math.max(rx,ry)<.12f){super.onDraw(canvas);return;}
        TextPaint ink=getPaint();
        int original=ink.getColor();
        int textColor=getCurrentTextColor();
        int alpha=Color.alpha(textColor), rgb=0xffffff&textColor;
        float strength=Math.max(rx,ry)/getResources().getDisplayMetrics().density;
        float base=Math.max(.44f,.87f-strength*.055f);
        int spare=getHeight()-getCompoundPaddingTop()-getCompoundPaddingBottom()-lines.getHeight();
        int gravity=getGravity()&Gravity.VERTICAL_GRAVITY_MASK;
        int anchor=gravity==Gravity.CENTER_VERTICAL?Math.max(0,spare/2):gravity==Gravity.BOTTOM?Math.max(0,spare):0;
        int state=canvas.save();
        canvas.translate(getCompoundPaddingLeft(),getCompoundPaddingTop()+anchor);
        try{
            ink.clearShadowLayer();
            // Far light trails first, then a near halo and the legible glyph at the center.
            sample(canvas,lines,ink,rgb,alpha*.08f,-rx*.42f,-ry);
            sample(canvas,lines,ink,rgb,alpha*.08f,rx*.42f,ry);
            sample(canvas,lines,ink,rgb,alpha*.13f,-rx*.30f,ry*.52f);
            sample(canvas,lines,ink,rgb,alpha*.13f,rx*.30f,-ry*.52f);
            sample(canvas,lines,ink,rgb,alpha*.18f,-rx*.62f,0);
            sample(canvas,lines,ink,rgb,alpha*.18f,rx*.62f,0);
            sample(canvas,lines,ink,rgb,alpha*base,0,0);
        }finally{ink.setColor(original);canvas.restoreToCount(state);}
    }
    private void sample(Canvas canvas,Layout lines,TextPaint ink,int rgb,float alpha,float x,float y){
        if(alpha<1)return;
        int nested=canvas.save();canvas.translate(x,y);
        ink.setColor(Math.min(255,Math.round(alpha))<<24|rgb);lines.draw(canvas);
        canvas.restoreToCount(nested);
    }
}
