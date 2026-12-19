package com.bourim.lumapad;
import android.content.*;
import android.content.pm.*;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.Layout;
import android.view.*;
import android.widget.*;

/** Independent short-lived window: it does not change the main island's size or contents. */
final class NotificationPeek {
    final Context app;final WindowManager manager;final Handler main=new Handler(Looper.getMainLooper());
    LinearLayout bubble;TextView name,body;ImageView icon;
    IslandNotifications.Cue cue;boolean expanded;int mainWidth,mainHeight;long seen=-1;
    private boolean shellMoving, hiding; private float reveal=1f; private android.animation.ValueAnimator slide;
    private int widthBias; private android.animation.ValueAnimator widthMotion;
    final Runnable timeout=()->hide(true);
    NotificationPeek(Context c,WindowManager m){app=c;manager=m;}
    int dp(float x){return Math.round(x*app.getResources().getDisplayMetrics().density);}
    void sync(IslandNotifications.Cue fresh,int primaryWidth){sync(fresh,primaryWidth,dp(46));}
    void sync(IslandNotifications.Cue fresh,int primaryWidth,int primaryHeight){
        if(!shellMoving){mainWidth=primaryWidth;mainHeight=Math.max(primaryHeight,dp(46));}
        if(!IslandNotifications.unlocked(app)){hide(false);return;}
        if(fresh!=null&&fresh.sequence!=seen&&(!expanded||hiding)){
            final boolean entering=bubble==null;
            final boolean appChanged=cue==null||!cue.pkg.equals(fresh.pkg);
            if(entering){reveal=android.animation.ValueAnimator.areAnimatorsEnabled()?0f:1f;create();}
            if(bubble==null)return;
            if(hiding&&expanded){expanded=false;body.setVisibility(View.GONE);}
            seen=fresh.sequence;cue=fresh;
            int before=entering?0:naturalWidth();
            if(appChanged){
            PackageManager pm=app.getPackageManager();String label="Notificação";
            try{ApplicationInfo info=pm.getApplicationInfo(fresh.pkg,0);label=pm.getApplicationLabel(info).toString();icon.setImageDrawable(pm.getApplicationIcon(info));}
            catch(PackageManager.NameNotFoundException ex){icon.setImageResource(android.R.drawable.ic_dialog_info);}
            name.setText(label);name.setContentDescription("Abrir notificação de "+label);
            }
            place();
            if(!entering && appChanged)blendWidth(before);
            if(entering||hiding)moveTo(1f);
            main.removeCallbacks(timeout);main.postDelayed(timeout,6300);
        }else if(bubble!=null)place();
    }
    private void create(){
        LinearLayout v=new LinearLayout(app);v.setOrientation(LinearLayout.VERTICAL);v.setPadding(dp(8),dp(8),dp(10),dp(8));v.setGravity(Gravity.CENTER_VERTICAL);
        v.setClipToOutline(true);v.setElevation(dp(4));
        LinearLayout header=new LinearLayout(app);header.setGravity(Gravity.CENTER_VERTICAL);
        icon=new ImageView(app);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);header.addView(icon,new LinearLayout.LayoutParams(dp(21),dp(21)));
        name=new TextView(app);name.setTextColor(0xffeff5fc);name.setTextSize(12);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER_VERTICAL);name.setPadding(0,0,0,0);name.setIncludeFontPadding(false);
        LinearLayout.LayoutParams title=new LinearLayout.LayoutParams(0,dp(24),1);
        title.leftMargin=dp(6);header.addView(name,title);
        v.addView(header,new LinearLayout.LayoutParams(-1,-2));
        body=new TextView(app);body.setTextColor(0xffd9e6f4);body.setTextSize(13);body.setIncludeFontPadding(false);body.setHorizontallyScrolling(false);body.setPadding(0,0,0,0);body.setMaxLines(9);body.setEllipsize(TextUtils.TruncateAt.END);body.setVisibility(View.GONE);
        LinearLayout.LayoutParams detail=new LinearLayout.LayoutParams(-1,-2);
        detail.topMargin=dp(5);v.addView(body,detail);
        v.setFocusable(true);v.setOnClickListener(w->reveal());bubble=v;applyPalette();v.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{if(view==bubble)drawReveal();});drawReveal();
        try{manager.addView(v,layout());}catch(RuntimeException e){bubble=null;}
    }
    void applyPalette(){
        if(bubble==null)return;
        GradientDrawable g=new GradientDrawable();
        g.setColor(0xff000000);
        g.setCornerRadius(dp(23));
        bubble.setBackground(g);
        name.setTextColor(0xfff5f8ff);
        body.setTextColor(0xffd5dce6);
    }
    private void reveal(){
        if(!IslandNotifications.unlocked(app)||bubble==null){hide(false);return;}
        if(expanded){hide(true);return;}
        expanded=true;String[] text=IslandNotifications.expand(app,cue);
        String title=text==null?"":text[0],detail=text==null?"":text[1];
        String content=(title.isEmpty()?"":title+(detail.isEmpty()?"":"\n"))+detail;
        body.setText(content.isEmpty()?"Abra a notificação no painel do Android.":content);
        body.setVisibility(View.VISIBLE);place();main.removeCallbacks(timeout);main.postDelayed(timeout,8500);
    }
    int naturalWidth(){
        if(bubble==null)return dp(16);
        
        int header=dp(21)+dp(6)+(int)Math.ceil(Layout.getDesiredWidth(name.getText(),name.getPaint()));
        int detail=expanded?(int)Math.ceil(Layout.getDesiredWidth(body.getText(),body.getPaint())):0;
        return Math.max(dp(56),bubble.getPaddingLeft()+Math.max(header,detail)+bubble.getPaddingRight());
    }
    static int usableWidth(Context app,WindowManager manager){
        int screen=app.getResources().getDisplayMetrics().widthPixels;
        try{
            WindowMetrics wm=manager.getCurrentWindowMetrics();
            int live=wm.getBounds().width();
            android.graphics.Insets cut=wm.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout());
            if(live>cut.left+cut.right)screen=live-cut.left-cut.right;
        }catch(RuntimeException ignored){}
        return screen;
    }
    int islandWidthLimit(){
        int screen=usableWidth(app,manager);
        int reserve=screen>=dp(280)?dp(62):dp(47);
        return NoticeDock.islandLimit(screen,dp(5),dp(8),reserve);
    }
    void beginMorph(int fromW,int fromH){
        shellMoving=true;mainWidth=fromW;mainHeight=fromH;place();
    }
    void morphFrame(int width,int height){
        mainWidth=width;mainHeight=height;
        place();
    }
    void finishMorph(int width,int height){
        mainWidth=width;mainHeight=height;shellMoving=false;place();
    }
    WindowManager.LayoutParams layout(){
        int screen=usableWidth(app,manager);
        int x=NoticeDock.x(screen,mainWidth,dp(1));
        int max=dp(expanded?286:176);
        int width=NoticeDock.width(screen,x,dp(8),Math.max(dp(36),Math.min(max,naturalWidth()+widthBias)));
        int height=dp(40), islandTop=dp(6);
        if(bubble!=null){
            int ceiling=mainHeight+2*islandTop;
            int vertical=dp(expanded&&ceiling<dp(70)?5:8);
            if(bubble.getPaddingTop()!=vertical)bubble.setPadding(dp(8),vertical,dp(10),vertical);
            if(expanded){
                int room=ceiling-bubble.getPaddingTop()-bubble.getPaddingBottom()-dp(24)-dp(5);
                int limit=Math.max(1,Math.min(9,room/Math.max(1,body.getLineHeight())));
                if(body.getMaxLines()!=limit)body.setMaxLines(limit);
            }
            bubble.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(Math.max(dp(40),ceiling),View.MeasureSpec.AT_MOST));
            height=bubble.getMeasuredHeight();
        }
        WindowManager.LayoutParams q=new WindowManager.LayoutParams(width,height,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
        q.setFitInsetsTypes(WindowInsets.Type.statusBars()|WindowInsets.Type.displayCutout());
        q.gravity=Gravity.TOP|Gravity.LEFT;q.x=x;q.y=NoticeDock.y(islandTop,mainHeight,height);
        return q;
    }
    private void place(){
        if(bubble==null)return;
        try{
            WindowManager.LayoutParams next=layout();
            if(bubble.getLayoutParams() instanceof WindowManager.LayoutParams){
                WindowManager.LayoutParams old=(WindowManager.LayoutParams)bubble.getLayoutParams();
                if(old.width==next.width&&old.height==next.height&&old.x==next.x&&old.y==next.y)return;
            }
            manager.updateViewLayout(bubble,next);
        }catch(RuntimeException e){hide(false);}
    }
    private void blendWidth(int before){
        int shown=before+widthBias;
        if(widthMotion!=null){widthMotion.cancel();widthMotion=null;}
        widthBias=0;
        if(!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        int max=dp(expanded?286:176);
        int finalWidth=Math.min(max,naturalWidth());
        int original=Math.min(max,shown);
        if(finalWidth==original)return;
        widthBias=original-naturalWidth();
        widthMotion=android.animation.ValueAnimator.ofInt(widthBias,0);
        widthMotion.setDuration(170);
        widthMotion.setInterpolator(new android.view.animation.PathInterpolator(.2f,.8f,.3f,1f));
        widthMotion.addUpdateListener(a->{widthBias=(Integer)a.getAnimatedValue();place();});
        widthMotion.start();
    }
    private void drawReveal(){
        if(bubble==null)return;
        int w=bubble.getWidth(), h=bubble.getHeight();
        int clip=Math.round(w*reveal);
        bubble.setClipBounds(reveal>=1f?null:new android.graphics.Rect(0,0,clip,h));
        bubble.setAlpha(Math.min(1f,reveal*3f));
        float shift=-Math.min(dp(18),w*.18f)*(1f-reveal);
        for(int i=0;i<bubble.getChildCount();i++)bubble.getChildAt(i).setTranslationX(shift);
    }
    private void moveTo(float target){
        if(slide!=null){slide.removeAllListeners();slide.cancel();slide=null;}
        hiding=target==0f;
        if(bubble==null)return;
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()||Math.abs(target-reveal)<.005f){
            reveal=target;drawReveal();if(hiding)removeNow();return;
        }
        slide=android.animation.ValueAnimator.ofFloat(reveal,target);
        slide.setDuration(Math.max(90L,Math.round(Math.abs(target-reveal)*(hiding?245f:280f))));
        slide.setInterpolator(new android.view.animation.PathInterpolator(.25f,.67f,.24f,1f));
        slide.addUpdateListener(a->{reveal=(Float)a.getAnimatedValue();drawReveal();});
        slide.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animation){
                if(slide!=animation)return;
                slide=null;if(hiding)removeNow();
            }
        });
        slide.start();
    }
    private void removeNow(){
        if(widthMotion!=null){widthMotion.cancel();widthMotion=null;}widthBias=0;
        if(slide!=null){slide.removeAllListeners();slide.cancel();slide=null;}
        LinearLayout old=bubble;bubble=null;cue=null;expanded=false;hiding=false;reveal=1f;
        if(old!=null)try{manager.removeViewImmediate(old);}catch(RuntimeException ignored){}
    }
    void hide(boolean animated){
        main.removeCallbacks(timeout);
        if(bubble==null)return;
        if(animated){
            if(!hiding)moveTo(0f);
        }else removeNow();
    }
}