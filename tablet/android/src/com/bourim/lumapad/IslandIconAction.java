package com.bourim.lumapad;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;

final class IslandIconAction extends ImageButton {
    IslandIconAction(Context context,String drawable,String name){
        super(context);
        setBackground(null);setForeground(null);setOutlineProvider(null);setStateListAnimator(null);
        setDefaultFocusHighlightEnabled(false);
        setPadding(0,0,0,0);
        setScaleType(ImageView.ScaleType.CENTER);
        setFocusable(true);
        icon(drawable,name);
        setOnFocusChangeListener((v,focused)->refreshTintAlpha());
    }
    void icon(String drawable,String accessibleName){
        setImageResource(getResources().getIdentifier(drawable,"drawable",getContext().getPackageName()));
        setContentDescription(accessibleName);
        setTooltipText(accessibleName);
    }
    @Override protected void drawableStateChanged(){super.drawableStateChanged();refreshTintAlpha();}
    private boolean motionPressed;
    private void refreshTintAlpha(){
        boolean pressed=isPressed()&&isEnabled();
        setAlpha(pressed?.76f:hasFocus()&&!isInTouchMode()?.72f:1f);
        if(pressed==motionPressed)return;
        motionPressed=pressed;
        float scale=pressed?.88f:1f;
        animate().cancel();
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()||!isAttachedToWindow()){
            setScaleX(1f);setScaleY(1f);return;
        }
        animate().scaleX(scale).scaleY(scale).setDuration(pressed?85:165)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.65f)).start();
    }
}
