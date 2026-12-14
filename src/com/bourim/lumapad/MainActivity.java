package com.bourim.lumapad;

import android.app.*;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.text.*;
import java.text.Collator;
import java.util.*;

public class MainActivity extends Activity {
  final static int WHITE=0xfff5fafc, MUTED=0xffb3c5d1, INK=0xff102435;
  android.content.SharedPreferences prefs;
  FrameLayout outer; LinearLayout screen, hero, dock, grid;
  EditText search; TextView empty; boolean light; boolean library;
  final ArrayList<App> apps=new ArrayList<>();
  String initialization=""; boolean recovering=false;
  static class App { ComponentName component; CharSequence name; Drawable icon; App(ComponentName c,CharSequence n,Drawable i){component=c;name=n;icon=i;} }
  int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
  @Override public void onCreate(Bundle b){
    super.onCreate(b);
    prefs=getSharedPreferences("pad",0); light=prefs.getBoolean("light",false);
    startHome();
  }
  void startHome(){
    try {
      recovering=false;initialization="Lista de aplicativos";scan();
      initialization="Tela inicial";render();
    } catch (RuntimeException|LinkageError e) { safeHome(e); }
  }
  @Override public void onResume(){
    super.onResume();
    if(prefs!=null&&!recovering&&grid!=null)try{initialization="Atualização dos aplicativos";scan();populate();renderDock();}catch(RuntimeException|LinkageError e){safeHome(e);}
  }
  @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(!recovering)startHome();}
  void safeHome(Throwable failure) {
    recovering=true;grid=null;
    android.util.Log.e("LumaPad",initialization,failure);
    LinearLayout basic=col();pad(basic,24,32);basic.setGravity(Gravity.CENTER_VERTICAL);
    basic.setBackgroundColor(0xff0b1927);
    TextView h=text("Luma Pad",29,WHITE);bold(h);basic.addView(h);
    basic.addView(text("A tela inicial abriu no modo de recuperação.",16,WHITE));gap(basic,16);
    basic.addView(text("Etapa: "+initialization+" / "+failure.getClass().getSimpleName(),13,MUTED));gap(basic,16);
    basic.addView(button("Tentar de novo",this::startHome));gap(basic,8);
    basic.addView(button("Voltar para tela inicial padrão",()->setting(Settings.ACTION_HOME_SETTINGS)));
    setContentView(basic);
  }
  void scan(){
    PackageManager pm=getPackageManager();
    List<ResolveInfo> found=pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0);
    apps.clear(); HashSet<ComponentName> seen=new HashSet<>();
    for(ResolveInfo info:found){ActivityInfo a=info.activityInfo; if(a==null||a.packageName.equals(getPackageName()))continue;
      ComponentName c=new ComponentName(a.packageName,a.name);
      if(!seen.add(c))continue;
      CharSequence label;
      Drawable icon;
      try{label=info.loadLabel(pm);}catch(RuntimeException unavailable){label=a.packageName;}
      try{icon=info.loadIcon(pm);}catch(RuntimeException unavailable){icon=pm.getDefaultActivityIcon();}
      if(label==null || label.length()==0)label=a.packageName;
      if(icon==null) icon=pm.getDefaultActivityIcon();
      apps.add(new App(c,label,icon));
    }
    Collator col=Collator.getInstance();apps.sort((a,b)->col.compare(a.name.toString(),b.name.toString()));
  }
  GradientDrawable ink(int top,int bottom,float r,int stroke){
    GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{top,bottom});d.setCornerRadius(dp(r)); if(stroke!=0)d.setStroke(dp(1),stroke);return d;
  }
  GradientDrawable glass(float r){return light?ink(0xc8ffffff,0x72eef8ff,r,0xb0ffffff):ink(0x4545a3bf,0x25142038,r,0x50d2eeff);}
  int fg(){return light?INK:WHITE;}int muted(){return light?0xff34526a:MUTED;}
  TextView text(String s,float size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
  void bold(TextView t){t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));}
  void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
  LinearLayout row(){LinearLayout x=new LinearLayout(this);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
  LinearLayout col(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.VERTICAL);return x;}
  TextView button(String s,Runnable action){TextView t=text(s,13,fg());bold(t);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(46));pad(t,13,3);t.setBackground(glass(23));t.setFocusable(true);t.setOnClickListener(v->action.run());return t;}
  void gap(LinearLayout parent,int v){parent.addView(new android.view.View(this),new LinearLayout.LayoutParams(1,dp(v)));}
  void render(){
    final String savedQuery=search!=null&&library?search.getText().toString():"";
    if(android.os.Build.VERSION.SDK_INT<35)getWindow().setDecorFitsSystemWindows(false);
    outer=new FrameLayout(this); outer.addView(new Backdrop(),new FrameLayout.LayoutParams(-1,-1));
    screen=col(); FrameLayout.LayoutParams content=new FrameLayout.LayoutParams(-1,-1); outer.addView(screen,content);
    screen.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());int g=dp(getResources().getConfiguration().screenWidthDp>=690?36:17);v.setPadding(g+bars.left,dp(8)+bars.top,g+bars.right,dp(12)+bars.bottom);return i;});
    setContentView(outer);
    final FrameLayout installed=outer;
    installed.post(()->{
      if(installed!=outer || recovering || isFinishing())return;
      WindowInsetsController controls=installed.getWindowInsetsController();
      if(controls!=null){
        int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        controls.setSystemBarsAppearance(light?mask:0,mask);
      }
      installed.requestApplyInsets();
    });
    LinearLayout bar=row();
    TextView mark=text("◈  Luma Pad",16,fg());bold(mark);mark.setLetterSpacing(.035f);
    bar.addView(mark,new LinearLayout.LayoutParams(0,dp(46),1));
    TextView lib=button(library?"Início":"Buscar",()->{library=!library;render(); if(library){search.requestFocus();search.postDelayed(()->((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(search,InputMethodManager.SHOW_IMPLICIT),150);}});
    bar.addView(lib); LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.leftMargin=dp(8);
    bar.addView(button("Ajustes",this::options),bp);screen.addView(bar);
    gap(screen,12);
    if(!library){
      hero=col();hero.setBackground(glass(25));pad(hero,21,13);
      TextView day=text(new java.text.SimpleDateFormat("EEE, d 'de' MMMM",new Locale("pt","BR")).format(new Date()).toUpperCase(new Locale("pt","BR")),11,muted());day.setLetterSpacing(.14f);bold(day);hero.addView(day);
      TextClock clock=new TextClock(this);clock.setFormat12Hour("HH:mm");clock.setFormat24Hour("HH:mm");clock.setTextSize(getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE?38:48);clock.setTextColor(fg());clock.setTypeface(Typeface.create("sans-serif-light",0));hero.addView(clock);
      if(getResources().getConfiguration().screenWidthDp>=560) {
        LinearLayout widgets=row();widgets.setBaselineAligned(false);
        widgets.addView(hero,new LinearLayout.LayoutParams(1,dp(110),1));
        TextView rem=button("◫   Monitor do PC",()->startActivity(new Intent(this,RemoteActivity.class)));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(1,dp(110),1);rp.leftMargin=dp(12);widgets.addView(rem,rp);screen.addView(widgets);
      } else {screen.addView(hero);}gap(screen,12);search=null;
    } else {
      search=new EditText(this);search.setSingleLine(true);search.setHint("Pesquisar apps");search.setContentDescription("Pesquisar apps");search.setTextColor(fg());search.setHintTextColor(muted());search.setBackground(glass(21));pad(search,17,8);search.setText(savedQuery);screen.addView(search,new LinearLayout.LayoutParams(-1,dp(48)));
      search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){populate();}public void afterTextChanged(Editable e){}});
      gap(screen,8);
    }
    ScrollView scroll=new ScrollView(this);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);
    LinearLayout body=col();
    empty=text("",14,muted());empty.setGravity(Gravity.CENTER);pad(empty,10,18);body.addView(empty);
    grid=col();body.addView(grid,new LinearLayout.LayoutParams(-1,-2));
    scroll.addView(body,new ScrollView.LayoutParams(-1,-2));screen.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    dock=row();dock.setGravity(Gravity.CENTER);dock.setBackground(glass(27));pad(dock,6,6);
    LinearLayout.LayoutParams dockLp=new LinearLayout.LayoutParams(-2,-2);dockLp.gravity=Gravity.CENTER_HORIZONTAL;dockLp.topMargin=dp(10);screen.addView(dock,dockLp);
    populate();renderDock();
  }
  int columns(){int w=getResources().getConfiguration().screenWidthDp;return w>=780?8:w>=590?7:w>=445?6:w>=355?5:4;}
  void populate(){
    if(grid==null)return;grid.removeAllViews();int cols=columns(),count=0;
    LinearLayout line=null;
    String q=search==null?"":java.text.Normalizer.normalize(search.getText().toString().trim().toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","");
    for(App a:apps){
      String n=java.text.Normalizer.normalize(a.name.toString().toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","");
      if(!n.contains(q))continue;
      if(count%cols==0){
        line=row();line.setBaselineAligned(false);
        grid.addView(line,new LinearLayout.LayoutParams(-1,dp(80)));
      }
      if(line!=null)line.addView(tile(a,false),new LinearLayout.LayoutParams(0,-1,1));
      count++;
    }
    if(line!=null)for(int remaining=(cols-count%cols)%cols;remaining>0;remaining--)
      line.addView(new Space(this),new LinearLayout.LayoutParams(0,-1,1));
    empty.setText(apps.isEmpty()?"Nenhum app disponível":"Nenhum app encontrado");empty.setVisibility(count==0?View.VISIBLE:View.GONE);
  }
  View tile(App a,boolean isDock){
    LinearLayout t=col();t.setGravity(Gravity.CENTER);t.setContentDescription(a.name);t.setFocusable(true);t.setPadding(dp(3),dp(2),dp(3),dp(2));
    ImageView icon=new ImageView(this);
    try {
      Drawable.ConstantState state=a.icon.getConstantState();
      icon.setImageDrawable(state==null?a.icon:state.newDrawable(getResources()).mutate());
    } catch(RuntimeException e) { icon.setImageResource(android.R.drawable.sym_def_app_icon); }
    icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
    t.addView(icon,new LinearLayout.LayoutParams(dp(isDock?37:44),dp(isDock?37:44)));
    if(!isDock){TextView label=text(a.name.toString(),11,fg());label.setMaxLines(1);label.setEllipsize(android.text.TextUtils.TruncateAt.END);label.setGravity(Gravity.CENTER);t.addView(label,new LinearLayout.LayoutParams(-1,dp(20)));}
    t.setOnClickListener(v->{try{ startActivity(Intent.makeMainActivity(a.component)); }catch(ActivityNotFoundException|SecurityException ex){toast("Não foi possível abrir este app.");}});
    t.setOnLongClickListener(v->{togglePin(a);return true;});return t;
  }
  ArrayList<String> pins(){
    String str=prefs.getString("pins","");
    ArrayList<String> out=new ArrayList<>(); for(String x:str.split("\\|"))if(!x.isEmpty()&&!out.contains(x))out.add(x);
    if(!prefs.contains("pins")){
      String[][] preferred={{"com.sec.android.app.sbrowser","com.android.chrome"},{"com.sec.android.app.myfiles","com.google.android.documentsui"},{"com.sec.android.gallery3d","com.google.android.apps.photos"},{"com.android.settings"}};
      for(String[] group:preferred){outer:for(String pkg:group)for(App app:apps)if(pkg.equals(app.component.getPackageName())){out.add(app.component.flattenToString());break outer;}}
    }
    return out;
  }
  void togglePin(App a){
    String k=a.component.flattenToString();ArrayList<String> list=pins();
    boolean was=list.remove(k);
    if(!was){if(list.size()>=5){toast("O dock comporta cinco apps. Remova um primeiro.");return;}list.add(k);}
    prefs.edit().putString("pins",String.join("|",list)).apply();renderDock();toast(was?"Removido do dock":"Fixado no dock");
  }
  void renderDock(){
    if(dock==null)return;dock.removeAllViews();
    for(String k:pins()) for(App a:apps)if(a.component.flattenToString().equals(k)){
      dock.addView(tile(a,true),new LinearLayout.LayoutParams(dp(43),dp(45)));break;
    }
    TextView dockSearch=button("⌕",()->{library=true;render();search.requestFocus();search.postDelayed(()->((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(search,InputMethodManager.SHOW_IMPLICIT),150);});
    dockSearch.setContentDescription("Biblioteca e busca de apps");dock.addView(dockSearch);
    TextView pin=button("+",()->{if(apps.isEmpty())return;CharSequence[] names=new CharSequence[apps.size()];for(int i=0;i<apps.size();i++)names[i]=apps.get(i).name;new AlertDialog.Builder(this).setTitle("Fixar ou remover do dock").setItems(names,(a,b)->togglePin(apps.get(b))).setNegativeButton("Cancelar",null).show();});
    pin.setContentDescription("Personalizar dock");LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.leftMargin=dp(5);dock.addView(pin,p);
    TextView remote=button("◫",()->startActivity(new Intent(this,RemoteActivity.class)));remote.setContentDescription("Monitor do PC");LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.leftMargin=dp(5);dock.addView(remote,rp);
  }
  void options(){
    boolean on=IslandService.isRunning();
    String[] items={"Tornar tela inicial padrão","Prévia da ilha",""+(on?"Desativar ilha flutuante":"Ativar ilha flutuante"),"Permitir controles de mídia (opcional)",light?"Visual escuro":"Visual claro","Voltar à tela inicial Samsung","Notificações na ilha (opcional)","Importar letra .lrc"};
    new AlertDialog.Builder(this).setTitle("Ajustes do Luma Pad").setItems(items,(d,which)->{
      switch(which){
        case 0:
          RoleManager manager=getSystemService(RoleManager.class);
          if(manager!=null&&manager.isRoleHeld(RoleManager.ROLE_HOME)){toast("Luma Pad já é sua tela inicial.");break;}
          if(manager!=null&&manager.isRoleAvailable(RoleManager.ROLE_HOME)){try{startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_HOME),1);break;}catch(ActivityNotFoundException ignored){}}
          setting(Settings.ACTION_HOME_SETTINGS);break;
        case 1: demo();break;
        case 2: if(on)IslandService.disable(this);else if(!IslandService.enable(this))toast("Depois da permissão, volte e toque em Ativar ilha flutuante.");else toast("Ilha ativada. Toque nela para expandir.");break;
        case 3: new AlertDialog.Builder(this).setTitle("Controles de mídia").setMessage("O Android pede acesso às notificações para dar acesso às sessões de música. O Luma Pad não lê textos de mensagens; usa apenas a mídia ativa. Você pode deixar desativado e usar o timer.").setNegativeButton("Agora não",null).setPositiveButton("Abrir ajustes",(p,q)->IslandService.openMediaSettings(this)).show();break;
        case 4: light=!light;prefs.edit().putBoolean("light",light).apply();render();break;
        case 5: setting(Settings.ACTION_HOME_SETTINGS);break;
        case 6: chooseNotice();break;
        case 7: startActivity(new Intent(this,LyricsActivity.class));break;
      }
    }).setNegativeButton("Fechar",null).show();
  }
  void chooseNotice(){
    final CharSequence[] list=new CharSequence[apps.size()+1];list[0]="Não mostrar notificações";for(int i=0;i<apps.size();i++)list[i+1]=apps.get(i).name;
    new AlertDialog.Builder(this).setTitle("Qual app pode avisar na ilha?").setItems(list,(d,index)->{
      IslandNotifications.setPreviewPackage(this,index==0?"":apps.get(index-1).component.getPackageName());
      if(index>0){toast("A ilha mostra só o nome do app, sem mensagens. Ative o acesso de mídia se ainda não concedeu.");}
    }).setNegativeButton("Cancelar",null).show();
  }
  void demo(){
    LinearLayout wrap=col();pad(wrap,20,12);TextView note=text("Prévia local • sem permissões",13,muted());wrap.addView(note);
    TextView pill=button("●   Ilha   ·   Toque para expandir",()->{});pill.setTextColor(WHITE);pill.setBackground(ink(0xff0e1a26,0xff101318,26,0xff325164));
    gap(wrap,9);wrap.addView(pill);boolean[] expanded={false};
    pill.setOnClickListener(v->{expanded[0]=!expanded[0];pill.animate().cancel();pill.setAlpha(.55f);pill.setScaleX(.96f);pill.setText(expanded[0]?"Luma Pad\nTimer e controles de mídia":"●   Ilha   ·   Toque para expandir");pill.setMinHeight(dp(expanded[0]?84:46));pill.animate().alpha(1).scaleX(1).setDuration(200).start();});
    pill.setOnLongClickListener(v->{if(!expanded[0])v.performClick();return true;});
    AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Experimente a ilha").setView(wrap).setPositiveButton("Fechar",null).create();dlg.show();
    wrap.setBackgroundColor(light?0xffe8f1f8:0xff152335);
  }
  void setting(String action){try{startActivity(new Intent(action));}catch(ActivityNotFoundException e){toast("Procure Aplicativos padrão nas Configurações.");}}
  void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
  class Backdrop extends View {
    android.graphics.Paint p=new android.graphics.Paint(3);
    Backdrop(){super(MainActivity.this);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    @Override protected void onDraw(android.graphics.Canvas c){float w=getWidth(),h=getHeight();if(w==0||h==0)return;
      p.setShader(new android.graphics.LinearGradient(0,0,w,h,light?new int[]{0xffb3d6e5,0xffe0e5ee,0xffa2bec9}:new int[]{0xff0c2336,0xff081521,0xff152640},null,android.graphics.Shader.TileMode.CLAMP));c.drawPaint(p);
      p.setShader(new android.graphics.RadialGradient(w*.20f,h*.29f,Math.max(w,h)*.67f,light?0xbbf2f2f9:0x66406c94,Color.TRANSPARENT,android.graphics.Shader.TileMode.CLAMP));c.drawPaint(p);
      p.setShader(new android.graphics.RadialGradient(w*.86f,h*.77f,Math.max(w,h)*.58f,light?0x99d8d0bb:0x6f2b5671,Color.TRANSPARENT,android.graphics.Shader.TileMode.CLAMP));c.drawPaint(p);p.setShader(null);
    }
  }
}
