package com.bourim.lumapad;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    static final int WHITE=0xffeff7fb, MUTED=0xffa8bfd0;
    LinearLayout pane, preview;
    TextView state, summary, toggle, lab, longHint;
    boolean expanded;
    ValueAnimator animation;
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){super.onCreate(b);build();}
    @Override public void onResume(){super.onResume();update();}
    @Override public void onConfigurationChanged(android.content.res.Configuration config){super.onConfigurationChanged(config);build();}
    @Override protected void onDestroy(){if(animation!=null)animation.cancel();super.onDestroy();}
    GradientDrawable surface(int a,int b,int r,int border){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b});g.setCornerRadius(dp(r));if(border!=0)g.setStroke(dp(1),border);return g;
    }
    TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;
    }
    TextView action(String name, boolean accent, Runnable cb){
        TextView v=text(name,15,accent?0xff102533:WHITE);
        v.setTypeface(Typeface.create("sans-serif-medium",0));v.setGravity(Gravity.CENTER_VERTICAL);v.setPadding(dp(17),dp(10),dp(17),dp(10));v.setMinHeight(dp(50));
        v.setBackground(accent?surface(0xffd0eafa,0xff9eccdf,17,0):surface(0x403d667e,0x28536b82,17,0x40567389));
        v.setFocusable(true);v.setOnClickListener(w->cb.run());return v;
    }
    void add(View v,int space){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(space);pane.addView(v,lp);}
    void build(){
        if(animation!=null){animation.cancel();animation=null;}
        expanded=false;
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(surface(0xff132b3d,0xff0a1522,0,0));
        scroll.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets x=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(x.left,x.top,x.right,x.bottom);return i;});
        FrameLayout center=new FrameLayout(this);
        scroll.addView(center,new ScrollView.LayoutParams(-1,-2));
        pane=new LinearLayout(this);pane.setOrientation(LinearLayout.VERTICAL);
        int width=getResources().getConfiguration().screenWidthDp;
        FrameLayout.LayoutParams fit=new FrameLayout.LayoutParams(width>=590?dp(550):-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        center.addView(pane,fit);pane.setPadding(dp(23),dp(28),dp(23),dp(28));
        TextView brand=text("◈   LUMA PAD",12,0xffb6d7e6);brand.setLetterSpacing(.17f);add(brand,0);
        TextView title=text("Ilha Luma",40,WHITE);title.setTypeface(Typeface.create("sans-serif-light",0));add(title,5);
        state=text("",14,MUTED);add(state,3);

        FrameLayout stage=new FrameLayout(this);stage.setMinimumHeight(dp(124));stage.setBackground(surface(0xff122534,0xff0b1723,23,0xff355164));add(stage,18);
        TextView tag=text("PRÉVIA INTERATIVA",10,MUTED);tag.setLetterSpacing(.12f);
        FrameLayout.LayoutParams tagLayout=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL|Gravity.TOP);tagLayout.topMargin=dp(13);stage.addView(tag,tagLayout);
        preview=new LinearLayout(this);preview.setGravity(Gravity.CENTER);preview.setOrientation(LinearLayout.VERTICAL);preview.setPadding(dp(9),0,dp(9),0);preview.setBackground(surface(0xff080c10,0xff141d25,24,0xff344452));
        FrameLayout.LayoutParams pill=new FrameLayout.LayoutParams(dp(126),-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);pill.topMargin=dp(36);stage.addView(preview,pill);
        summary=text("●   Luma",14,WHITE);summary.setGravity(Gravity.CENTER);summary.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        preview.addView(summary,new LinearLayout.LayoutParams(-1,dp(42)));
        lab=text("Timer  ·  Mídia  ·  Monitor",12,0xffbed9e6);lab.setGravity(Gravity.CENTER);lab.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        preview.addView(lab,new LinearLayout.LayoutParams(-1,dp(27)));lab.setVisibility(View.GONE);
        preview.setContentDescription("Prévia da ilha. Toque ou segure para expandir.");preview.setFocusable(true);
        preview.setOnClickListener(v->setPreview(!expanded));preview.setOnLongClickListener(v->{if(!expanded)setPreview(true);return true;});
        longHint=text("Toque ou segure para expandir.",12,MUTED);longHint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hint=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);hint.bottomMargin=dp(12);stage.addView(longHint,hint);
        toggle=action("",true,()->{
            if(IslandService.isRunning()){IslandService.disable(this);pane.postDelayed(this::update,300);}
            else if(!IslandService.enable(this)){Toast.makeText(this,"Conceda a sobreposição, volte e toque em Ativar ilha.",Toast.LENGTH_LONG).show();}
            else {pane.postDelayed(this::update,300);pane.postDelayed(this::update,900);}
        });add(toggle,16);
        add(action("Permitir mídia e avisos",false,this::explainAccess),11);
        add(action("Escolher app para avisos",false,this::chooseNotice),7);
        add(action("Importar letra (.lrc)",false,()->startActivity(new Intent(this,LyricsActivity.class))),7);
        add(action("Monitor do PC",false,()->startActivity(new Intent(this,RemoteActivity.class))),7);
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            add(action("Receber aviso de fim do timer",false,()->requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},471)),7);
        setContentView(scroll);
        scroll.requestApplyInsets();update();
    }
    void update(){
        if(state==null||toggle==null)return;boolean on=IslandService.isRunning();
        boolean grant=Settings.canDrawOverlays(this);
        state.setText(on?"Ativa sobre outros apps":grant?"Pronta para ativar":"Desativada · a prévia não precisa de permissões");
        toggle.setText(on?"Desativar ilha":"Ativar ilha");
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==471)build();}
    void setPreview(boolean open){
        expanded=open;
        if(animation!=null){animation.removeAllListeners();animation.cancel();}
        summary.setText(open?"Luma Pad":"●   Luma");
        longHint.setVisibility(open?View.INVISIBLE:View.VISIBLE);
        lab.setVisibility(open?View.VISIBLE:View.GONE);
        preview.setContentDescription(open?"Prévia da ilha expandida. Toque para recolher.":"Prévia da ilha. Toque ou segure para expandir.");
        int width=dp(open?232:126);
        if(!ValueAnimator.areAnimatorsEnabled()){resizePreview(width);return;}
        animation=ValueAnimator.ofInt(preview.getLayoutParams().width,width);
        animation.setDuration(250);animation.setInterpolator(new PathInterpolator(.2f,.81f,.22f,1f));
        animation.addUpdateListener(a->resizePreview((Integer)a.getAnimatedValue()));animation.start();
    }
    void resizePreview(int w){ViewGroup.LayoutParams p=preview.getLayoutParams();p.width=w;preview.setLayoutParams(p);}
    void explainAccess(){
        new AlertDialog.Builder(this).setTitle("Mídia e avisos opcionais")
                .setMessage("O Android oferece acesso às sessões de música por meio do acesso às notificações. A Ilha usa a faixa e os controles do player. Para avisos, mostra só o nome do app que você escolher, sem ler ou guardar mensagens. O timer funciona sem esse acesso.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Abrir ajustes",(a,b)->IslandService.openMediaSettings(this)).show();
    }
    void chooseNotice(){
        PackageManager pm=getPackageManager();Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        TreeMap<String,String> labels=new TreeMap<>();HashSet<String> seen=new HashSet<>();
        for(ResolveInfo r:pm.queryIntentActivities(query,0)){
            if(r.activityInfo==null)continue;String pkg=r.activityInfo.packageName;
            if(pkg==null||pkg.equals(getPackageName())||!seen.add(pkg))continue;
            CharSequence label;try{label=r.loadLabel(pm);}catch(RuntimeException e){label=pkg;}
            String key=(label==null?pkg:label.toString());if(labels.containsKey(key))key+=" · "+pkg;
            labels.put(key,pkg);
        }
        ArrayList<CharSequence> names=new ArrayList<>();ArrayList<String> pkgs=new ArrayList<>();
        names.add("Desativar avisos");pkgs.add("");int selected=0;
        String current=IslandNotifications.getPreviewPackage(this);
        for(Map.Entry<String,String> e:labels.entrySet()){if(e.getValue().equals(current))selected=names.size();names.add(e.getKey());pkgs.add(e.getValue());}
        new AlertDialog.Builder(this).setTitle("Qual app pode avisar na ilha?").setSingleChoiceItems(names.toArray(new CharSequence[0]),selected,(dialog,index)->{
            IslandNotifications.setPreviewPackage(this,pkgs.get(index));dialog.dismiss();
            Toast.makeText(this,index==0?"Avisos desativados":"A ilha só vai mostrar o nome desse app.",Toast.LENGTH_SHORT).show();
        }).setNegativeButton("Fechar",null).show();
    }
}
