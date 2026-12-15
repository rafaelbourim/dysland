package com.bourim.lumapad;

import android.content.Context;
import android.content.ContentResolver;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.*;
import java.net.URL;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

/** Fetches only player-provided content URIs or opted-in public Spotify cover URIs. */
final class CoverLoader implements AutoCloseable {
    interface Ready { void show(String key,Bitmap b); }
    final Context app; final Ready callback;
    final Handler main=new Handler(Looper.getMainLooper());
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    String requested; long lastAt; int generation; Future<?> task;
    CoverLoader(Context c,Ready r){app=c.getApplicationContext();callback=r;}
    static boolean internetAllowed(Context c){return c.getSharedPreferences("cover_privacy",0).getBoolean("spotify",false);}
    static void allowInternet(Context c,boolean yes){c.getSharedPreferences("cover_privacy",0).edit().putBoolean("spotify",yes).apply();}
    static boolean spotify(Uri u){
        if(u==null||!"https".equalsIgnoreCase(u.getScheme())||!"i.scdn.co".equalsIgnoreCase(u.getHost())||u.getUserInfo()!=null||
           (u.getPort()!=-1&&u.getPort()!=443)||u.getQuery()!=null||u.getFragment()!=null)return false;
        String p=u.getEncodedPath();return p!=null&&p.matches("/image/[A-Za-z0-9_-]{16,100}");
    }
    void request(String id,MediaMetadata m,boolean upgrade){
        if(id==null||id.isEmpty()||m==null)return;
        boolean net=internetAllowed(app);
        String[] keys={MediaMetadata.METADATA_KEY_ART_URI,MediaMetadata.METADATA_KEY_ALBUM_ART_URI,MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI};
        java.util.LinkedHashSet<Uri> urls=new java.util.LinkedHashSet<>();
        for(String k:keys) {String raw=m.getString(k);if(raw==null||raw.length()>800)continue;Uri u=Uri.parse(raw);
            if("content".equals(u.getScheme())&&u.getAuthority()!=null||net&&spotify(u))urls.add(u);}
        if(urls.isEmpty())return;
        String token=id+"/"+urls.toString();
        long now=SystemClock.elapsedRealtime();
        if(token.equals(requested)&&now-lastAt<300000)return;
        requested=token;lastAt=now;
        if(task!=null)task.cancel(true);
        int ticket=++generation;
        task=worker.submit(()->{
          Bitmap best=null;
          for(Uri u:urls){if(Thread.currentThread().isInterrupted())return;
            try{Bitmap b="content".equals(u.getScheme())?local(u):internetAllowed(app)?remote(u):null;
                if(area(b)>area(best))best=b;if(area(best)>=900L*900L)break;}catch(IOException|RuntimeException ignored){}
          }
          Bitmap finalArt=best;
          main.post(()->{ if(ticket==generation&&finalArt!=null)callback.show(id,finalArt); });
        });
    }
    static long area(Bitmap b){return b==null?0:(long)b.getWidth()*b.getHeight();}
    private Bitmap local(Uri u)throws IOException {
        ContentResolver cr=app.getContentResolver();
        try(android.content.res.AssetFileDescriptor d=cr.openTypedAssetFileDescriptor(u,"image/*",null)){
            if(d==null)return null;try(InputStream s=d.createInputStream()){return decode(s);}
        }catch(FileNotFoundException f){try(InputStream s=cr.openInputStream(u)){return s==null?null:decode(s);}}
    }
    private Bitmap remote(Uri u)throws IOException{
        if(!spotify(u))return null;
        HttpsURLConnection c=(HttpsURLConnection)new URL(u.toString()).openConnection();
        try{
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(3500);c.setReadTimeout(3500);
            if(c.getResponseCode()!=200)return null;
            String type=c.getContentType();if(type==null||!type.toLowerCase(java.util.Locale.ROOT).startsWith("image/"))return null;
            try(InputStream s=c.getInputStream()){return decode(s);}
        }finally{c.disconnect();}
    }
    private Bitmap decode(InputStream s)throws IOException{
        int max=6*1024*1024;ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int n;
        while((n=s.read(chunk))>=0){if(Thread.currentThread().isInterrupted()||out.size()+n>max)return null;out.write(chunk,0,n);}
        byte[] bytes=out.toByteArray();BitmapFactory.Options o=new BitmapFactory.Options();
        o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
        if(o.outWidth<=0||o.outHeight<=0||o.outWidth>12000||o.outHeight>12000)return null;
        o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1250)o.inSampleSize*=2;
        o.inJustDecodeBounds=false;o.inPreferredConfig=Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
    }
    void clear(){generation++;requested=null;if(task!=null)task.cancel(true);task=null;}
    @Override public void close(){clear();worker.shutdownNow();main.removeCallbacksAndMessages(null);}
}
