package com.bourim.lumapad;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/** Holds one explicitly shared image in memory; sends nothing from the Activity. */
public final class SharePrintActivity extends Activity {
    static final String OPEN_FILES="com.bourim.lumapad.internal.SHARED_PRINT_READY";
    private static final int MAX=12*1024*1024;
    private static final long LIFETIME=3*60*1000L;
    private static final AtomicBoolean reading=new AtomicBoolean();
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static Print pending;
    private static final Runnable expire=()->pending=null;

    static final class Print {
        final byte[] bytes;
        final String filename;
        final long until=SystemClock.elapsedRealtime()+LIFETIME;
        Print(byte[] bytes,String mime){
            this.bytes=bytes;
            String ext="image/png".equals(mime)?"png":"image/jpeg".equals(mime)?"jpg":"webp";
            String stamp=new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",java.util.Locale.ROOT).format(new java.util.Date());
            filename="Dysland-print-"+stamp+"."+ext;
        }
    }
    static Print peek(){
        if(pending!=null&&SystemClock.elapsedRealtime()>=pending.until)clear(pending);
        return pending;
    }
    static void clear(Print item){if(pending==item){pending=null;main.removeCallbacks(expire);}}

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null || !Intent.ACTION_SEND.equals(getIntent().getAction())){finish();return;}
        if(!IslandStartup.canRestore(this)){toast("Ative a ilha do Dysland antes de compartilhar.");finish();return;}
        final String mime=getIntent().getType();
        final Uri uri;
        try{
            if(android.os.Build.VERSION.SDK_INT>=33)uri=getIntent().getParcelableExtra(Intent.EXTRA_STREAM,Uri.class);
            else uri=getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
        }catch(RuntimeException bad){toast("Imagem indisponível.");finish();return;}
        if(uri==null||!"content".equals(uri.getScheme())||
            !("image/png".equals(mime)||"image/jpeg".equals(mime)||"image/webp".equals(mime))){
            toast("Compartilhe uma imagem PNG, JPEG ou WebP.");finish();return;
        }
        if(!reading.compareAndSet(false,true)){toast("Já estou preparando outra imagem.");finish();return;}
        new Thread(()->{
            Print ready=null;
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException();
                ByteArrayOutputStream buffer=new ByteArrayOutputStream();
                byte[] block=new byte[65536];
                for(int count;(count=in.read(block))!=-1;){
                    if(count==0||buffer.size()+count>MAX)throw new IOException();
                    buffer.write(block,0,count);
                }
                byte[] data=buffer.toByteArray();
                if(matches(data,mime))ready=new Print(data,mime);
            }catch(IOException|RuntimeException ignored){}
            Print result=ready;
            main.post(()->{
                reading.set(false);
                if(isFinishing()||isDestroyed())return;
                if(result==null){toast("Não deu pra preparar a imagem. O limite é 12 MB.");finish();return;}
                main.removeCallbacks(expire);
                pending=result;
                main.postDelayed(expire,LIFETIME);
                try{
                    startForegroundService(new Intent(this,IslandService.class).setAction(OPEN_FILES));
                }catch(RuntimeException noStart){toast("Abra Arquivos na ilha para enviar.");}
                finish();
            });
        },"dysland-share-print").start();
    }
    static boolean matches(byte[] b,String mime){
        if("image/png".equals(mime))return b.length>=8&&(b[0]&255)==137&&b[1]==80&&b[2]==78&&b[3]==71&&b[4]==13&&b[5]==10&&b[6]==26&&b[7]==10;
        if("image/jpeg".equals(mime))return b.length>=3&&(b[0]&255)==255&&(b[1]&255)==216&&(b[2]&255)==255;
        return "image/webp".equals(mime)&&b.length>=12&&b[0]=='R'&&b[1]=='I'&&b[2]=='F'&&b[3]=='F'&&b[8]=='W'&&b[9]=='E'&&b[10]=='B'&&b[11]=='P';
    }
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
}
