package app.luma.remote;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.Locale;

public final class MonitorActivity extends Activity implements SurfaceHolder.Callback {
    private EditText host,port,id,pin,usbCode;
    private TextView status;
    private Button button, forget;
    private boolean pairedOnOpen, attemptedAutomatic, offeredUsb;
    private long usbWaitUntil;
    private final android.os.Handler usbHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable usbStep=this::waitForUsb;
    private void islandMonitorPhase(String phase){
        com.bourim.lumapad.ConnectionIslandStatus.monitor(this,phase,()->button.performClick());
    }
    private Switch pointerSwitch,zoomSwitch;
    private LinearLayout zoomControls;
    private Button zoomOut,zoomFit,zoomIn;
    private final MonitorZoom zoom=new MonitorZoom();
    private boolean localZoom, videoReady;
    private int zoomFirst=-1, zoomSecond=-1;
    private float dragX,dragY;
    private double zoomDistance;
    private MonitorZoom.Anchor zoomAnchor;
    private MonitorPointer pointer;
    private int finger1=-1,finger2=-1;
    private boolean writable;
    private long touchStart;
    private double pinchDist;
    private boolean pinching, scrolling;
    private FrameLayout stage;
    private SurfaceView screen;
    private MonitorSession session;
    private int epoch,w=4,h=3;
    private final Runnable hideUsbControls=()->{if(offeredUsb&&videoReady&&button!=null)button.setVisibility(View.GONE);};
    private final Runnable publishUsbAxis=()->{
        if(!offeredUsb||stage==null)return;
        MonitorSession stream=this.live!=null?this.live:session;
        if(stream!=null)publishConfiguredAxis(stream);
    };
    private void publishConfiguredAxis(MonitorSession stream){
        int axis=getResources().getConfiguration().orientation;
        if(axis==android.content.res.Configuration.ORIENTATION_PORTRAIT) stream.setUsbAxis(true);
        else if(axis==android.content.res.Configuration.ORIENTATION_LANDSCAPE) stream.setUsbAxis(false);
    }
    private void scheduleUsbAxis(){
        if(!offeredUsb)return;
        usbHandler.removeCallbacks(publishUsbAxis);
        usbHandler.postDelayed(publishUsbAxis,550);
    }

    private void immersiveUsb(){
        getWindow().setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams attrs=getWindow().getAttributes();
        attrs.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setAttributes(attrs);
        WindowInsetsController controller=getWindow().getInsetsController();
        if(controller!=null){
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsets.Type.systemBars());
        }
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused&&offeredUsb)immersiveUsb();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        if(offeredUsb){immersiveUsb();scheduleUsbAxis();}
    }
    private void showUsbControls(){
        if(!videoReady)return;
        if(button.getVisibility()==View.VISIBLE){hideUsbControls.run();return;}
        button.setVisibility(View.VISIBLE);
        usbHandler.removeCallbacks(hideUsbControls);
        if(!((android.view.accessibility.AccessibilityManager)getSystemService(ACCESSIBILITY_SERVICE)).isTouchExplorationEnabled())
            usbHandler.postDelayed(hideUsbControls,4000);
    }

    private void showUsbShell(){
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);
        ((android.view.ViewGroup)stage.getParent()).removeView(stage);
        ((android.view.ViewGroup)status.getParent()).removeView(status);
        ((android.view.ViewGroup)button.getParent()).removeView(button);
        root.addView(stage,new FrameLayout.LayoutParams(-1,-1));
        root.addView(status,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        status.setGravity(Gravity.CENTER);status.setPadding(dp(20),dp(12),dp(20),dp(12));
        FrameLayout.LayoutParams ctl=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END);
        ctl.setMargins(dp(12),dp(16),dp(16),dp(12));
        root.addView(button,ctl);
        android.graphics.drawable.GradientDrawable pill=new android.graphics.drawable.GradientDrawable();
        pill.setColor(Color.argb(218,24,24,29));pill.setCornerRadius(dp(24));
        button.setBackground(pill);button.setTextColor(Color.WHITE);button.setAllCaps(false);
        button.setPadding(dp(18),0,dp(18),0);button.setMinimumHeight(dp(48));
        stage.setOnTouchListener(null);stage.setOnClickListener(v->showUsbControls());
        stage.setContentDescription("Toque para exibir o controle de desconexão");
        setContentView(root);
        immersiveUsb();
    }
    private boolean active;
    private LinearLayout form;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        LinearLayout shell=new LinearLayout(this);shell.setOrientation(1);shell.setPadding(dp(20),dp(24),dp(20),dp(12));
        shell.setBackgroundColor(Color.BLACK);
        shell.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(dp(20)+bars.left,dp(24)+bars.top,dp(20)+bars.right,dp(12)+bars.bottom);
            return insets;
        });
        TextView title=new TextView(this);title.setText("Monitor do Dysland");title.setTextSize(23);title.setTextColor(Color.WHITE);
        shell.addView(title);
        status=new TextView(this);status.setTextColor(Color.rgb(164,199,231));status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText("Use os dados exibidos pelo Monitor do Dysland no PC. Para USB, use 127.0.0.1 e o código temporário.");shell.addView(status);
        ScrollView scroll=new ScrollView(this);form=new LinearLayout(this);form.setOrientation(1);scroll.addView(form);
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        host=field("Endereço do PC",false);port=field("Porta do Monitor",true);
        id=field("ID do host do Luma",false);pin=field("Impressão digital do certificado (SHA-256)",false);
                usbCode=field("Código USB temporário (se fornecido no PC)",false);
        usbCode.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        android.content.SharedPreferences pair=getSharedPreferences("monitor_pair_v1",MODE_PRIVATE);
        pairedOnOpen=pair.getBoolean("verified",false);
        port.setText(pair.getString("port","43971"));
        if(pairedOnOpen){host.setText(pair.getString("host",""));id.setText(pair.getString("id",""));pin.setText(pair.getString("fingerprint",""));}
        String inline=getIntent().getStringExtra("inline_host");
        if(inline!=null){host.setText(inline);port.setText(getIntent().getStringExtra("inline_port"));
          id.setText(getIntent().getStringExtra("inline_id"));pin.setText(getIntent().getStringExtra("inline_fingerprint"));}
        offeredUsb=getIntent().hasExtra("island_usb_gesture_at") || (saved!=null && saved.getBoolean("usbViewer",false));
        if(offeredUsb){
            long tap=getIntent().getLongExtra("island_usb_gesture_at",-1);
            getIntent().removeExtra("island_usb_gesture_at");
            long now=android.os.SystemClock.elapsedRealtime();
            if(saved==null && tap>=0 && now>=tap && now-tap<=2000) usbWaitUntil=tap+18_000;
            scroll.setVisibility(View.GONE);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            status.setText(usbWaitUntil>now?"Aguardando o PC…":"Volte à Ilha e toque em Monitor novamente.");
        }
        forget=new Button(this);forget.setText("Esquecer PC pareado");forget.setVisibility(pairedOnOpen&&!offeredUsb?View.VISIBLE:View.GONE);
        forget.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setTitle("Esquecer este PC?").setNegativeButton("Cancelar",null).setPositiveButton("Esquecer",(d,b)->{
            pair.edit().clear().apply();pairedOnOpen=false;host.setText("");id.setText("");pin.setText("");port.setText("43971");forget.setVisibility(View.GONE);
            status.setText("Primeiro pareamento: use os dados do serviço de Monitor do PC.");
        }).show());
        form.addView(forget);
        stage=new FrameLayout(this);stage.setBackgroundColor(Color.BLACK);shell.addView(stage,new LinearLayout.LayoutParams(-1,0,1));stage.setVisibility(View.GONE);
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());
        stage.setOnTouchListener((v,event)->localZoom&&touchZoom(event));
        button=new Button(this);button.setText(offeredUsb?"Voltar à Ilha":"Conectar");
        button.setOnClickListener(v->{
            if(offeredUsb){usbWaitUntil=0;usbHandler.removeCallbacks(usbStep);if(active||session!=null)stop("Monitor desconectado.");finish();return;}
            if(active){stop("Monitor encerrado.");return;}start();
        });
        pointerSwitch=new Switch(this);
        pointerSwitch.setText("Ativar toque no PC");
        pointerSwitch.setTextColor(Color.WHITE);
        pointerSwitch.setVisibility(View.GONE);
        pointerSwitch.setOnCheckedChangeListener((v,value)->{
            if(!value){
                boolean previouslyWritable=writable;
                writable=false;
                abortTouches();
                if(previouslyWritable&&live!=null)live.disarmPointer();
            }else {
                // Remote coordinates are only enabled on the untransformed fitted image.
                if(zoomSwitch.isChecked())zoomSwitch.setChecked(false);
                writable=videoReady;
            }
        });
        shell.addView(pointerSwitch);
        zoomSwitch=new Switch(this);zoomSwitch.setText("Zoom local (sem controlar o PC)");
        zoomSwitch.setTextColor(Color.WHITE);zoomSwitch.setVisibility(View.GONE);
        zoomControls=new LinearLayout(this);
        zoomOut=zoomButton("−","Diminuir zoom",()->applyZoom(zoom.step(1/1.35)));
        zoomFit=zoomButton("Ajustar","Voltar à imagem inteira",()->applyZoom(zoom.reset()));
        zoomIn=zoomButton("+","Aumentar zoom",()->applyZoom(zoom.step(1.35)));
        zoomSwitch.setOnCheckedChangeListener((v,value)->{
            if(value)pointerSwitch.setChecked(false);
            localZoom=value&&videoReady;
            resetZoomGesture();
            zoomControls.setVisibility(localZoom?View.VISIBLE:View.GONE);
            applyZoom(zoom.reset());
            if(videoReady)status.setText(localZoom?"Zoom só no tablet · use pinça ou os botões":"Tela do PC · toque desligado até você ativar");
        });
        zoomControls.setVisibility(View.GONE);
        shell.addView(zoomSwitch);shell.addView(zoomControls);
        shell.addView(button);if(offeredUsb)showUsbShell();else {setContentView(shell);shell.requestApplyInsets();}
        pointer=new MonitorPointer((phase,x,y,wheel)->{
            MonitorSession stream=live;
            return writable&&stream!=null&&stream.pointer(phase,x,y,wheel);
        },ViewConfiguration.get(this).getScaledTouchSlop());
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putBoolean("usbViewer",offeredUsb);
    }
    @Override public void onPostResume(){
        super.onPostResume();
        if(offeredUsb){
            if(usbWaitUntil>0 && !attemptedAutomatic && !active){
                attemptedAutomatic=true;
                islandMonitorPhase("Aguardando PC");
                usbHandler.post(usbStep);
            }
            return;
        }
        boolean inline=getIntent().hasExtra("inline_host");
        if(!offeredUsb&&(pairedOnOpen||inline)&&!attemptedAutomatic&&!active){
            attemptedAutomatic=true;
            button.post(()->{if(!isFinishing()&&!active){status.setText("Conectando ao Monitor do Luma…");start();}});
        }
    }
    private EditText field(String hint,boolean numeric){
        EditText e=new EditText(this);e.setHint(hint);e.setContentDescription(hint);e.setSingleLine();e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.LTGRAY);e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setInputType(numeric?2:android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        form.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;
    }
    private void waitForUsb(){
        if(!offeredUsb || isFinishing() || active || usbWaitUntil==0)return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(now>=usbWaitUntil){stop("O PC não respondeu. Confira o cabo e tente de novo pela Ilha.");return;}
        android.content.Intent offer=com.bourim.lumapad.UsbMonitorOfferReceiver.take(this);
        if(offer==null){usbHandler.postDelayed(usbStep,300);return;}
        String host=offer.getStringExtra("inline_host"), p=offer.getStringExtra("inline_port"), id=offer.getStringExtra("inline_id");
        String pin=offer.getStringExtra("inline_fingerprint"), code=offer.getStringExtra("inline_usb_code");
        long expiry=offer.getLongExtra("inline_usb_accepted_until",0L);
        offer.removeExtra("inline_usb_code");
        if("127.0.0.1".equals(host) && p!=null && p.matches("[0-9]{5}") && id!=null && id.matches("[a-f0-9]{32}")
                && pin!=null && pin.matches("[a-f0-9]{64}") && code!=null && code.matches("[a-f0-9]{64}") && expiry>now && expiry-now<=90_000L) {
            int port=Integer.parseInt(p);
            if(port>=49152&&port<=65535) try { session=new MonitorSession(host,port,id,pin,code); } catch(Exception ignored) { session=null; }
        }
        if(session==null){usbHandler.postDelayed(usbStep,300);return;}
        showStream();
    }
    private void start(){
        if(offeredUsb)return;
        try{session=new MonitorSession(host.getText().toString().trim(),Integer.parseInt(port.getText().toString().trim()),
                id.getText().toString().trim().toLowerCase(Locale.ROOT),pin.getText().toString().trim(),usbCode.length()==0?null:usbCode.getText().toString().trim().toLowerCase(Locale.ROOT));
            usbCode.setText("");}
        catch(Exception ex){status.setText("Confira endereço, porta, ID, impressão digital e, para USB, o código temporário.");return;}
        showStream();
    }
    private void showStream(){
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(button.getWindowToken(),0);
        islandMonitorPhase("Conectando");active=true;videoReady=false;epoch++;w=4;h=3;button.setText(offeredUsb?"Desconectar":"Encerrar");status.setText(offeredUsb?"Conectando…":"Conferindo a identidade do PC.");
        ((View)form.getParent()).setVisibility(View.GONE);
        stage.setVisibility(View.VISIBLE);
        screen=new SurfaceView(this);if(offeredUsb&&android.os.Build.VERSION.SDK_INT>=34)screen.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);screen.getHolder().addCallback(this);
        screen.setContentDescription("Vídeo do PC");
        if(!offeredUsb)screen.setOnTouchListener((v,event)->!localZoom&&touch(event));
        screen.setOnGenericMotionListener((v,event)->generic(event));
        screen.setOnHoverListener((v,event)->generic(event));
        screen.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            pointer.viewport(r-l,b-t,h);
            applyZoom(zoom.frame());
        });
        stage.addView(screen,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    @Override public void surfaceCreated(SurfaceHolder holder){
        if(!active||session==null)return;
        MonitorSession wire=session;session=null;live=wire;
        if(offeredUsb)publishConfiguredAxis(wire);int generation=epoch;Surface surface=holder.getSurface();
        Thread worker=new Thread(()->{
            try(MonitorDecoder decoder=new MonitorDecoder(surface,()->ui(generation,()->{
                status.setText("Tela do PC · toque desligado até você ativar");
                if (!wire.usbMode) {
                getSharedPreferences("monitor_pair_v1",MODE_PRIVATE).edit()
                    .putString("host",wire.host).putString("port",String.valueOf(wire.port))
                    .putString("id",wire.hostId).putString("fingerprint",wire.pin).putBoolean("verified",true).apply();
                pairedOnOpen=true;forget.setVisibility(View.VISIBLE);
                  } else status.setText(offeredUsb?"Monitor conectado":"Monitor USB conectado (somente visualização).");
                videoReady=true;islandMonitorPhase("Conectado");
                if(offeredUsb){
                    status.setVisibility(View.GONE);hideUsbControls.run();
                    if(((android.view.accessibility.AccessibilityManager)getSystemService(ACCESSIBILITY_SERVICE)).isTouchExplorationEnabled())
                        button.setVisibility(View.VISIBLE);
                }else{
                    pointerSwitch.setVisibility(wire.usbMode?View.GONE:View.VISIBLE);zoomSwitch.setVisibility(View.VISIBLE);
                }
            }),
                    (width,height)->ui(generation,()->{w=width;h=height;fit();}),(pts,nanos)->{if(active&&epoch==generation)com.bourim.lumapad.ConnectionIslandStatus.rendered(this,pts,nanos);},wire.usbMode)){
                wire.run(new MonitorSession.Receiver(){
                    @Override public boolean video(MonitorWire.Packet packet)throws java.io.IOException{
                        return decoder.video(packet);
                    }
                    @Override public void heartbeat()throws java.io.IOException{decoder.heartbeat();}
                });
            }catch(Exception failure){
                ui(generation,()->{if(offeredUsb&&!videoReady&&usbWaitUntil>android.os.SystemClock.elapsedRealtime()){stop("Aguardando o PC…",false);usbHandler.post(usbStep);}else stop(wire.usbMode ? "Monitor USB indisponível. Confira o cabo e tente de novo pela Ilha." : "Sem vídeo. Confira a rede e o Monitor do Dysland no PC.");});
            }finally{wire.close();}
        },"luma-monitor");
        worker.start();
    }
    private MonitorSession live;
    private void ui(int rev,Runnable work){runOnUiThread(()->{if(active&&epoch==rev&&!isFinishing())work.run();});}
    private void fit(){
        if(screen==null)return;
        int sw=stage.getWidth(),sh=stage.getHeight();
        if(sw<2||sh<2)return;
        int pw=Math.min(sw,(int)((long)sh*w/h)),ph=Math.min(sh,(int)((long)sw*h/w));
        if(zoom.viewport(sw,sh,pw,ph))resetZoomGesture();
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)screen.getLayoutParams();
        if(lp.width!=pw||lp.height!=ph){lp.width=pw;lp.height=ph;screen.setLayoutParams(lp);}
        else pointer.viewport(screen.getWidth(),screen.getHeight(),h);
        applyZoom(zoom.frame());
    }
    private Button zoomButton(String label,String description,Runnable action){
        Button control=new Button(this);
        control.setText(label);control.setContentDescription(description);
        control.setOnClickListener(v->{if(localZoom&&videoReady){resetZoomGesture();action.run();}});
        zoomControls.addView(control,new LinearLayout.LayoutParams(0,-2,1));
        return control;
    }
    private void applyZoom(MonitorZoom.Frame frame){
        if(screen==null)return;
        float factor=(float)frame.scale;
        screen.setScaleX(factor);screen.setScaleY(factor);
        screen.setTranslationX((float)frame.x);screen.setTranslationY((float)frame.y);
        int width=screen.getWidth(),height=screen.getHeight();
        if(factor>1 && width>0 && height>0){
            // Local clip is intersected with the viewport after applying translation/scale.
            double cx=screen.getLeft()+width*.5+frame.x,cy=screen.getTop()+height*.5+frame.y;
            int left=(int)Math.ceil(width*.5-cx/factor),top=(int)Math.ceil(height*.5-cy/factor);
            int right=(int)Math.floor(width*.5+(stage.getWidth()-cx)/factor);
            int bottom=(int)Math.floor(height*.5+(stage.getHeight()-cy)/factor);
            screen.setClipBounds(new Rect(Math.max(0,left),Math.max(0,top),Math.min(width,right),Math.min(height,bottom)));
        }else screen.setClipBounds(null);
        zoomOut.setEnabled(factor>1);zoomFit.setEnabled(factor>1);zoomIn.setEnabled(factor<MonitorZoom.MAX);
        zoomFit.setText(factor>1?String.format(Locale.ROOT,"%d%% · ajustar",Math.round(factor*100)):"Ajustar");
    }
    private void resetZoomGesture(){zoomFirst=zoomSecond=-1;zoomAnchor=null;zoomDistance=0;}
    private boolean touchZoom(MotionEvent event){
        if(!videoReady)return false;
        int i=event.getActionIndex();
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                resetZoomGesture();
                zoomFirst=event.getPointerId(i);dragX=event.getX(i);dragY=event.getY(i);
                break;
            case MotionEvent.ACTION_POINTER_DOWN: {
                int p=event.findPointerIndex(zoomFirst);
                if(p<0||event.getPointerCount()!=2){resetZoomGesture();break;}
                zoomSecond=event.getPointerId(i);
                zoomDistance=Math.hypot(event.getX(p)-event.getX(i),event.getY(p)-event.getY(i));
                zoomAnchor=zoom.anchor((event.getX(p)+event.getX(i))*.5,(event.getY(p)+event.getY(i))*.5);
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                int p=event.findPointerIndex(zoomFirst),q=event.findPointerIndex(zoomSecond);
                if(p>=0&&q>=0&&zoomDistance>=1){
                    double d=Math.hypot(event.getX(p)-event.getX(q),event.getY(p)-event.getY(q));
                    applyZoom(zoom.pinch(zoomAnchor,d/zoomDistance,
                        (event.getX(p)+event.getX(q))*.5,(event.getY(p)+event.getY(q))*.5));
                }else if(p>=0&&zoomSecond==-1){
                    float x=event.getX(p),y=event.getY(p);
                    applyZoom(zoom.pan(x-dragX,y-dragY));dragX=x;dragY=y;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_UP:
                resetZoomGesture();break;
            default:break;
        }
        return true;
    }
    private void abortTouches(){
        if(pointer!=null)pointer.cancel();
        finger1=finger2=-1;pinching=scrolling=false;
    }
    private boolean touch(MotionEvent e){
        if(!writable)return false;
        int a=e.getActionMasked(),i=e.getActionIndex();
        switch(a){
            case MotionEvent.ACTION_DOWN:
                abortTouches();finger1=e.getPointerId(i);touchStart=e.getEventTime();
                pointer.down(e.getX(i),e.getY(i));break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if(e.getPointerCount()!=2||finger1<0){abortTouches();break;}
                int f=e.findPointerIndex(finger1);
                if(f<0){abortTouches();break;}
                finger2=e.getPointerId(i);
                pinchDist=Math.hypot(e.getX(f)-e.getX(i),e.getY(f)-e.getY(i));
                pointer.twoDown((e.getX(f)+e.getX(i))/2f,(e.getY(f)+e.getY(i))/2f);
                break;
            case MotionEvent.ACTION_MOVE:
                int p=finger1>=0?e.findPointerIndex(finger1):-1,q=finger2>=0?e.findPointerIndex(finger2):-1;
                if(p>=0&&q>=0){
                    double d=Math.hypot(e.getX(p)-e.getX(q),e.getY(p)-e.getY(q));
                    if(!scrolling&&pinchDist>0&&Math.abs(d/pinchDist-1)>=.08)pinching=true;
                    if(!pinching){
                        double y=(e.getY(p)+e.getY(q))/2f;
                        if(pointer.twoMove(y,e.getEventTime()))scrolling=true;
                    }
                }else if(p>=0&&finger2==-1)pointer.move(e.getX(p),e.getY(p),e.getEventTime());
                break;
            case MotionEvent.ACTION_UP:
                if(finger1==e.getPointerId(i)&&finger2==-1){
                    // A long accidental rest should not click; a drag is still released.
                    if(e.getEventTime()-touchStart>ViewConfiguration.getLongPressTimeout())pointer.cancel();
                    else pointer.up(e.getX(i),e.getY(i));
                }
                abortTouches();
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_UP:
                abortTouches();break;
            default:break;
        }
        return true;
    }
    private boolean generic(MotionEvent e){
        if(!writable)return false;
        if(e.getActionMasked()==MotionEvent.ACTION_SCROLL)return pointer.wheel(e.getX(),e.getY(),e.getAxisValue(MotionEvent.AXIS_VSCROLL));
        if(e.getActionMasked()==MotionEvent.ACTION_HOVER_MOVE){
            pointer.hover(e.getX(),e.getY(),e.getEventTime());return true;
        }
        return false;
    }
    @Override public void surfaceChanged(SurfaceHolder h,int format,int width,int height){}
    @Override public void surfaceDestroyed(SurfaceHolder h){if(active)stop("Superfície indisponível. Reconecte para continuar.");}
    private void stop(String message){stop(message,true);}
    private void stop(String message,boolean endUsbGesture){
        if(endUsbGesture)com.bourim.lumapad.ConnectionIslandStatus.endMonitor(this);
        else islandMonitorPhase("Aguardando PC");
        usbHandler.removeCallbacks(usbStep);
        usbHandler.removeCallbacks(publishUsbAxis);usbHandler.removeCallbacks(hideUsbControls);if(endUsbGesture)usbWaitUntil=0;if(offeredUsb){status.setVisibility(View.VISIBLE);button.setVisibility(View.VISIBLE);}
        pointerSwitch.setChecked(false);
        pointerSwitch.setVisibility(View.GONE);
        videoReady=false;zoomSwitch.setChecked(false);zoomSwitch.setVisibility(View.GONE);
        zoomControls.setVisibility(View.GONE);resetZoomGesture();
        abortTouches();
        active=false;epoch++;
        if(session!=null){session.close();session=null;}
        if(live!=null){live.close();live=null;}
        if(screen!=null){screen.getHolder().removeCallback(this);stage.removeView(screen);screen=null;}
        stage.setVisibility(View.GONE);((View)form.getParent()).setVisibility(offeredUsb?View.GONE:View.VISIBLE);status.setText(message);
        button.setText(offeredUsb?"Voltar à Ilha":"Conectar");getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    @Override public void onPause(){if(pointerSwitch!=null)pointerSwitch.setChecked(false);if(zoomSwitch!=null)zoomSwitch.setChecked(false);super.onPause();}
    @Override public void onStop(){if(active||session!=null||offeredUsb)stop("Monitor encerrado ao sair da tela.");super.onStop();}
}


