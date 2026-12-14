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
    private NoticeRoute route; private boolean shellMoving, pendingReveal, keepBelow; private int[] routeXY; private LinearLayout retiring;
    final Runnable timeout=()->hide(true);
    NotificationPeek(Context c,WindowManager m){app=c;manager=m;}
    int dp(float x){return Math.round(x*app.getResources().getDisplayMetrics().density);}
    void sync(IslandNotifications.Cue fresh,int primaryWidth){sync(fresh,primaryWidth,dp(46));}
    void sync(IslandNotifications.Cue fresh,int primaryWidth,int primaryHeight){
        if(!shellMoving){mainWidth=primaryWidth;mainHeight=Math.max(primaryHeight,dp(46));}
        if(!IslandNotifications.unlocked(app)){hide(false);return;}
        if(fresh!=null&&fresh.at!=seen){
            stopRetiring();seen=fresh.at;cue=fresh;pendingReveal=false;keepBelow=shellMoving;route=null;routeXY=null;
            if(bubble==null)create();
            if(bubble==null)return;
            expanded=false;body.setVisibility(View.GONE);name.setMaxLines(1);
            PackageManager pm=app.getPackageManager();String label="Notificação";
            try{ApplicationInfo info=pm.getApplicationInfo(fresh.pkg,0);label=pm.getApplicationLabel(info).toString();icon.setImageDrawable(pm.getApplicationIcon(info));}
            catch(PackageManager.NameNotFoundException ex){icon.setImageResource(android.R.drawable.ic_dialog_info);}
            name.setText(label);name.setContentDescription("Abrir notificação de "+label);place();
            boolean animated=android.animation.ValueAnimator.areAnimatorsEnabled();
            bubble.animate().cancel();bubble.setAlpha(animated?0:1);bubble.setTranslationX(0);bubble.setScaleX(animated?.88f:1);
            bubble.setPivotX(0);if(animated)bubble.animate().alpha(1).translationX(0).scaleX(1).setDuration(245)
                .setInterpolator(new android.view.animation.PathInterpolator(.2f,.82f,.27f,1f)).start();
            main.removeCallbacks(timeout);main.postDelayed(timeout,6300);
        }else if(bubble!=null)place();
    }
    private void create(){
        LinearLayout v=new LinearLayout(app);v.setOrientation(LinearLayout.VERTICAL);v.setPadding(dp(10),dp(8),dp(10),dp(8));v.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff162637,0xff080d15});
        g.setCornerRadius(dp(19));g.setStroke(dp(1),0x70597c9d);v.setBackground(g);v.setClipToOutline(true);v.setElevation(dp(4));
        LinearLayout header=new LinearLayout(app);header.setGravity(Gravity.CENTER_VERTICAL);
        icon=new ImageView(app);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);header.addView(icon,new LinearLayout.LayoutParams(dp(21),dp(21)));
        name=new TextView(app);name.setTextColor(0xffeff5fc);name.setTextSize(12);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER_VERTICAL);name.setPadding(0,0,0,0);name.setIncludeFontPadding(false);
        LinearLayout.LayoutParams title=new LinearLayout.LayoutParams(0,dp(24),1);
        title.leftMargin=dp(6);header.addView(name,title);
        v.addView(header,new LinearLayout.LayoutParams(-1,-2));
        body=new TextView(app);body.setTextColor(0xffd9e6f4);body.setTextSize(13);body.setIncludeFontPadding(false);body.setHorizontallyScrolling(false);body.setPadding(0,0,0,0);body.setMaxLines(9);body.setEllipsize(TextUtils.TruncateAt.END);body.setVisibility(View.GONE);
        LinearLayout.LayoutParams detail=new LinearLayout.LayoutParams(-1,-2);
        detail.topMargin=dp(5);v.addView(body,detail);
        v.setFocusable(true);v.setOnClickListener(w->reveal());bubble=v;
        try{manager.addView(v,layout());}catch(RuntimeException e){bubble=null;}
    }
    private void reveal(){
        if(!IslandNotifications.unlocked(app)||bubble==null){hide(false);return;}
        if(shellMoving){pendingReveal=true;return;}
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
        return bubble.getPaddingLeft()+Math.max(header,detail)+bubble.getPaddingRight();
    }
    private int screenWidth(){
        int screen=app.getResources().getDisplayMetrics().widthPixels;
        try{int live=manager.getCurrentWindowMetrics().getBounds().width();if(live>0)screen=live;}
        catch(RuntimeException e){/* display metrics still bound the window */}
        return screen;
    }
    boolean beginMorph(int fromW,int fromH,int toW,int toH){
        stopRetiring();shellMoving=true;keepBelow=false;mainWidth=fromW;mainHeight=fromH;route=null;routeXY=null;
        if(bubble==null||!(bubble.getLayoutParams() instanceof WindowManager.LayoutParams))return false;
        WindowManager.LayoutParams old=(WindowManager.LayoutParams)bubble.getLayoutParams();
        route=new NoticeRoute(screenWidth(),dp(8),dp(5),dp(6),old.width,expanded?dp(8):dp(10),
                fromW,fromH,toW,toH,old.x,old.y);
        routeXY=new int[]{old.x,old.y};
        return route.changesDock();
    }
    NoticeRoute shellRoute(){return route;}
    void morphFrame(float t,int width,int height){
        mainWidth=width;mainHeight=height;
        if(route!=null)routeXY=route.position(t,width,height);
        if(bubble!=null)place();
    }
    void finishMorph(int width,int height){
        mainWidth=width;mainHeight=height;
        route=null;routeXY=null;shellMoving=false;place();
        if(pendingReveal){pendingReveal=false;reveal();}
    }
    WindowManager.LayoutParams layout(){
        int screen=screenWidth();
        int edge=screen/2+(mainWidth+1)/2,pad=dp(8),gap=dp(5);
        int max=Math.max(1,Math.min(dp(expanded?286:176),screen-2*pad));
        int width=routeXY!=null?route.width:Math.min(max,naturalWidth());
        boolean side=!shellMoving&&!keepBelow&&edge+gap+width<=screen-pad;
        int left=side?edge+gap:Math.max(pad,Math.min(edge-width,screen-width-pad));
        WindowManager.LayoutParams q=new WindowManager.LayoutParams(width,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
        q.setFitInsetsTypes(WindowInsets.Type.statusBars()|WindowInsets.Type.displayCutout());
        q.gravity=Gravity.TOP|Gravity.LEFT;q.x=left;q.y=side?(expanded?dp(8):dp(10)):dp(6)+mainHeight+gap;
        if(routeXY!=null){q.x=routeXY[0];q.y=routeXY[1];}
        return q;
    }
    private void place(){
        if(bubble==null)return;
        try{
            WindowManager.LayoutParams next=layout();
            if(bubble.getLayoutParams() instanceof WindowManager.LayoutParams){
                WindowManager.LayoutParams old=(WindowManager.LayoutParams)bubble.getLayoutParams();
                if(old.width==next.width&&old.x==next.x&&old.y==next.y)return;
            }
            manager.updateViewLayout(bubble,next);
        }catch(RuntimeException e){hide(false);}
    }
    private void stopRetiring(){
        LinearLayout old=retiring;if(old==null)return;retiring=null;
        old.animate().cancel();
        try{manager.removeViewImmediate(old);}catch(RuntimeException ignored){}
    }
    void hide(boolean animated){
        stopRetiring();
        main.removeCallbacks(timeout);LinearLayout old=bubble;bubble=null;cue=null;expanded=false;pendingReveal=false;keepBelow=false;
        if(old==null)return;old.animate().cancel();
        Runnable remove=()->{if(retiring==old)retiring=null;try{manager.removeViewImmediate(old);}catch(RuntimeException ignored){}};
        if(animated&&!shellMoving&&android.animation.ValueAnimator.areAnimatorsEnabled()){retiring=old;old.animate().alpha(0).setDuration(100).withEndAction(remove).start();}
        else remove.run();
    }
}
