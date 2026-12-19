package com.bourim.lumapad;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

final class FocusIslandPanel extends LinearLayout {
    private final FocusClock clock = new FocusClock();
    private final SharedPreferences saved;
    private final int boot;
    private final TextView mode, time, toggle, plus, reset;
    private final LinearLayout presets, controls;

    FocusIslandPanel(Context c,Runnable back,Runnable updated){
        super(c);
        saved=c.getSharedPreferences("island_focus",Context.MODE_PRIVATE);
        boot=Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
        if(boot>=0 && saved.getInt("boot",-2)==boot){
            clock.mode=saved.getInt("mode",0);clock.running=saved.getBoolean("running",false);
            clock.accumulated=saved.getLong("accumulated",0);clock.startedAt=saved.getLong("start",0);
            clock.target=saved.getLong("target",0);
            if(clock.mode<0||clock.mode>2||clock.startedAt>SystemClock.elapsedRealtime())clock.reset();
        }
        setOrientation(VERTICAL);setPadding(dp(8),dp(5),dp(8),dp(7));
        LinearLayout title=new LinearLayout(c);title.setGravity(Gravity.CENTER_VERTICAL);
        IslandIconAction arrow=new IslandIconAction(c,"island_keyboard_back","Voltar");
        arrow.setOnClickListener(v->back.run());title.addView(arrow,new LayoutParams(dp(44),dp(44)));
        mode=label("Foco",15);title.addView(mode,new LayoutParams(0,dp(44),1));addView(title);
        time=label("",30);time.setGravity(Gravity.CENTER);time.setTypeface(android.graphics.Typeface.MONOSPACE);
        addView(time,new LayoutParams(-1,dp(45)));
        presets=new LinearLayout(c);
        button(presets,"5 min",()->mutate(()->clock.start(FocusClock.TIMER,300000,now()),updated));
        button(presets,"25 min",()->mutate(()->clock.start(FocusClock.TIMER,1500000,now()),updated));
        button(presets,"Cronômetro",()->mutate(()->clock.start(FocusClock.STOPWATCH,0,now()),updated));
        addView(presets,new LayoutParams(-1,dp(48)));
        controls=new LinearLayout(c);
        toggle=button(controls,"Pausar",()->mutate(()->clock.toggle(now()),updated));
        plus=button(controls,"+5 min",()->mutate(()->clock.addFive(now()),updated));
        reset=button(controls,"Zerar",()->mutate(clock::reset,updated));
        addView(controls,new LayoutParams(-1,dp(48)));
        refresh();
    }
    private long now(){return SystemClock.elapsedRealtime();}
    private int dp(int x){return Math.round(getResources().getDisplayMetrics().density*x);}
    private TextView label(String title,int sp){TextView v=new TextView(getContext());v.setText(title);v.setTextSize(sp);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private TextView button(LinearLayout row,String title,Runnable action){
        TextView t=label(title,13);t.setGravity(Gravity.CENTER);t.setSingleLine(true);
        t.setFocusable(true);t.setOnClickListener(v->action.run());
        t.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x336a95cb),null,null));
        row.addView(t,new LayoutParams(0,-1,1));return t;
    }
    private void mutate(Runnable action,Runnable updated){action.run();persist();refresh();updated.run();}
    private void persist(){saved.edit().putInt("boot",boot).putInt("mode",clock.mode)
        .putBoolean("running",clock.running).putLong("start",clock.startedAt)
        .putLong("accumulated",clock.accumulated).putLong("target",clock.target).apply();}
    private void text(TextView v,String next){if(!android.text.TextUtils.equals(v.getText(),next))v.setText(next);}
    void refresh(){
        final long n=now();
        if(clock.settle(n))persist();
        boolean active=clock.mode!=FocusClock.IDLE;
        text(mode,clock.mode==FocusClock.STOPWATCH?"Cronômetro":clock.finished(n)?"Tempo esgotado":"Foco");
        text(time,active?FocusClock.label(clock.mode,clock.value(n)):"00:00");
        text(toggle,clock.finished(n)?"Reiniciar":clock.running?"Pausar":"Retomar");
        presets.setVisibility(active?GONE:VISIBLE);controls.setVisibility(active?VISIBLE:GONE);
        plus.setVisibility(clock.mode==FocusClock.TIMER?VISIBLE:GONE);
    }
    String compactLabel(){long n=now();if(!clock.hasChip(n))return null;
        if(clock.finished(n))return "Tempo esgotado";
        return (clock.mode==FocusClock.TIMER?"Foco":"Cronômetro")+"  "+FocusClock.label(clock.mode,clock.value(n));}
    void palette(boolean light){
        int ink=light?IslandTheme.INK:0xfff3f6ff;
        mode.setTextColor(ink);time.setTextColor(ink);toggle.setTextColor(ink);plus.setTextColor(ink);reset.setTextColor(ink);
        for(int i=0;i<presets.getChildCount();i++)((TextView)presets.getChildAt(i)).setTextColor(ink);
        ((IslandIconAction)((LinearLayout)getChildAt(0)).getChildAt(0)).setColorFilter(ink);
    }
}