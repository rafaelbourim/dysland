package com.bourim.lumapad;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/** Independent short-lived window: it does not change the main island's size or contents. */
final class NotificationPeek {
    final Context app;final WindowManager manager;final Handler main=new Handler(Looper.getMainLooper());
    LinearLayout bubble;TextView name,body;ImageView icon;
    IslandNotifications.Cue cue;boolean expanded;int mainWidth;long seen=-1;
    final Runnable timeout=()->hide(true);
    NotificationPeek(Context c,WindowManager m){app=c;manager=m;}
    int dp(float x){return Math.round(x*app.getResources().getDisplayMetrics().density);}
    void sync(IslandNotifications.Cue fresh,int primaryWidth){
        mainWidth=primaryWidth;
        if(!IslandNotifications.unlocked(app)){hide(false);return;}
        if(fresh!=null&&fresh.at!=seen){
            seen=fresh.at;cue=fresh;
            if(bubble==null)create();
            if(bubble==null)return;
            expanded=false;body.setVisibility(View.GONE);name.setMaxLines(1);
            PackageManager pm=app.getPackageManager();String label="Notificação";
            try{ApplicationInfo info=pm.getApplicationInfo(fresh.pkg,0);label=pm.getApplicationLabel(info).toString();icon.setImageDrawable(pm.getApplicationIcon(info));}
            catch(PackageManager.NameNotFoundException ex){icon.setImageResource(android.R.drawable.ic_dialog_info);}
            name.setText(label);name.setContentDescription("Abrir notificação de "+label);place();
            boolean animated=android.animation.ValueAnimator.areAnimatorsEnabled();
            bubble.animate().cancel();bubble.setAlpha(animated?0:1);bubble.setTranslationX(animated?-dp(18):0);bubble.setScaleX(animated?.88f:1);
            bubble.setPivotX(0);if(animated)bubble.animate().alpha(1).translationX(0).scaleX(1).setDuration(245)
                .setInterpolator(new android.view.animation.PathInterpolator(.2f,.82f,.27f,1f)).start();
            main.removeCallbacks(timeout);main.postDelayed(timeout,6300);
        }else if(bubble!=null)place();
    }
    private void create(){
        LinearLayout v=new LinearLayout(app);v.setOrientation(LinearLayout.VERTICAL);v.setPadding(dp(9),dp(5),dp(11),dp(5));v.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff162637,0xff080d15});
        g.setCornerRadius(dp(19));g.setStroke(dp(1),0x70597c9d);v.setBackground(g);v.setClipToOutline(true);v.setElevation(dp(4));
        LinearLayout header=new LinearLayout(app);header.setGravity(Gravity.CENTER_VERTICAL);
        icon=new ImageView(app);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);header.addView(icon,new LinearLayout.LayoutParams(dp(21),dp(21)));
        name=new TextView(app);name.setTextColor(0xffeff5fc);name.setTextSize(12);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER_VERTICAL);name.setPadding(dp(7),0,0,0);
        header.addView(name,new LinearLayout.LayoutParams(0,dp(27),1));v.addView(header);
        body=new TextView(app);body.setTextColor(0xffd9e6f4);body.setTextSize(13);body.setPadding(dp(2),dp(3),dp(2),dp(5));body.setMaxLines(9);body.setEllipsize(TextUtils.TruncateAt.END);body.setVisibility(View.GONE);
        v.addView(body,new LinearLayout.LayoutParams(-1,-2));
        v.setFocusable(true);v.setOnClickListener(w->reveal());bubble=v;
        try{manager.addView(v,layout());}catch(RuntimeException e){bubble=null;}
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
    private WindowManager.LayoutParams layout(){
        int screen=app.getResources().getDisplayMetrics().widthPixels;
        int middle=screen/2, edge=middle+mainWidth/2;
        int avail=screen-edge-dp(6);
        int width=expanded?Math.min(dp(278),screen-dp(18)):Math.min(dp(151),Math.max(dp(74),avail-dp(4)));
        int left=expanded?Math.max(dp(9),Math.min(edge+dp(6),screen-width-dp(9))):Math.max(dp(4),Math.min(edge+dp(5),screen-width-dp(6)));
        WindowManager.LayoutParams q=new WindowManager.LayoutParams(width,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
        q.gravity=Gravity.TOP|Gravity.LEFT;q.x=left;q.y=expanded?dp(51):dp(11);return q;
    }
    private void place(){if(bubble==null)return;try{manager.updateViewLayout(bubble,layout());}catch(RuntimeException e){hide(false);}}
    void hide(boolean animated){
        main.removeCallbacks(timeout);LinearLayout old=bubble;bubble=null;cue=null;expanded=false;
        if(old==null)return;old.animate().cancel();
        Runnable remove=()->{try{manager.removeViewImmediate(old);}catch(RuntimeException ignored){}};
        if(animated&&android.animation.ValueAnimator.areAnimatorsEnabled())old.animate().alpha(0).translationX(dp(12)).setDuration(155).withEndAction(remove).start();
        else remove.run();
    }
}
