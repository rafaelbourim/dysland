package com.bourim.lumapad;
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

final class UsbInboxPanel extends LinearLayout {
    private final Context app;
    private final Runnable changed;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final TextView status,offerLabel,printLabel;
    private final ProgressBar progress;
    private final Button send,receive,reject,save,open,copy,cancel,sendPrint,discardPrint;
    private volatile Socket socket;
    private volatile boolean ended;
    private boolean working,saving,picking;
    private File verified;
    private String incoming;
    private Uri saved;
    private int savedGrant;
    private long repaint;
    private static String activeChip;
    private java.util.concurrent.CountDownLatch approvalWait;
    private boolean accepted;
    private final Runnable tick=new Runnable(){
        public void run(){if(isAttachedToWindow()){if(isShown())refresh();postDelayed(this,700);}}
    };
    static String compactLabel(){
        if(activeChip!=null)return activeChip;
        if(SharePrintActivity.peek()!=null)return "Print pronto para enviar";
        UsbFilesOfferReceiver.Offer o=UsbFilesOfferReceiver.peek();
        return o==null?null:"send".equals(o.direction)?"Arquivo do PC":"PC quer receber";
    }
    UsbInboxPanel(Context context,Runnable back,Runnable changed){
        super(context);app=context;this.changed=changed;
        setOrientation(VERTICAL);setPadding(dp(6),dp(4),dp(6),dp(8));
        button("‹  Arquivos USB",back);
        status=new TextView(context);status.setTextSize(13);status.setVisibility(GONE);
        addView(status);
        offerLabel=new TextView(context);offerLabel.setTextSize(13);addView(offerLabel);
        progress=new ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);addView(progress,new LayoutParams(-1,dp(9)));
        printLabel=new TextView(context);printLabel.setTextSize(13);addView(printLabel);
        sendPrint=button("Enviar print ao PC",this::sendPrint);
        discardPrint=button("Descartar print",()->{
            SharePrintActivity.clear(SharePrintActivity.peek());refresh();if(changed!=null)changed.run();
        });
        send=button("Escolher arquivo",this::choose);
        receive=button("Receber do PC",()->{
            if(approvalWait!=null){accepted=true;approvalWait.countDown();refresh();return;}
            UsbFilesOfferReceiver.Offer o=offer("send");
            if(o!=null)begin(o,null,0,null,null);
        });
        reject=button("Recusar",()->{if(approvalWait!=null){accepted=false;approvalWait.countDown();}});
        save=button("Salvar arquivo",this::save);
        open=button("Abrir arquivo salvo",()->{
            if(saved==null)return;
            try{app.startActivity(new Intent(Intent.ACTION_VIEW).setData(saved)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_GRANT_READ_URI_PERMISSION));}
            catch(RuntimeException e){message("O Android não encontrou um app para abrir esse arquivo.");}
        });
        copy=button("Copiar texto recebido",this::copyText);
        cancel=button("Cancelar transferência",this::cancel);
        applyPalette(false);refresh();
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private Button button(String label,Runnable action){
        Button b=new Button(app);b.setText(label);b.setTextSize(13);b.setAllCaps(false);
        b.setMinHeight(0);b.setMinimumHeight(0);b.setOnClickListener(v->action.run());
        b.setMinWidth(0);b.setMinimumWidth(0);
        b.setPadding(dp(14),0,dp(14),0);
        LayoutParams buttonBounds=new LayoutParams(LayoutParams.WRAP_CONTENT,dp(43));
        buttonBounds.gravity=android.view.Gravity.START;
        addView(b,buttonBounds);return b;
    }
    void reload(){refresh();}
    void applyPalette(boolean light){
        status.setTextColor(light?IslandTheme.INK:0xffedf4ff);
        offerLabel.setTextColor(light?IslandTheme.DARK_SECONDARY:0xffb2c7d5);
        printLabel.setTextColor(light?IslandTheme.DARK_SECONDARY:0xffb2c7d5);
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();ended=false;post(tick);}
    @Override protected void onDetachedFromWindow(){
        ended=true;removeCallbacks(tick);UsbInboxPicker.cancel();cancel();
        if(!saving&&verified!=null){verified.delete();verified=null;}
        release(saved,savedGrant);savedGrant=0;saved=null;activeChip=null;
        super.onDetachedFromWindow();
    }
    private void headline(String value){if(android.text.TextUtils.equals(activeChip,value))return;activeChip=value;if(!ended&&changed!=null)main.post(changed);}
    private void message(String value){if(!ended){status.setText(value);refresh();}}
    private void refresh(){
        UsbFilesOfferReceiver.Offer o=UsbFilesOfferReceiver.peek();
        boolean free=!working&&!saving&&!picking;
        boolean printReady=free&&SharePrintActivity.peek()!=null;
        boolean pcReady=o!=null&&"receive".equals(o.direction);
        status.setVisibility(status.length()==0?GONE:VISIBLE);
        printLabel.setVisibility(printReady&&!pcReady?VISIBLE:GONE);
        if(printReady&&!pcReady)printLabel.setText("Aguardando o PC");
        sendPrint.setVisibility(printReady?VISIBLE:GONE);
        sendPrint.setEnabled(pcReady);
        discardPrint.setVisibility(printReady?VISIBLE:GONE);
        offerLabel.setVisibility(approvalWait==null?GONE:VISIBLE);
        send.setVisibility(free&&!printReady&&pcReady?VISIBLE:GONE);
        receive.setText(approvalWait!=null?"Aceitar arquivo":"Receber do PC");
        receive.setVisibility(approvalWait!=null||free&&o!=null&&"send".equals(o.direction)?VISIBLE:GONE);
        reject.setVisibility(approvalWait!=null?VISIBLE:GONE);
        save.setVisibility(free&&verified!=null?VISIBLE:GONE);
        copy.setVisibility(free&&verified!=null&&"Dysland-texto.txt".equals(incoming)&&verified.length()<=65536?VISIBLE:GONE);
        open.setVisibility(free&&saved!=null?VISIBLE:GONE);
        cancel.setVisibility(working?VISIBLE:GONE);
        progress.setVisibility(working&&approvalWait==null?VISIBLE:GONE);
    }
    private UsbFilesOfferReceiver.Offer offer(String direction){
        UsbFilesOfferReceiver.Offer o=UsbFilesOfferReceiver.peek();
        if(o==null||!direction.equals(o.direction)){message("Não há oferta USB. Abra o fluxo no PC primeiro.");return null;}
        return o;
    }
    private void sendPrint(){
        SharePrintActivity.Print item=SharePrintActivity.peek();
        if(item!=null&&sendBytes(item.filename,item.bytes)){
            SharePrintActivity.clear(item);
            refresh();
        }
    }
    private void choose(){
        UsbFilesOfferReceiver.Offer o=offer("receive");if(o==null||working||picking||saving)return;
        picking=UsbInboxPicker.open(app,new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),(uri,grant)->{
            picking=false;
            if(uri!=null&&!ended){if(!begin(o,uri,grant,null,null))release(uri,grant);}
            else release(uri,grant);
            refresh();
        });
        if(!picking)message("Não foi possível abrir o seletor de arquivos.");
        refresh();
    }
    boolean sendBytes(String filename,byte[] bytes){
        if(bytes==null||bytes.length>UsbFileWire.LIMIT||ended||!isAttachedToWindow())return false;
        UsbFilesOfferReceiver.Offer o=offer("receive");
        return o!=null&&begin(o,null,0,filename,bytes.clone());
    }
    private void save(){
        if(verified==null||working||picking||saving)return;
        final File file=verified;
        picking=UsbInboxPicker.open(app,new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime(incoming)).putExtra(Intent.EXTRA_TITLE,incoming),(where,grant)->{
            picking=false;
            if(where==null||ended){release(where,grant);refresh();return;}
            saving=true;message("Salvando arquivo…");
            new Thread(()->{
                boolean ok=false;
                try(InputStream in=new FileInputStream(file);OutputStream out=app.getContentResolver().openOutputStream(where,"w")){
                    if(out==null)throw new IOException();
                    byte[] buf=new byte[65536];for(int n;(n=in.read(buf))>0;)out.write(buf,0,n);
                    out.flush();ok=true;
                }catch(IOException|RuntimeException ignored){}
                final boolean copied=ok;
                main.post(()->{
                    saving=false;
                    if(ended){file.delete();release(where,grant);return;}
                    if(!copied){release(where,grant);message("Não foi possível salvar. Escolha outro local.");return;}
                    release(saved,savedGrant);saved=where;savedGrant=grant;headline(null);message("Arquivo salvo.");
                });
            },"dysland-save").start();
        });
        if(!picking)message("Não foi possível abrir o seletor de local.");
        refresh();
    }
    private static String mime(String name){
        int at=name==null?-1:name.lastIndexOf('.');
        if(at>=0){
           String value=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(at+1).toLowerCase(java.util.Locale.ROOT));
           if(value!=null)return value;
        }
        return "application/octet-stream";
    }
    private void copyText(){
        if(verified==null||!"Dysland-texto.txt".equals(incoming)||verified.length()>65536)return;
        final File file=verified;
        new Thread(()->{
            try {
                byte[] data=java.nio.file.Files.readAllBytes(file.toPath());
                if(data.length>65536)throw new IOException();
                String text=java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();
                main.post(()->{
                    if(ended||file!=verified)return;
                    ClipboardManager clipboard=app.getSystemService(ClipboardManager.class);
                    if(clipboard==null){message("Área de transferência indisponível.");return;}
                    clipboard.setPrimaryClip(ClipData.newPlainText("Texto do Dysland",text));headline(null);message("Texto copiado.");
                });
            }catch(IOException e){main.post(()->message("Não foi possível ler o texto recebido."));}
        },"dysland-copy-selected").start();
    }
    private void release(Uri uri,int grant){
        if(uri!=null&&grant!=0)try{app.getContentResolver().releasePersistableUriPermission(uri,grant);}catch(SecurityException ignored){}
    }
    private volatile boolean cancelled;
    private void cancel(){
        cancelled=true;
        if(approvalWait!=null){accepted=false;approvalWait.countDown();}
        Socket s=socket;
        if(s!=null)new Thread(()->{try{s.close();}catch(IOException ignored){}},"dysland-cancel").start();
        if(working)message("Encerrando transferência…");
    }
    private boolean begin(UsbFilesOfferReceiver.Offer o,Uri uri,int grant,String instantName,byte[] bytes){
        if(working||saving||picking||ended)return false;
        if(UsbFilesOfferReceiver.claim(o)==null){message("A oferta venceu. Abra de novo no PC.");return false;}
        if(verified!=null){verified.delete();verified=null;}
        release(saved,savedGrant);saved=null;savedGrant=0;
        working=true;cancelled=false;repaint=0;progress.setProgress(0);headline("Arquivos USB");message("Autenticando pelo cabo.");
        new Thread(()->transfer(o,uri,grant,instantName,bytes),"dysland-file-usb").start();
        return true;
    }

    private void transfer(UsbFilesOfferReceiver.Offer o,Uri uri,int grant,String instantName,byte[] bytes){
        File stage=null;
        try(Socket raw=new Socket()){
            socket=raw;if(ended||cancelled||SystemClock.elapsedRealtime()>=o.until)return;
            raw.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),59715),5000);
            raw.setSoTimeout(120000);raw.setTcpNoDelay(true);
            SSLContext ctx=SSLContext.getInstance("TLS");ctx.init(null,new TrustManager[]{pinned(o.pin)},null);
            try(SSLSocket secure=(SSLSocket)ctx.getSocketFactory().createSocket(raw,"127.0.0.1",59715,true)){
                socket=secure;secure.setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});secure.startHandshake();
                if(ended||cancelled||SystemClock.elapsedRealtime()>=o.until)return;
                InputStream input=secure.getInputStream();OutputStream output=secure.getOutputStream();
                UsbFileWire.auth(input,output,o.id,o.code);
                if(uri!=null||bytes!=null){
                    UsbFileWire.Offer info=bytes==null?selected(uri):new UsbFileWire.Offer(instantName,bytes.length);
                    try(InputStream file=bytes==null?app.getContentResolver().openInputStream(uri):new ByteArrayInputStream(bytes)){
                        if(file==null)throw new IOException();
                        UsbFileWire.send(input,output,file,info,this::update);
                    }
                    main.post(()->status.setText("Arquivo enviado e verificado no PC."));
                }else{
                    UsbFileWire.Offer info=UsbFileWire.readOffer(input);
                    if(!approval(info)){UsbFileWire.respond(output,"reject");throw new IOException();}
                    stage=File.createTempFile("usb-received-",null,app.getCacheDir());
                    try(OutputStream out=new FileOutputStream(stage)){
                        UsbFileWire.respond(output,"accept");UsbFileWire.receive(input,out,info,this::update);
                    }
                    UsbFileWire.respond(output,"complete");
                    final File local=stage;stage=null;
                    main.post(()->{if(ended||cancelled){local.delete();return;}verified=local;incoming=info.name;message("Arquivo verificado. Escolha onde salvar.");});
                }
            }
        }catch(Exception ignored){if(!ended)main.post(()->status.setText("Transferência encerrada sem confirmação. Confira o cabo e tente novamente."));}
        finally{
            if(stage!=null)stage.delete();socket=null;release(uri,grant);
            main.post(()->{working=false;headline(ended||verified==null?null:"Arquivo verificado");if(cancelled)message("Transferência cancelada.");else refresh();});
        }
    }
    private boolean approval(UsbFileWire.Offer info)throws InterruptedException{
        java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        main.post(()->{
            if(ended||cancelled){done.countDown();return;}
            approvalWait=done;accepted=false;offerLabel.setText(info.name+" · "+info.size+" bytes");
            headline("Arquivo do PC");message("Aceitar arquivo recebido do PC?");
        });
        boolean yes=done.await(65,java.util.concurrent.TimeUnit.SECONDS)&&accepted&&!ended&&!cancelled;
        main.post(()->{if(approvalWait==done){approvalWait=null;refresh();}});
        return yes;
    }

    private UsbFileWire.Offer selected(Uri uri)throws IOException{
        try(Cursor row=app.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(row==null||!row.moveToFirst()||row.isNull(1))throw new IOException();
            long n=row.getLong(1);if(n<0||n>UsbFileWire.LIMIT)throw new IOException();
            return new UsbFileWire.Offer(row.getString(0),(int)n);
        }
    }
    private void update(int done,int total){
        long now=SystemClock.elapsedRealtime();if(done!=total&&now<repaint)return;repaint=now+110;
        int percent=total==0?100:(int)(100L*done/total);
        main.post(()->{if(ended||cancelled)return;headline("Arquivos USB  "+Math.min(99,percent)+"%");progress.setProgress(percent);status.setText("Transferindo: "+percent+"%");});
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
}