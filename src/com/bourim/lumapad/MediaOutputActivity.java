package com.bourim.lumapad;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.provider.Settings;
import android.media.MediaRouter2;
import android.widget.*;
import android.view.*;

public class MediaOutputActivity extends Activity {
    boolean tried;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setGravity(Gravity.CENTER_VERTICAL);
        int p=Math.round(28*getResources().getDisplayMetrics().density);
        l.setPadding(p,p,p,p);l.setBackgroundColor(0xff000000);
        Button audio=new Button(this);audio.setText("Abrir seletor de saída do Android");
        audio.setOnClickListener(v->open());l.addView(audio);
        Button settings=new Button(this);settings.setText("Configurações de som");
        settings.setOnClickListener(v->{try{startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS));}catch(RuntimeException ignored){}});l.addView(settings);
        setContentView(l);l.setOnApplyWindowInsetsListener((view,i)->{android.graphics.Insets x=i.getInsets(WindowInsets.Type.systemBars());view.setPadding(x.left+p,x.top+p,x.right+p,x.bottom+p);return i;});l.requestApplyInsets();
    }
    @Override public void onWindowFocusChanged(boolean enabled){super.onWindowFocusChanged(enabled);if(enabled&&!tried){tried=true;open();}}
    void open(){
        try {
            if(android.os.Build.VERSION.SDK_INT>=34&&MediaRouter2.getInstance(this).showSystemOutputSwitcher())return;
        } catch(RuntimeException ignored){}
        Toast.makeText(this,"Se o player não aparecer aqui, use a Saída de mídia do painel da Samsung.",Toast.LENGTH_SHORT).show();
    }
}
