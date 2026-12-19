package com.bourim.lumapad;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;

public final class UsbFilesActivity extends Activity {
    private static final int PICK=133, SAVE=134;
    private TextView status;
    private ProgressBar progress;
    private Button send,receive,save,open;
    private volatile Socket socket;
    private volatile boolean ended;
    private boolean working;
    private static volatile String activeChip;
    static String compactLabel(){
        if(activeChip!=null)return activeChip;
        UsbFilesOfferReceiver.Offer pending=UsbFilesOfferReceiver.peek();
        return pending!=null?("send".equals(pending.direction)?"Arquivo do PC":"PC quer receber"):null;
    }
    private UsbFilesOfferReceiver.Offer selecting;
    private File verified;
    private String incoming;
    private Uri saved;
    private long repaint;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this); root.setOrientation(1);root.setPadding(24,24,24,24);
        status=new TextView(this);status.setText("Escolha Enviar ou Receber no PC. Depois confirme aqui.");root.addView(status);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);root.addView(progress);
        send=button(root,"Escolher arquivo para enviar",()->{
            selecting=offer("receive");if(selecting!=null)startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK);
        });
        receive=button(root,"Receber arquivo do PC",()->{UsbFilesOfferReceiver.Offer o=offer("send");if(o!=null)begin(o,null);});
        save=button(root,"Salvar arquivo recebido",()->{
            if(verified!=null)startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,incoming),SAVE);
        });save.setEnabled(false);
        open=button(root,"Abrir arquivo salvo",()->{
            if(saved==null)return;
            try{startActivity(new Intent(Intent.ACTION_VIEW).setData(saved).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
            catch(ActivityNotFoundException e){status.setText("O Android não encontrou um aplicativo para abrir esse arquivo.");}
        });open.setEnabled(false);
        button(root,"Cancelar / sair",()->finish());setContentView(root);
    }
    private Button button(LinearLayout box,String name,Runnable action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(name);b.setOnClickListener(v->action.run());box.addView(b);return b;
    }
    private UsbFilesOfferReceiver.Offer offer(String direction){
        UsbFilesOfferReceiver.Offer o=UsbFilesOfferReceiver.peek();
        if(o==null||!o.direction.equals(direction)){status.setText("Ainda não há uma oferta USB para esta direção.");return null;}
        return o;
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK){UsbFilesOfferReceiver.Offer o=selecting;selecting=null;if(o!=null&&result==RESULT_OK&&data!=null&&data.getData()!=null)begin(o,data.getData());}
        if(request==SAVE&&result==RESULT_OK&&data!=null&&data.getData()!=null&&verified!=null){
            final File staged=verified;final Uri destination=data.getData();
            save.setEnabled(false);
            new Thread(()->{
                try(InputStream in=new FileInputStream(staged);OutputStream out=getContentResolver().openOutputStream(destination,"w")){
                    if(out==null)throw new IOException();
                    byte[] buf=new byte[65536];for(int n;(n=in.read(buf))>0;)out.write(buf,0,n);
                }catch(Exception e){runOnUiThread(()->{status.setText("Não foi possível salvar. Você pode escolher outro local.");save.setEnabled(true);});return;}
                runOnUiThread(()->{saved=destination;activeChip=null;open.setEnabled(true);status.setText("Arquivo salvo.");});
            },"dysland-save-selected").start();
        }
    }
    private void begin(UsbFilesOfferReceiver.Offer o,Uri uri){
        if(working||verified!=null)return;
        if(UsbFilesOfferReceiver.claim(o)==null){status.setText("A oferta venceu. Abra de novo no PC.");return;}
        working=true;activeChip="Arquivos USB";send.setEnabled(false);receive.setEnabled(false);status.setText("Autenticando pelo cabo…");
        new Thread(()->transfer(o,uri),"dysland-file-usb").start();
    }
    private void transfer(UsbFilesOfferReceiver.Offer o,Uri uri){
        File stage=null;
        try(Socket raw=new Socket()){
            socket=raw;if(ended||SystemClock.elapsedRealtime()>=o.until)return;
            raw.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),59715),5000);
            raw.setSoTimeout(120000);raw.setTcpNoDelay(true);
            SSLContext ctx=SSLContext.getInstance("TLS");ctx.init(null,new TrustManager[]{pinned(o.pin)},null);
            try(SSLSocket secure=(SSLSocket)ctx.getSocketFactory().createSocket(raw,"127.0.0.1",59715,true)){
                socket=secure;secure.setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});secure.startHandshake();
                if(ended||SystemClock.elapsedRealtime()>=o.until)return;
                InputStream input=secure.getInputStream();OutputStream output=secure.getOutputStream();
                UsbFileWire.auth(input,output,o.id,o.code);
                if(uri!=null){
                    UsbFileWire.Offer info=selected(uri);
                    try(InputStream file=getContentResolver().openInputStream(uri)){
                        if(file==null)throw new IOException();
                        UsbFileWire.send(input,output,file,info,this::update);
                    }
                    runOnUiThread(()->status.setText("Arquivo enviado e verificado no PC."));
                }else{
                    UsbFileWire.Offer info=UsbFileWire.readOffer(input);
                    if(!approval(info)){UsbFileWire.respond(output,"reject");throw new IOException();}
                    stage=File.createTempFile("usb-received-",null,getCacheDir());
                    try(OutputStream out=new FileOutputStream(stage)){
                        UsbFileWire.respond(output,"accept");UsbFileWire.receive(input,out,info,this::update);
                    }
                    UsbFileWire.respond(output,"complete");
                    final File local=stage;stage=null;
                    runOnUiThread(()->{if(ended){local.delete();return;}verified=local;incoming=info.name;save.setEnabled(true);status.setText("Arquivo verificado. Escolha onde salvar.");});
                }
            }
        }catch(Exception ignored){if(!ended)runOnUiThread(()->status.setText("Transferência encerrada sem confirmação. Confira o cabo e tente novamente."));}
        finally{
            if(stage!=null)stage.delete();socket=null;
            runOnUiThread(()->{working=false;activeChip=ended||verified==null?null:"Arquivo verificado";send.setEnabled(verified==null);receive.setEnabled(verified==null);});
        }
    }
    private boolean approval(UsbFileWire.Offer info)throws InterruptedException{
        java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean ok=new java.util.concurrent.atomic.AtomicBoolean();
        runOnUiThread(()->{
            if(ended||isFinishing()||!hasWindowFocus()){done.countDown();return;}
            new AlertDialog.Builder(this).setTitle("Receber arquivo?")
                .setMessage(info.name+"\n"+info.size+" bytes")
                .setPositiveButton("Receber",(d,w)->{ok.set(true);done.countDown();})
                .setNegativeButton("Recusar",(d,w)->done.countDown())
                .setOnCancelListener(d->done.countDown()).show();
        });
        return done.await(65,java.util.concurrent.TimeUnit.SECONDS)&&ok.get()&&!ended;
    }
    private UsbFileWire.Offer selected(Uri uri)throws IOException{
        try(Cursor row=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(row==null||!row.moveToFirst()||row.isNull(1))throw new IOException();
            long n=row.getLong(1);if(n<0||n>UsbFileWire.LIMIT)throw new IOException();
            return new UsbFileWire.Offer(row.getString(0),(int)n);
        }
    }
    private void update(int done,int total){
        long now=SystemClock.elapsedRealtime();if(done!=total&&now<repaint)return;repaint=now+110;
        int percent=total==0?100:(int)(100L*done/total);
        runOnUiThread(()->{if(ended)return;activeChip="Arquivos USB  "+Math.min(99,percent)+"%";progress.setProgress(percent);status.setText("Transferindo: "+percent+"%");});
    }
    private static X509TrustManager pinned(String text){
        byte[] pin=new byte[32];for(int i=0;i<32;i++)pin[i]=(byte)Integer.parseInt(text.substring(2*i,2*i+2),16);
        return new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String t)throws CertificateException{throw new CertificateException();}
            public void checkServerTrusted(X509Certificate[] c,String t)throws CertificateException{
                if(c==null||c.length==0)throw new CertificateException();
                c[0].checkValidity();
                try{if(!MessageDigest.isEqual(pin,MessageDigest.getInstance("SHA-256").digest(c[0].getEncoded())))throw new CertificateException();}
                catch(NoSuchAlgorithmException e){throw new CertificateException(e);}
            }
        };
    }
    @Override protected void onDestroy(){
        ended=true;activeChip=null;Socket s=socket;if(s!=null)new Thread(()->{try{s.close();}catch(IOException ignored){}}).start();
        if(verified!=null)verified.delete();
        super.onDestroy();
    }
}
