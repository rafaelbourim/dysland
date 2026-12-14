package com.bourim.lumapad;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class RemoteActivity extends Activity {
  int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
  @Override protected void onCreate(Bundle b){
    super.onCreate(b);LinearLayout c=new LinearLayout(this);c.setOrientation(1);c.setGravity(Gravity.CENTER_VERTICAL);
    c.setBackgroundColor(0xff000000);c.setPadding(dp(28),dp(28),dp(28),dp(28));
    c.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets x=i.getInsets(WindowInsets.Type.systemBars());v.setPadding(x.left+dp(28),x.top+dp(28),x.right+dp(28),x.bottom+dp(28));return i;});
    TextView title=new TextView(this);title.setText("Monitor do Luma Remote");title.setTextSize(27);title.setTextColor(Color.WHITE);c.addView(title);
    TextView status=new TextView(this);status.setText("Cliente nativo do Luma Remote. Para exibir a imagem, o PC precisa estar com o serviço de Monitor ativo. O serviço Windows atual não transmite vídeo.");status.setTextSize(15);status.setTextColor(0xffa9afbb);status.setPadding(0,dp(12),0,dp(15));c.addView(status);
    Button pair=new Button(this);pair.setText("Abrir o monitor original");
    pair.setOnClickListener(v->startActivity(new Intent(this,app.luma.remote.MonitorActivity.class)));c.addView(pair);
    setContentView(c);c.requestApplyInsets();
  }
}
