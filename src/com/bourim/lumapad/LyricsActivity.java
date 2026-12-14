package com.bourim.lumapad;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class LyricsActivity extends Activity {
  EditText title;
  TextView status;
  Button save;
  String data;
  @Override public void onCreate(Bundle b){
    super.onCreate(b);
    ScrollView scroll=new ScrollView(this);scroll.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets x=i.getInsets(WindowInsets.Type.systemBars());v.setPadding(x.left,x.top,x.right,x.bottom);return i;});
    LinearLayout root=new LinearLayout(this);root.setOrientation(1);int p=Math.round(20*getResources().getDisplayMetrics().density);root.setPadding(p,p,p,p);scroll.addView(root);
    TextView header=new TextView(this);header.setText("Letra sincronizada");header.setTextSize(26);root.addView(header);
    TextView intro=new TextView(this);intro.setText("Importe um arquivo .lrc que você tem direito de usar e informe o título como aparece na ilha. A letra fica só neste aparelho. O protótipo guarda uma faixa por vez.");root.addView(intro);
    title=new EditText(this);title.setHint("Título da faixa");title.setSingleLine(true);title.setText(getIntent().getStringExtra("track"));root.addView(title);
    Button choose=new Button(this);choose.setText("Escolher arquivo .lrc");root.addView(choose);
    choose.setOnClickListener(v->{try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),7);}catch(Exception e){msg("Não encontrei um seletor de arquivos.");}});
    status=new TextView(this);root.addView(status);
    save=new Button(this);save.setText("Salvar letra para esta faixa");save.setEnabled(false);root.addView(save);
    save.setOnClickListener(v->{String k=LyricsStore.normalize(title.getText().toString());if(k.isEmpty()){msg("Informe o título como aparece na ilha.");return;}android.content.SharedPreferences pref=getSharedPreferences("lyrics",0);pref.edit().putString("track",k).putString("data",data).putInt("revision",pref.getInt("revision",0)+1).apply();Toast.makeText(this,"Letra salva no aparelho.",Toast.LENGTH_SHORT).show();finish();});
    Button clear=new Button(this);clear.setText("Remover letra salva");root.addView(clear);clear.setOnClickListener(v->{getSharedPreferences("lyrics",0).edit().clear().apply();msg("Letra removida.");});
    setContentView(scroll);
  }
  void msg(String s){status.setText(s);}
  @Override protected void onActivityResult(int req,int res,Intent result){
    super.onActivityResult(req,res,result);if(req!=7||res!=RESULT_OK||result==null||result.getData()==null)return;
    save.setEnabled(false);data=null;
    try(InputStream in=getContentResolver().openInputStream(result.getData());ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
      if(in==null)throw new IOException(); byte[] b=new byte[4096];int n,total=0;
      while((n=in.read(b))!=-1){total+=n;if(total>65536)throw new IOException("Arquivo acima de 64 KB.");bytes.write(b,0,n);}
      String normalized=new String(bytes.toByteArray(),StandardCharsets.UTF_8).replace("\ufeff","");
      int count=LyricsStore.parse(normalized).size();
      if(count==0){msg("Nenhuma marca de tempo .lrc encontrada.");return;}
      data=normalized;msg(count+" marcações encontradas.");save.setEnabled(true);
    }catch(IOException|RuntimeException exception){msg("Não foi possível ler o arquivo .lrc (limite de 64 KB).");}
  }
}
