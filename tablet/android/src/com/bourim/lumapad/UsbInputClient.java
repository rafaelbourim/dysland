package com.bourim.lumapad;

import android.os.SystemClock;
import org.json.JSONObject;
import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.util.ArrayDeque;

final class UsbInputClient {
    interface Status { void changed(boolean connected); }
    static final class Event {
        JSONObject body; int x,y;
        Event(JSONObject body){this.body=body;}
        Event(int x,int y){this.x=x;this.y=y;}
    }
    private static final int MOVE_INTERVAL_MS=10;
    private static final byte[] PING="{\"type\":\"ping\"}\n".getBytes(StandardCharsets.US_ASCII);
    private final ArrayDeque<Event> queue=new ArrayDeque<>();
    private final Status status;
    private volatile boolean alive=true,ready;
    private volatile Socket socket;
    private final Thread worker;
    UsbInputClient(UsbInputOfferReceiver.Offer offer,Status status){
        this.status=status;
        worker=new Thread(()->run(offer),"dysland-usb-keyboard");worker.start();
    }
    private static int limit(int n){return Math.max(-512,Math.min(512,n));}
    synchronized void move(int x,int y){
        if(!alive||!ready||(x==0&&y==0))return;
        Event end=queue.peekLast();
        if(end!=null&&end.body==null){
            int nextX=limit(end.x+x),nextY=limit(end.y+y);
            x-=nextX-end.x;y-=nextY-end.y;end.x=nextX;end.y=nextY;
        }
        while((x!=0||y!=0)&&queue.size()<48){
            int a=limit(x),b=limit(y);
            queue.add(new Event(a,b));x-=a;y-=b;
        }
        notifyAll();
    }
    synchronized boolean send(String type,Object... fields){
        if(!alive||!ready)return false;
        if(queue.size()>=48){stop();return false;}
        queue.add(new Event(json(type,fields)));notifyAll();return true;
    }
    synchronized void stop(){
        alive=false;ready=false;queue.clear();notifyAll();
        // Close on a separate thread; no socket operation on Android's UI thread.
        final Socket s=socket;
        if(s!=null)new Thread(()->{try{s.close();}catch(IOException ignored){}},"dysland-usb-close").start();
    }
    synchronized void disconnect(){
        if(!alive||!ready){stop();return;}
        ready=false;queue.clear();queue.add(new Event(json("bye")));notifyAll();
    }
    private static JSONObject json(String type,Object... fields){
        JSONObject o=new JSONObject();
        try{o.put("type",type);for(int i=0;i<fields.length;i+=2)o.put((String)fields[i],fields[i+1]);}
        catch(org.json.JSONException e){throw new IllegalArgumentException(e);}
        return o;
    }
    static byte[] line(JSONObject o) throws IOException {
        byte[] b=(o.toString()+"\n").getBytes(StandardCharsets.UTF_8);
        if(b.length>4096)throw new IOException("Input record exceeds limit");
        return b;
    }
    static String readLine(InputStream i) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        for(int n=0;n<4096;n++){
            int c=i.read();if(c<0)throw new EOFException();
            if(c==10)return new String(b.toByteArray(),StandardCharsets.UTF_8);
            b.write(c);
        }
        throw new IOException("Input record exceeds limit");
    }
    private static final byte[] DX="{\"type\":\"move\",\"dx\":".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DY=",\"dy\":".getBytes(StandardCharsets.US_ASCII);
    private static void asciiInt(ByteArrayOutputStream b,int number){
        if(number<0){b.write('-');number=-number;}
        if(number>=100)b.write('0'+number/100);
        if(number>=10)b.write('0'+(number/10)%10);
        b.write('0'+number%10);
    }
    private static void writeMotion(ByteArrayOutputStream b,int x,int y){
        b.write(DX,0,DX.length);asciiInt(b,x);b.write(DY,0,DY.length);asciiInt(b,y);
        b.write('}');b.write(10);
    }
    private void run(UsbInputOfferReceiver.Offer offer){
        try{
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_MORE_FAVORABLE); }
            catch (RuntimeException ignored) {}
            if(!alive||SystemClock.elapsedRealtime()>=offer.expires)return;
            byte[] pin=new byte[32];
            for(int i=0;i<32;i++)pin[i]=(byte)Integer.parseInt(offer.pin.substring(i*2,i*2+2),16);
            X509TrustManager trust=new X509TrustManager(){
                public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
                public void checkClientTrusted(X509Certificate[] cert,String auth)throws CertificateException{throw new CertificateException();}
                public void checkServerTrusted(X509Certificate[] cert,String auth)throws CertificateException{
                    if(cert==null||cert.length<1)throw new CertificateException();
                    cert[0].checkValidity();
                    try{if(!MessageDigest.isEqual(pin,MessageDigest.getInstance("SHA-256").digest(cert[0].getEncoded())))throw new CertificateException();}
                    catch(NoSuchAlgorithmException e){throw new CertificateException(e);}
                }
            };
            SSLContext ssl=SSLContext.getInstance("TLS");ssl.init(null,new TrustManager[]{trust},null);
            try(Socket raw=new Socket()){
                socket=raw;if(!alive)return;
                raw.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),59714),4000);
                raw.setSoTimeout(5000);raw.setTcpNoDelay(true);
                try(SSLSocket tls=(SSLSocket)ssl.getSocketFactory().createSocket(raw,"127.0.0.1",59714,true)){
                    socket=tls;tls.setTcpNoDelay(true);tls.setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});
                    tls.startHandshake();if(!alive||SystemClock.elapsedRealtime()>=offer.expires)return;
                    InputStream in=tls.getInputStream();OutputStream out=tls.getOutputStream();
                    out.write(line(json("auth","v",1,"id",offer.id,"token",offer.token)));out.flush();
                    JSONObject reply=new JSONObject(readLine(in));
                    if(reply.optInt("v",-1)!=1||!Boolean.TRUE.equals(reply.opt("ok")))return;
                    synchronized(this){if(!alive)return;ready=true;}status.changed(true);
                    long nextMove=0;
                    Event[] batch=new Event[6];
                    ByteArrayOutputStream packet=new ByteArrayOutputStream(512);
                    while(alive){
                        int count=0;
                        synchronized(this){
                            if(queue.isEmpty())wait(1000);
                            if(!alive)break;
                            Event first=queue.peekFirst();
                            if(first!=null&&first.body==null&&queue.size()==1&&SystemClock.elapsedRealtime()<nextMove){
                                wait(Math.max(1,nextMove-SystemClock.elapsedRealtime()));continue;
                            }
                            while(count<batch.length&&!queue.isEmpty())batch[count++]=queue.removeFirst();
                        }
                        if(!alive)break;
                        packet.reset();boolean done=false,moved=false;
                        if(count==0)packet.write(PING);
                        for(int i=0;i<count;i++){
                            Event e=batch[i];batch[i]=null;
                            moved|=e.body==null;
                            if(e.body==null)writeMotion(packet,e.x,e.y);
                            else{packet.write(line(e.body));done|="bye".equals(e.body.optString("type"));}
                        }
                        if(!alive)break;
                        packet.writeTo(out);out.flush();
                        if(moved)nextMove=SystemClock.elapsedRealtime()+MOVE_INTERVAL_MS;
                        if(done)break;
                    }

                }
            }
        }catch(Exception ignored){
            // Never log the offer, its credentials or typed content.
        }finally{alive=false;ready=false;socket=null;status.changed(false);}
    }
}
