package com.bourim.lumapad;
import java.net.*;
import java.io.*;
import android.os.*;
final class ReverseMonitorLauncher {
    private static final java.util.concurrent.atomic.AtomicBoolean pending=new java.util.concurrent.atomic.AtomicBoolean();
    static boolean start(java.util.function.Consumer<Boolean> callback){
        if(ReverseMonitorProvision.TOKEN.isEmpty() || !pending.compareAndSet(false,true))return false;
        new Thread(()->{
            boolean success=false;
            HttpURLConnection connection=null;
            try{
                URL endpoint=new URL("http://127.0.0.1:39083/"+ReverseMonitorProvision.TOKEN+"/island-start");
                connection=(HttpURLConnection) endpoint.openConnection(Proxy.NO_PROXY);
                connection.setRequestMethod("POST");
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(1800);
                connection.setReadTimeout(4200);
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(2);
                connection.setRequestProperty("Content-Type","application/json");
                connection.setRequestProperty("X-Dysland-USB","1");
                try(OutputStream body=connection.getOutputStream()){body.write(new byte[]{123,125});}
                int result=connection.getResponseCode();
                success=result>=200&&result<300;
            }catch(Exception ignored){
                // Never log the provisioned URL.
            }finally{
                if(connection!=null)connection.disconnect();
                pending.set(false);
                final boolean delivered=success;
                new Handler(Looper.getMainLooper()).post(()->callback.accept(delivered));
            }
        },"dysland-reverse-monitor").start();
        return true;
    }
}