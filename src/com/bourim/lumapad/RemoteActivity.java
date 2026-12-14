package com.bourim.lumapad;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.*;

public class RemoteActivity extends Activity {
  int px(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
  TextView label(String t,int sz,int color){TextView v=new TextView(this);v.setText(t);v.setTextSize(sz);v.setTextColor(color);return v;}
  void link(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){Toast.makeText(this,"Não há navegador disponível.",Toast.LENGTH_SHORT).show();}}
  void viewer(){
    Intent open=getPackageManager().getLaunchIntentForPackage("ph.spacedesk.beta");
    if(open!=null){try{startActivity(open);return;}catch(Exception ignored){}}
    link("https://play.google.com/store/apps/details?id=ph.spacedesk.beta");
  }
  TextView button(String title,Runnable cb){
    TextView v=label(title,15,0xffecf9ff);v.setGravity(Gravity.CENTER_VERTICAL);v.setPadding(px(18),0,px(18),0);v.setMinHeight(px(52));v.setFocusable(true);v.setOnClickListener(w->cb.run());
    GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff23445f,0xff153047});d.setCornerRadius(px(19));d.setStroke(px(1),0xff4c6780);v.setBackground(d);return v;
  }
  @Override protected void onCreate(Bundle state){
    super.onCreate(state);ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(0xff0b1927);
    scroll.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets s=i.getInsets(WindowInsets.Type.systemBars());v.setPadding(s.left,s.top,s.right,s.bottom);return i;});
    LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(px(27),px(24),px(27),px(30));scroll.addView(l);
    TextView brand=label("LUMA PAD  /  REMOTE",11,0xffa3c2d6);brand.setLetterSpacing(.15f);l.addView(brand);
    TextView title=label("Monitor do PC",35,0xfff1f9fc);title.setTypeface(Typeface.create("sans-serif-light",0));l.addView(title);
    TextView desc=label("Nesta versão, o atalho abre um visualizador externo para testar a tela estendida. O Luma Pad ainda não tem um receptor próprio.",16,0xffb8cbd7);desc.setPadding(0,px(10),0,px(20));l.addView(desc);
    l.addView(button("Abrir spacedesk no tablet",this::viewer));
    TextView how=label("1. Instale o driver spacedesk no Windows.\n2. Conecte os dois aparelhos à mesma rede de confiança.\n3. Abra o visualizador e escolha o PC.\n4. No Windows, use Win + P → Estender.",14,0xffb8cbd7);how.setPadding(0,px(17),0,px(17));l.addView(how);
    l.addView(button("Driver oficial para Windows",()->link("https://www.spacedesk.net/download/")));
    TextView tip=label("O spacedesk é separado do Luma Pad e tem seus próprios termos. Nada é instalado automaticamente.",12,0xff9ab3c5);tip.setPadding(0,px(15),0,0);l.addView(tip);
    setContentView(scroll);
  }
}
