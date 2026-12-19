package com.bourim.lumapad;

import android.animation.ValueAnimator;
import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;

public class MainActivity extends Activity {
    static final int WHITE=0xfff2eee6, MUTED=0xffa4a5ad;
    LinearLayout pane, preview;
    TextView state, summary, toggle, lab, longHint;
    boolean expanded;
    ValueAnimator animation;
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){super.onCreate(b);build();}
    @Override public void onResume(){super.onResume();IslandStartup.restore(this);update();if(pane!=null)pane.postDelayed(this::update,300);}
    @Override public void onConfigurationChanged(android.content.res.Configuration config){super.onConfigurationChanged(config);build();}
    @Override protected void onDestroy(){if(animation!=null)animation.cancel();super.onDestroy();}
    GradientDrawable surface(int a,int b,int r,int border){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b});g.setCornerRadius(dp(r));if(border!=0)g.setStroke(dp(1),border);return g;
    }
    TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;
    }
    TextView action(String name, boolean accent, Runnable cb){
        TextView v=text(name,15,accent?0xff17181c:WHITE);
        v.setTypeface(Typeface.create("sans-serif-medium",0));
        v.setGravity(accent?Gravity.CENTER:Gravity.CENTER_VERTICAL);
        v.setPadding(dp(17),dp(10),dp(17),dp(10));v.setMinHeight(dp(48));
        v.setBackground(new android.graphics.drawable.RippleDrawable(
             android.content.res.ColorStateList.valueOf(accent?0x1814161c:0x27ffffff),
             accent?surface(WHITE,WHITE,26,0):surface(0xff1a1b20,0xff1a1b20,23,0),null));
        v.setFocusable(true);v.setOnClickListener(w->cb.run());return v;
    }
    LinearLayout group(String label,int space) {
        LinearLayout g=new LinearLayout(this);g.setOrientation(LinearLayout.VERTICAL);
        g.setPadding(dp(8),dp(10),dp(8),dp(8));
        g.setBackground(surface(0xff101115,0xff101115,27,0xff212227));
        TextView head=text(label,12,MUTED);head.setPadding(dp(11),dp(3),dp(11),dp(6));
        g.addView(head,new LinearLayout.LayoutParams(-1,-2));add(g,space);return g;
    }
    void row(LinearLayout g,String title,Runnable callback){
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.topMargin=dp(4);
        g.addView(action(title,false,callback),params);
    }
    void add(View v,int space){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(space);pane.addView(v,lp);}
    void build(){
        if(animation!=null){animation.cancel();animation=null;}
        expanded=false;
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xff000000);
        getWindow().setStatusBarColor(0xff000000);getWindow().setNavigationBarColor(0xff000000);
        scroll.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets x=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(x.left,x.top,x.right,x.bottom);return i;});
        FrameLayout center=new FrameLayout(this);
        scroll.addView(center,new ScrollView.LayoutParams(-1,-2));
        pane=new LinearLayout(this);pane.setOrientation(LinearLayout.VERTICAL);
        int width=getResources().getConfiguration().screenWidthDp;
        FrameLayout.LayoutParams fit=new FrameLayout.LayoutParams(width>=560?dp(500):-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        center.addView(pane,fit);pane.setPadding(dp(20),dp(24),dp(20),dp(26));
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon=new ImageView(this);
        int iconResource=getResources().getIdentifier("dysland","mipmap",getPackageName());
        if(iconResource!=0)icon.setImageResource(iconResource);
        else icon.setImageDrawable(new android.graphics.drawable.Drawable(){
            final android.graphics.Paint ink=new android.graphics.Paint(3);
            final android.graphics.Path path=mark();
            android.graphics.Path mark(){
                android.graphics.Path p=new android.graphics.Path();
                p.moveTo(33,41);p.lineTo(63,41);p.cubicTo(70.18f,41,76,46.82f,76,54);
                p.cubicTo(76,61.18f,70.18f,67,63,67);p.lineTo(45,67);
                p.moveTo(33,54);p.lineTo(33,67);return p;
            }
            @Override public void draw(android.graphics.Canvas canvas){
                canvas.save();canvas.translate(getBounds().left,getBounds().top);
                canvas.scale(getBounds().width()/76f,getBounds().height()/76f);canvas.translate(-16,-16);
                ink.setColor(0xff15171c);ink.setStyle(android.graphics.Paint.Style.FILL);
                canvas.drawRoundRect(16,16,92,92,20,20,ink);
                ink.setColor(WHITE);ink.setStyle(android.graphics.Paint.Style.STROKE);
                ink.setStrokeWidth(5.5f);ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                ink.setStrokeJoin(android.graphics.Paint.Join.ROUND);canvas.drawPath(path,ink);canvas.restore();
            }
            @Override public void setAlpha(int alpha){}
            @Override public void setColorFilter(android.graphics.ColorFilter cf){}
            @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        });
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(icon,new LinearLayout.LayoutParams(dp(49),dp(49)));
        TextView title=text("Dysland",34,WHITE);title.setTypeface(Typeface.create("sans-serif-medium",0));
        LinearLayout.LayoutParams titleParams=new LinearLayout.LayoutParams(-2,-2);titleParams.setMarginStart(dp(12));
        header.addView(title,titleParams);add(header,0);
        state=text("",14,MUTED);state.setPadding(dp(2),0,0,0);add(state,9);

        FrameLayout stage=new FrameLayout(this);stage.setMinimumHeight(dp(126));
        stage.setBackground(surface(0xff101115,0xff101115,27,0xff212227));add(stage,18);
        TextView tag=text("Prévia da Ilha",12,MUTED);
        FrameLayout.LayoutParams tagLayout=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL|Gravity.TOP);tagLayout.topMargin=dp(13);stage.addView(tag,tagLayout);
        preview=new LinearLayout(this);preview.setGravity(Gravity.CENTER);preview.setOrientation(LinearLayout.VERTICAL);preview.setPadding(dp(9),0,dp(9),0);preview.setBackground(surface(0xff080c10,0xff141d25,24,0xff344452));
        FrameLayout.LayoutParams pill=new FrameLayout.LayoutParams(dp(126),-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);pill.topMargin=dp(36);stage.addView(preview,pill);
        summary=text("Amostra de faixa",14,WHITE);summary.setGravity(Gravity.CENTER);summary.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        preview.addView(summary,new LinearLayout.LayoutParams(-1,dp(42)));
        lab=text("Prévia · sem reprodução real",12,0xffbed9e6);lab.setGravity(Gravity.CENTER);lab.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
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
        LinearLayout first=group("Ilha",16);
        row(first,"Indicador do Muse",this::museSettings);
        row(first,"Aparência da Ilha",this::chooseTheme);
        row(first,"Permitir mídia e avisos",this::explainAccess);
        row(first,"Avisos de todos os apps",this::chooseNotice);
        LinearLayout media=group("Reprodução",10);
        row(media,"Letras automáticas",this::autoLyrics);
        row(media,"Capas em alta resolução",this::highResCovers);
        row(media,"Importar letra (.lrc)",()->startActivity(new Intent(this,LyricsActivity.class)));
        add(action("Monitor do PC",false,()->startActivity(new Intent(this,RemoteActivity.class))),10);
        setContentView(scroll);
        scroll.requestApplyInsets();update();paintThemePreview();
    }
    void update(){
        if(state==null||toggle==null)return;boolean on=IslandService.isRunning();
        boolean grant=Settings.canDrawOverlays(this);
        state.setText(on?"Ativa · inicia com o tablet":grant?(IslandStartup.wanted(this)?"A Ilha está configurada para iniciar automaticamente":"Desativada · não inicia com o tablet"):"Desativada · permita sobreposição para ativar");
        toggle.setText(on?"Desativar ilha":"Ativar ilha");
    }
    private void museSettings(){
        new AlertDialog.Builder(this).setTitle("Indicador do Muse")
            .setMessage("Em Acessibilidade, abra Aplicativos instalados e ative Dysland: indicador do Muse. É opcional. A ilha usa apenas a presença da janela do Muse para mostrar a onda; não grava áudio.")
            .setNegativeButton("Agora não",null)
            .setPositiveButton("Abrir acessibilidade",(dialog,which)->{
                try {startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}
                catch(ActivityNotFoundException unavailable){
                    Toast.makeText(this,"Abra Configurações → Acessibilidade → Aplicativos instalados.",Toast.LENGTH_LONG).show();
                }
            }).show();
    }
    private void chooseTheme(){
        new AlertDialog.Builder(this).setTitle("Aparência da Ilha")
                .setSingleChoiceItems(new String[]{"Escuro OLED","Claro","Seguir o sistema"},IslandTheme.choice(this),(dialog,n)->{
                    IslandTheme.choose(this,n);dialog.dismiss();paintThemePreview();
                }).setNegativeButton("Fechar",null).show();
    }
    private void paintThemePreview(){
        if(preview==null||summary==null||lab==null)return;
        boolean light=IslandTheme.light(this);
        preview.setBackground(surface(light?IslandTheme.PAPER:0xff000000,light?0xffe4edf5:0xff000000,24,
                light?0x55293948:0x52788b9f));
        summary.setTextColor(light?IslandTheme.INK:WHITE);
        lab.setTextColor(light?IslandTheme.DARK_SECONDARY:0xffbed9e6);
    }
    void setPreview(boolean open){
        expanded=open;
        if(animation!=null){animation.removeAllListeners();animation.cancel();}
        summary.setText(open?"Reprodução":"Amostra de faixa");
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
                .setMessage("O Android oferece acesso às sessões de música por meio do acesso às notificações. A Ilha usa a faixa e os controles do player. Quando os avisos estiverem ativos, a cápsula mostra de qual app veio a notificação, sem ler ou guardar a mensagem. A prévia funciona sem esse acesso.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Abrir ajustes",(a,b)->IslandService.openMediaSettings(this)).show();
    }
    void highResCovers(){
        final boolean on=CoverLoader.internetAllowed(this);
        new AlertDialog.Builder(this).setTitle("Capas em alta resolução")
          .setMessage("A ilha usa as capas que o player entrega. Se você ativar esta opção, ela também poderá baixar imagens públicas diretamente do servidor de capas do Spotify, quando o player fornecer o endereço. Nenhuma conta ou token é enviado.")
          .setNegativeButton("Cancelar",null).setPositiveButton(on?"Desativar":"Ativar",(d,b)->CoverLoader.allowInternet(this,!on)).show();
    }
    void autoLyrics(){
        final boolean on=AutoLyrics.isEnabled(this);
        new AlertDialog.Builder(this).setTitle("Letras automáticas")
          .setMessage(on?"O Dysland usa o LRCLIB para buscar letras sincronizadas.":"Ao ativar, o Dysland envia título, artista, álbum e duração da faixa ao LRCLIB, quando você expande a ilha. Não envia áudio nem dados de conta. Se não achar uma letra sincronizada, não mostra aviso.")
          .setNegativeButton("Cancelar",null)
          .setPositiveButton(on?"Desativar":"Ativar",(d,b)->AutoLyrics.setEnabled(this,!on)).show();
    }
    void chooseNotice(){
        final boolean all=IslandNotifications.ALL.equals(IslandNotifications.getPreviewPackage(this));
        new AlertDialog.Builder(this).setTitle("Avisos na ilha")
          .setMessage("Mostra qual app enviou um aviso, sem texto da mensagem. Precisa do acesso a notificações do Android.")
          .setNegativeButton("Fechar",null)
          .setPositiveButton(all?"Desativar":"Ativar para todos",(d,b)->IslandNotifications.setPreviewPackage(this,all?"":IslandNotifications.ALL)).show();
    }
}
