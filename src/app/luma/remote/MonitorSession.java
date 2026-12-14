package app.luma.remote;

import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.util.Objects;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** Dedicated LAN protocol; gateway mode does not silently downgrade to LAN. */
final class MonitorSession implements AutoCloseable {
    interface Receiver {
        boolean video(MonitorWire.Packet packet) throws IOException;
        default void heartbeat(){}
    }
    final String host, hostId, pin;
    final int port;
    private Socket socket;
    private boolean closed;
    private boolean started;
    private final BlockingQueue<byte[]> input=new ArrayBlockingQueue<>(32);
    private Thread writer;

    MonitorSession(String host,int port,String hostId,String pin) throws IOException {
        Transport.Pair check=new Transport.Pair(host,port,pin,"monitor-preview-validation");
        if(!hostId.matches("[a-f0-9]{32}"))throw new IOException("ID de Monitor inválido.");
        this.host=check.host;this.port=port;this.hostId=hostId;this.pin=check.pin;
    }

    private synchronized void track(Socket s) throws IOException {
        if(closed){s.close();throw new IOException("Monitor encerrado.");}
        socket=s;
    }

    /** User input only after first accepted video, never through a queue carried into another session. */
    synchronized boolean inputReady(){return started&&!closed;}

    synchronized boolean pointer(int phase,int x,int y,int wheel){
        if(closed||!started)return false;
        try {
            if(input.offer(MonitorWire.pointer(phase,x,y,wheel)))return true;
            // Drop a replaceable update, not an edge. Closing on a full queue
            // of button edges prevents a stale release from following later.
            if(phase==MonitorPointer.MOVE||phase==MonitorPointer.HOVER||phase==MonitorPointer.SCROLL)return true;
            close();
        }catch(IOException ignored){}
        return false;
    }

    synchronized void disarmPointer(){
        if(!inputReady())return;
        input.clear();
        // No old taps/scrolls after disarm; one in-flight message may finish
        // and is followed by the release barrier. On disconnect host must release.
        pointer(MonitorPointer.RELEASE,0,0,0);
    }

    private static void write(OutputStream out,byte[] packet)throws IOException{
        synchronized(out){out.write(packet);out.flush();}
    }

    private synchronized void beginInput(OutputStream out){
        if(closed||started)return;
        started=true;
        writer=new Thread(()->{
            try{
                for(;;)write(out,input.take());
            }catch(IOException failure){close();}
            catch(InterruptedException ignored){Thread.currentThread().interrupt();}
        },"luma-monitor-input");
        writer.setDaemon(true);
        writer.start();
    }

    @Override public synchronized void close(){
        if(closed)return;
        closed=true;started=false;
        input.clear();
        if(writer!=null)writer.interrupt();
        if(socket!=null)try{socket.close();}catch(IOException ignored){}
    }

    void run(Receiver receiver)throws IOException,GeneralSecurityException{
        Objects.requireNonNull(receiver);
        try(Socket raw=new Socket(Proxy.NO_PROXY)){
            track(raw);raw.connect(new InetSocketAddress(host,port),3500);
            raw.setTcpNoDelay(true);raw.setSoTimeout(3500);
            try(SSLSocket tls=(SSLSocket)new Transport(new Transport.Pair(host,port,pin,"monitor-preview-validation"))
                     .pinnedSocketFactory().createSocket(raw,host,port,true)){
                tls.setSoTimeout(4500);tls.startHandshake();
                // Explicit post-handshake verification also covers cached sessions.
                X509Certificate leaf=(X509Certificate)tls.getSession().getPeerCertificates()[0];
                leaf.checkValidity();
                byte[] actual=MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded());
                byte[] expected=new byte[32];
                for(int i=0;i<32;i++)expected[i]=(byte)Integer.parseInt(pin.substring(i*2,i*2+2),16);
                if(!MessageDigest.isEqual(actual,expected))throw new IOException("Certificado diferente do pareamento.");
                DataInputStream in=new DataInputStream(new BufferedInputStream(tls.getInputStream()));
                OutputStream out=tls.getOutputStream();
                MonitorWire.Hello hello=MonitorWire.parseHello(MonitorWire.read(in));
                if(!hostId.equals(hello.hostId)||hello.nonce!=null)throw new IOException("Identidade ou modo de Monitor incompatível.");
                write(out,MonitorWire.packet(MonitorWire.START,new byte[]{30,1,0}));
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(18), nextKey=0;
                boolean began=false;
                tls.setSoTimeout(9000);
                while(true){
                    MonitorWire.Packet p=MonitorWire.read(in);
                    long now=System.nanoTime();
                    if(!began&&now-deadline>=0)throw new IOException("O Monitor não iniciou o vídeo.");
                    switch(p.kind){
                        case MonitorWire.VIDEO:
                            if(receiver.video(p)){
                                if(!began)beginInput(out);
                                began=true;
                            }
                            else if(now>=nextKey){
                                write(out,MonitorWire.packet(MonitorWire.REQUEST_KEY,new byte[0]));
                                nextKey=now+TimeUnit.MILLISECONDS.toNanos(350);
                            }
                            break;
                        case MonitorWire.HEARTBEAT:receiver.heartbeat();break;
                        case MonitorWire.ERROR:throw new IOException("O PC encerrou o Monitor.");
                        default:throw new IOException("Resposta inesperada do Monitor.");
                    }
                }
            }
        }finally{close();}
    }
}
