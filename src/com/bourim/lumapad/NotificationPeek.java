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
    private boolean shellMoving; private LinearLayout retiring;
    final Runnable timeout=()->hide(true);
    NotificationPeek(Context c,WindowManager m){app=c;manager=m;}
    int dp(float x){return Math.round(x*app.getResources().getDisplayMetrics().density);}
    void sync(IslandNotifications.Cue fresh,int primaryWidth){sync(fresh,primaryWidth,dp(46));}
    void sync(IslandNotifications.Cue fresh,int primaryWidth,int primaryHeight){
        if(!shellMoving){mainWidth=primaryWidth;mainHeight=Math.max(primaryHeight,dp(46));}
        if(!IslandNotifications.unlocked(app)){hide(false);return;}
        if(fresh!=null&&fresh.at!=seen){
            stopRetiring();seen=fresh.at;cue=fresh;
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
        LinearLayout v=new LinearLayout(app);v.setOrientation(LinearLayout.VERTICAL);v.setPadding(dp(10),dp(8),dp(14),dp(8));v.setGravity(Gravity.CENTER_VERTICAL);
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
        v.setFocusable(true);v.setOnClickListener(w->reveal());bubble=v;applyPalette();
        try{manager.addView(v,layout());}catch(RuntimeException e){bubble=null;}
    }
    void applyPalette(){
        if(bubble==null)return;
        boolean light=IslandTheme.light(app);
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,light
                ?new int[]{IslandTheme.PAPER,0xffe1eaf3}:new int[]{0xff162637,0xff080d15});
        g.setCornerRadius(dp(19));g.setStroke(dp(1),light?0x55273948:0x70597c9d);bubble.setBackground(g);
        name.setTextColor(light?IslandTheme.INK:0xffeff5fc);
        body.setTextColor(light?IslandTheme.DARK_SECONDARY:0xffd9e6f4);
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
        return bubble.getPaddingLeft()+Math.max(header,detail)+bubble.getPaddingRight();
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
        stopRetiring();shellMoving=true;mainWidth=fromW;mainHeight=fromH;place();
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
        int x=NoticeDock.x(screen,mainWidth,dp(5));
        int max=dp(expanded?286:176);
        int width=NoticeDock.width(screen,x,dp(8),Math.min(max,naturalWidth()));
        int height=dp(40), islandTop=dp(6);
        if(bubble!=null){
            int ceiling=mainHeight+2*islandTop;
            int vertical=dp(expanded&&ceiling<dp(70)?5:8);
            if(bubble.getPaddingTop()!=vertical)bubble.setPadding(dp(10),vertical,dp(14),vertical);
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
    private void stopRetiring(){
        LinearLayout old=retiring;if(old==null)return;retiring=null;
        old.animate().cancel();
        try{manager.removeViewImmediate(old);}catch(RuntimeException ignored){}
    }
    void hide(boolean animated){
        stopRetiring();
        main.removeCallbacks(timeout);LinearLayout old=bubble;bubble=null;cue=null;expanded=false;
        if(old==null)return;old.animate().cancel();
        Runnable remove=()->{if(retiring==old)retiring=null;try{manager.removeViewImmediate(old);}catch(RuntimeException ignored){}};
        if(animated&&!shellMoving&&android.animation.ValueAnimator.areAnimatorsEnabled()){retiring=old;old.animate().alpha(0).setDuration(100).withEndAction(remove).start();}
        else remove.run();
    }
}
