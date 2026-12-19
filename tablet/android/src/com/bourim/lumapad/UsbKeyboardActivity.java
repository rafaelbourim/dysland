package com.bourim.lumapad;

import android.app.*;
import android.animation.ValueAnimator;
import android.content.*;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.graphics.Typeface;
import android.graphics.drawable.LayerDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class UsbKeyboardActivity extends Activity {
    private UsbInputClient client;
    private View connect;
    private LinearLayout controls,letters;
    private boolean resumed,connected,shift,accents,caps,landscapeReady;
    private float sensitivity=1f;
    private int generation,keyHeight;
    private LinearLayout preferencesRow;
    private static final int OLED=0xff000000, KEY=0xff18181a, TEXT=0xfff5f5f5, DIM=0xffa5a5ab;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(OLED);
        getWindow().setNavigationBarColor(OLED);
        getWindow().getDecorView().setSystemUiVisibility(0);
        if(getActionBar()!=null)getActionBar().hide();
        final int h=getResources().getConfiguration().screenHeightDp;
        final int w=getResources().getConfiguration().screenWidthDp;
        keyHeight=KeyboardFit.keyHeightDp(h);
        int top=dp(h<510?3:8), side=dp(w<520?3:6);
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);scroll.setBackgroundColor(OLED);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(side,top,side,dp(12)); root.setGravity(Gravity.CENTER_HORIZONTAL|Gravity.CENTER_VERTICAL);
        root.setBackgroundColor(OLED);scroll.addView(root,new android.widget.FrameLayout.LayoutParams(-1,-2));setContentView(scroll);
        connect=new ControlGlyph(2);
        connect.setContentDescription("Conectar teclado USB");
        connect.setOnClickListener(v->startConnection());
        root.addView(connect,new LinearLayout.LayoutParams(dp(62),dp(56)));
        controls=new LinearLayout(this);controls.setOrientation(LinearLayout.VERTICAL);controls.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(controls,new LinearLayout.LayoutParams(-1,-2));
        preferencesRow=new LinearLayout(this);preferencesRow.setGravity(Gravity.CENTER_VERTICAL);
        preferencesRow.setVisibility(View.GONE);
        controls.addView(preferencesRow,new LinearLayout.LayoutParams(-1,dp(42)));
        SeekBar slider=new SeekBar(this);slider.setMax(8);
        int saved=getPreferences(MODE_PRIVATE).getInt("sensitivity",3);slider.setProgress(saved);sensitivity=.4f+saved*.2f;
        slider.setProgressTintList(ColorStateList.valueOf(TEXT));slider.setThumbTintList(ColorStateList.valueOf(TEXT));
        slider.setContentDescription("Sensibilidade do touchpad");
        preferencesRow.addView(slider,new LinearLayout.LayoutParams(-1,dp(42)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){sensitivity=.4f+progress*.2f;slider.setStateDescription(scaleLabel());}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){getPreferences(MODE_PRIVATE).edit().putInt("sensitivity",bar.getProgress()).apply();}
        });
        letters=new LinearLayout(this);letters.setOrientation(LinearLayout.VERTICAL);
        letters.setPadding(dp(3),dp(4),dp(3),dp(4));letters.setBackground(shape(0xff09090a,22,0xff151516));
        controls.addView(letters,new LinearLayout.LayoutParams(-1,-2));drawKeys();
        View touchpad=new View(this);
        touchpad.setContentDescription("Touchpad: um dedo para clicar, dois dedos para rolar ou clicar com o botao direito");
        touchpad.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        touchpad.setBackground(shape(0xff0d0d0e,26,0xff252527));
        LinearLayout.LayoutParams padSpec=new LinearLayout.LayoutParams(dp(200),dp(KeyboardFit.padHeightDp(h)));
        padSpec.topMargin=dp(h<510?6:10);controls.addView(touchpad,padSpec);touchpad.setOnTouchListener(new Pad());
        controls.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int fill=Math.round((r-l)*.56f);
            if(fill>0&&padSpec.width!=fill){padSpec.width=fill;touchpad.setLayoutParams(padSpec);}
        });
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=r-l,height=b-t;
            boolean ready=width>height&&height>0;
            if(landscapeReady!=ready){
                landscapeReady=ready;
                if(!ready&&client!=null){gesturePendingUntil=0;disconnect(false);}
                render("");
            }
            // Read the actual resized viewport rather than the old pre-rotation display metrics.
            if(ready){
                int usableH=Math.round(height/getResources().getDisplayMetrics().density);
                int k=KeyboardFit.keyHeightDp(usableH),pad=dp(KeyboardFit.padHeightDp(usableH));
                if(padSpec.height!=pad){padSpec.height=pad;touchpad.setLayoutParams(padSpec);}
                if(keyHeight!=k){keyHeight=k;drawKeys();}
            }
            maybeStartFromGesture();
        });
        render("");
        long tap=getIntent().getLongExtra("connect_gesture",-1);getIntent().removeExtra("connect_gesture");
        if(state==null&&tap>=0&&SystemClock.elapsedRealtime()-tap>=0&&SystemClock.elapsedRealtime()-tap<2500)
            gesturePendingUntil=tap+2500;
        root.post(this::maybeStartFromGesture);
    }
    private long gesturePendingUntil;
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus){if(client!=null)disconnect(false);}
        else maybeStartFromGesture();
    }
    private void maybeStartFromGesture(){
        if(gesturePendingUntil<=0)return;
        if(SystemClock.elapsedRealtime()>=gesturePendingUntil){gesturePendingUntil=0;return;}
        if(resumed&&hasWindowFocus()&&landscapeReady){gesturePendingUntil=0;startConnection();}
    }
    @Override public void onResume(){super.onResume();resumed=true;maybeStartFromGesture();}
    @Override public void onPause(){resumed=false;gesturePendingUntil=0;disconnect(false);super.onPause();}
    private void render(String message){
        if(!connected&&message!=null&&!message.isEmpty())connect.setStateDescription(message);
        else connect.setStateDescription(null);
        controls.setVisibility(connected&&landscapeReady?View.VISIBLE:View.GONE);
        connect.setVisibility(!connected&&landscapeReady?View.VISIBLE:View.GONE);
        if(!connected&&preferencesRow!=null)preferencesRow.setVisibility(View.GONE);
    }
    private void startConnection(){
        if(!landscapeReady||!resumed||!hasWindowFocus()||client!=null||((KeyguardManager)getSystemService(KEYGUARD_SERVICE)).isDeviceLocked())return;
        UsbInputOfferReceiver.Offer offer=UsbInputOfferReceiver.take();
        if(offer==null){render("Aguardando uma oferta USB. Confira o cabo e tente de novo.");return;}
        int session=++generation;
        ConnectionIslandStatus.keyboard(this,"Conectando");connect.setEnabled(false);render("Conectando pelo cabo…");
        client=new UsbInputClient(offer,ok->runOnUiThread(()->{
            if(session!=generation)return;
            connected=ok&&landscapeReady&&resumed&&hasWindowFocus();
            if(connected)ConnectionIslandStatus.keyboard(this,"Conectado");
            else ConnectionIslandStatus.endKeyboard(this);
            if(!ok)client=null;
            else if(!connected){disconnect(false);return;}
            connect.setEnabled(true);
            render(connected?"":"Sessão encerrada.");
        }));
    }
    private void disconnect(boolean voluntary){
        ConnectionIslandStatus.endKeyboard(this);
        generation++;
        UsbInputClient x=client;client=null;connected=false;
        if(x!=null){if(voluntary)x.disconnect();else x.stop();}
        if(connect!=null){connect.setEnabled(true);render("");}
    }
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private String scaleLabel(){return String.format(java.util.Locale.forLanguageTag("pt-BR"),"%.1f×",sensitivity);}
    private GradientDrawable shape(int bg,int radius,int border){
        GradientDrawable g=new GradientDrawable();g.setColor(bg);g.setCornerRadius(dp(radius));
        if(border!=0)g.setStroke(dp(1),border);return g;
    }
    private RippleDrawable ripple(int bg,int radius,int border){
        return new RippleDrawable(ColorStateList.valueOf(0x2affffff),shape(bg,radius,border),shape(Color.WHITE,radius,0));
    }
    private RippleDrawable keySurface(boolean highlighted){
        LayerDrawable layers=new LayerDrawable(new android.graphics.drawable.Drawable[]{
            shape(0xff09090a,11,0),shape(highlighted?0xff303037:0xff1c1c1f,10,0xff2b2b30)});
        layers.setLayerInset(1,0,0,0,dp(3));
        return new RippleDrawable(ColorStateList.valueOf(0x33ffffff),layers,shape(Color.WHITE,11,0));
    }
    private void tactile(View v){
        v.setOnTouchListener((view,ev)->{
            if(!(view instanceof Keycap))return false;
            Keycap key=(Keycap)view;
            switch(ev.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    if(view.getParent()!=null)view.getParent().requestDisallowInterceptTouchEvent(true);
                    key.setPressed(true);key.react(true);
                    key.performClick();
                    key.post(()->key.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP));
                    return true;
                case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:
                    key.setPressed(false);key.react(false);
                    if(view.getParent()!=null)view.getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                default:return true;
            }
        });
    }
    private final class Keycap extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String[] labels;
        private final boolean selected;
        private boolean modifier;
        private final Paint.FontMetrics fontMetrics=new Paint.FontMetrics();
        private float press;
        private final int arrow;
        private ValueAnimator animation;
        Keycap(CharSequence caption,boolean selected,Runnable action){
            this(new String[]{caption.toString()},selected,-1,caption.length()==0?"Espaço":caption.toString(),action);
        }
        Keycap(String upper,String lower,Runnable action){
            this(new String[]{upper,lower},false,-1,lower+", "+upper,action);
        }
        Keycap(int arrow,String spoken,Runnable action){
            this(new String[]{""},false,arrow,spoken,action);
        }
        private Keycap(String[] labels,boolean selected,int arrow,String spoken,Runnable action){
            super(UsbKeyboardActivity.this);
            this.labels=labels;
            this.selected=selected;
            this.arrow=arrow;
            setContentDescription(spoken);
            setAccessibilityDelegate(new View.AccessibilityDelegate(){
                @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){
                    super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName(Button.class.getName());
                }
            });
            setClickable(true);setFocusable(true);setOnClickListener(v->action.run());tactile(this);
            paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            animation=ValueAnimator.ofFloat(0f,1f);
            animation.addUpdateListener(a->{press=(Float)a.getAnimatedValue();invalidate();});
            paint.setTextAlign(Paint.Align.CENTER);
        }
        void react(boolean down){
            animation.cancel();
            if(down){press=Math.max(press,.67f);invalidate();}
            animation.setFloatValues(press,down?1f:0f);
            animation.setDuration(down?45:112);
            animation.start();
        }
        private void line(Canvas canvas,String word,float middle,float ideal,int color,float w,float h){
            if(word.isEmpty())return;
            paint.setTextSize(ideal);
            float length=paint.measureText(word);
            float max=Math.max(dp(4),w-dp(9));
            if(length>max){paint.setTextSize(ideal*max/length);}
            paint.getFontMetrics(fontMetrics);
            paint.setColor(color);
            canvas.drawText(word,w*.5f,middle-(fontMetrics.ascent+fontMetrics.descent)*.5f,paint);
        }
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            float w=getWidth(),h=getHeight();
            if(w<2||h<2)return;
            canvas.save();canvas.clipRect(0,0,w,h);
            float r=Math.min(dp(13),Math.min(w,h)*.25f), t=dp(1)+dp(3)*press;
            float bottom=Math.max(t+1,h-dp(5)+dp(3)*press);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff080809);canvas.drawRoundRect(0,dp(2),w,h,r,r,paint);
            paint.setColor(blend((selected||modifier)?0xff34343e:0xff202024,0xff4a4b64,press));canvas.drawRoundRect(0,t,w,bottom,r,r,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));
            paint.setColor(blend(0xff303036,0xff9296c9,press));
            canvas.drawRoundRect(.5f,t+.5f,w-.5f,bottom-.5f,r,r,paint);paint.setStyle(Paint.Style.FILL);
            float height=bottom-t;
            if(arrow>=0){
                canvas.save();
                canvas.translate(w*.5f,t+height*.51f);canvas.rotate(arrow*90f);
                float a=Math.min(dp(9),Math.min(w,height)*.23f);
                paint.setColor(TEXT);paint.setStrokeWidth((float)(dp(2)));paint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(-a,0,a,0,paint);canvas.drawLine(a,0,a*.24f,-a*.67f,paint);
                canvas.drawLine(a,0,a*.24f,a*.67f,paint);canvas.restore();
            }else if(labels.length==2){
                line(canvas,labels[0],t+height*.32f,Math.min(dp(15),height*.24f),0xffb7b7c2,w,h);
                line(canvas,labels[1],t+height*.65f,Math.min(dp(25),height*.37f),TEXT,w,h);
            }else{
                float size=labels[0].length()<=1?Math.min(dp(28),height*.47f):Math.min(dp(16),height*.38f);
                line(canvas,labels[0],t+height*.51f,size,TEXT,w,h);
            }
            canvas.restore();
        }
    }
    private int blend(int a,int b,float f){
        int r=Math.round(Color.red(a)*(1-f)+Color.red(b)*f);
        int g=Math.round(Color.green(a)*(1-f)+Color.green(b)*f);
        int bl=Math.round(Color.blue(a)*(1-f)+Color.blue(b)*f);
        return Color.rgb(r,g,bl);
    }
    private View button(CharSequence caption,Runnable action,boolean selected){return new Keycap(caption,selected,action);}
    private LinearLayout.LayoutParams keySpec(float weight,int height){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(height),weight);
        lp.setMargins(dp(2),dp(2),dp(2),dp(2));return lp;
    }
    private void face(LinearLayout row,CharSequence legend,float weight,int height,boolean selected,Runnable action){
        row.addView(button(legend,action,selected),keySpec(weight,height));
    }
    private void key(LinearLayout row,String name,float weight,Runnable action){face(row,name,weight,keyHeight,false,action);}
    private void glyphKey(LinearLayout row,int kind,float weight,int height,String name,Runnable action){
        ControlGlyph g=new ControlGlyph(kind);g.setContentDescription(name);g.setOnClickListener(v->action.run());
        row.addView(g,keySpec(weight,height));tactile(g);
    }
    private final class ControlGlyph extends View{
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        final int kind;
        ControlGlyph(int kind){super(UsbKeyboardActivity.this);this.kind=kind;
            setBackground(keySurface(false));setFocusable(true);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            canvas.save();canvas.translate(getWidth()/2f,getHeight()/2f-dp(1));float d=getResources().getDisplayMetrics().density;
            canvas.scale(d,d);pen.setColor(kind==0?DIM:TEXT);
            pen.setStrokeWidth(1.6f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStyle(Paint.Style.STROKE);
            if(kind==0){
                canvas.drawLine(-8,-5,8,-5,pen);canvas.drawLine(-8,5,8,5,pen);
                pen.setStyle(Paint.Style.FILL);canvas.drawCircle(-3,-5,2.3f,pen);canvas.drawCircle(3,5,2.3f,pen);
            }else if(kind==1){
                canvas.drawLine(-5,-5,5,5,pen);canvas.drawLine(-5,5,5,-5,pen);
            }else{
                canvas.drawRoundRect(-10,-6,10,6,2,2,pen);
                for(int i=-6;i<=6;i+=4){canvas.drawPoint(i,-2,pen);canvas.drawPoint(i,1,pen);}
                canvas.drawLine(-5,3,5,3,pen);
            }
            canvas.restore();
        }
    }
    private LinearLayout row(){
        LinearLayout row=new KeyRow();row.setBaselineAligned(false);row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        letters.addView(row,new LinearLayout.LayoutParams(-1,-2));return row;
    }
    private final class KeyRow extends LinearLayout{
        int[] slots;
        KeyRow(){super(UsbKeyboardActivity.this);setClipChildren(true);setClipToPadding(true);}
        @Override protected void onMeasure(int wSpec,int hSpec){
            int count=getChildCount(),width=View.MeasureSpec.getSize(wSpec);
            float[] weights=new float[count];
            for(int i=0;i<count;i++)weights[i]=((LinearLayout.LayoutParams)getChildAt(i).getLayoutParams()).weight;
            slots=KeyboardFit.edges(width,weights);
            int h=0;
            for(int i=0;i<count;i++){
                View v=getChildAt(i);LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)v.getLayoutParams();
                int cw=Math.max(0,slots[i+1]-slots[i]-p.leftMargin-p.rightMargin),ch=Math.max(0,p.height);
                v.measure(View.MeasureSpec.makeMeasureSpec(cw,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(ch,View.MeasureSpec.EXACTLY));
                h=Math.max(h,ch+p.topMargin+p.bottomMargin);
            }
            setMeasuredDimension(width,resolveSize(h,hSpec));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            for(int i=0;i<getChildCount();i++){
                View v=getChildAt(i);LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)v.getLayoutParams();
                int x=slots[i]+p.leftMargin,y=p.topMargin;
                v.layout(x,y,x+v.getMeasuredWidth(),y+v.getMeasuredHeight());
            }
        }
    }
    private final java.util.ArrayList<Keycap> shiftCaps=new java.util.ArrayList<>();
    private final java.util.ArrayList<Keycap> capsCaps=new java.util.ArrayList<>();
    private void updateModifiers(){
        for(Keycap k:shiftCaps){k.modifier=shift;k.invalidate();}
        for(Keycap k:capsCaps){k.modifier=caps;k.invalidate();}
    }
    private void modifierKey(LinearLayout row,boolean isShift,float weight){
        Keycap k=new Keycap(isShift?"⇧":"caps",false,()->{
            if(isShift)shift=!shift;else caps=!caps;
            updateModifiers();
        });
        k.setContentDescription(isShift?"Shift":"Caps Lock");
        (isShift?shiftCaps:capsCaps).add(k);
        row.addView(k,keySpec(weight,keyHeight));
    }
    private void type(String ch){text(ch);if(shift){shift=false;updateModifiers();}}
    private void literal(LinearLayout row,String normal,String shifted){
        if(normal.equals(shifted)){key(row,normal,1,()->type(normal));return;}
        row.addView(new Keycap(shifted,normal,()->type(shift?shifted:normal)),keySpec(1,keyHeight));
    }
    private void alpha(LinearLayout row,String keys){
        for(int i=0;i<keys.length();i++){
            String low=keys.substring(i,i+1),high=low.toUpperCase(java.util.Locale.ROOT);
            key(row,high,1,()->type(caps^shift?high:low));
        }
    }
    private void drawKeys(){
        letters.removeAllViews();shiftCaps.clear();capsCaps.clear();
        int utility=Math.max(30,keyHeight*3/4);
        LinearLayout top=row();
        face(top,"esc",1.20f,utility,false,()->special("escape"));
        face(top,"home",1.30f,utility,false,()->special("home"));
        face(top,"end",1.30f,utility,false,()->special("end"));
        face(top,"del",1.20f,utility,false,()->special("delete"));
        View spacer=new View(this);top.addView(spacer,new LinearLayout.LayoutParams(0,1,5.3f));
        glyphKey(top,0,1.2f,utility,"Sensibilidade do touchpad",()->preferencesRow.setVisibility(preferencesRow.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
        glyphKey(top,1,1.2f,utility,"Desconectar teclado",()->disconnect(true));
        LinearLayout numbers=row();
        literal(numbers,"`","~");
        String n="1234567890",up="!@#$%^&*()";
        for(int i=0;i<n.length();i++)literal(numbers,n.substring(i,i+1),up.substring(i,i+1));
        literal(numbers,"-","_");literal(numbers,"=","+");key(numbers,"⌫",1.8f,()->special("backspace"));
        if(!accents){
            LinearLayout q=row();
            key(q,"tab",1.6f,()->special("tab"));alpha(q,"qwertyuiop");
            literal(q,"[","{");literal(q,"]","}");literal(q,"\\","|");
            LinearLayout a=row();
            modifierKey(a,false,1.85f);alpha(a,"asdfghjklç");
            literal(a,";",":");literal(a,"'","\"");
            key(a,"↵",1.8f,()->special("enter"));
            LinearLayout z=row();
            modifierKey(z,true,2.05f);alpha(z,"zxcvbnm");
            literal(z,",","<");literal(z,".",">");literal(z,"/","?");
            modifierKey(z,true,2.05f);
        }else{
            LinearLayout a=row();key(a,"tab",1.6f,()->special("tab"));alpha(a,"àáâãäéêëíï");key(a,"↵",1.8f,()->special("enter"));
            LinearLayout b=row();modifierKey(b,false,1.85f);alpha(b,"óôõöúüçñ");key(b,"⌫",1.8f,()->special("backspace"));
            LinearLayout z=row();modifierKey(z,true,2.05f);literal(z,"¿","?");literal(z,"¡","!");literal(z,"«","»");literal(z,"'","\"");literal(z,".",">");literal(z,",","<");
        }
        LinearLayout bottom=row();
        face(bottom,accents?"ABC":"áé",1.45f,keyHeight,accents,()->{accents=!accents;drawKeys();});
        key(bottom,"",7.4f,()->special("space"));bottom.getChildAt(1).setContentDescription("Espaço");
        LinearLayout arrows=new ArrowBar();
        bottom.addView(arrows,keySpec(5.25f,keyHeight));
        arrows.addView(new Keycap(2,"Esquerda",()->special("left")));
        arrows.addView(new Keycap(3,"Cima",()->special("up")));
        arrows.addView(new Keycap(1,"Baixo",()->special("down")));
        arrows.addView(new Keycap(0,"Direita",()->special("right")));
        updateModifiers();

    }
    private final class ArrowBar extends LinearLayout{
        int unit,gap,inset;
        ArrowBar(){super(UsbKeyboardActivity.this);setClipChildren(true);}
        @Override protected void onMeasure(int ws,int hs){
            int w=View.MeasureSpec.getSize(ws),h=View.MeasureSpec.getSize(hs);
            gap=Math.min(dp(4),w/10);unit=Math.max(0,(w-3*gap)/4);
            inset=Math.max(0,(w-4*unit-3*gap)/2);
            for(int i=0;i<getChildCount();i++)getChildAt(i).measure(
                View.MeasureSpec.makeMeasureSpec(unit,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            setMeasuredDimension(w,h);
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            for(int i=0;i<getChildCount();i++){
                int x=inset+i*(unit+gap);
                getChildAt(i).layout(x,0,x+unit,b-t);
            }
        }
    }
    private boolean foreground(){return connected&&client!=null&&resumed&&hasWindowFocus();}
    private void text(String s){if(foreground())client.send("text","text",s);}
    private void special(String k){if(foreground())client.send("key","key",k);}
    private void click(String b,int count){if(foreground())client.send("click","button",b,"count",count);}
    @Override public boolean onKeyDown(int code,KeyEvent e){
        if(!foreground()||code==KeyEvent.KEYCODE_BACK||e.isCtrlPressed()||e.isAltPressed()||e.isMetaPressed())return super.onKeyDown(code,e);
        String k=null;
        switch(code){
            case KeyEvent.KEYCODE_DEL:k="backspace";break;case KeyEvent.KEYCODE_FORWARD_DEL:k="delete";break;
            case KeyEvent.KEYCODE_ENTER:k="enter";break;case KeyEvent.KEYCODE_TAB:k="tab";break;case KeyEvent.KEYCODE_ESCAPE:k="escape";break;
            case KeyEvent.KEYCODE_DPAD_LEFT:k="left";break;case KeyEvent.KEYCODE_DPAD_RIGHT:k="right";break;
            case KeyEvent.KEYCODE_DPAD_UP:k="up";break;case KeyEvent.KEYCODE_DPAD_DOWN:k="down";break;
            case KeyEvent.KEYCODE_MOVE_HOME:k="home";break;case KeyEvent.KEYCODE_MOVE_END:k="end";break;
        }
        if(k!=null){special(k);return true;}
        int c=e.getUnicodeChar();if(c>=32&&(c<127||c>=160)&&Character.isValidCodePoint(c)){text(new String(Character.toChars(c)));return true;}
        return super.onKeyDown(code,e);
    }
    private final class Pad implements View.OnTouchListener{
        float x,y,run,dxLeft,dyLeft,wheel,twoTravel;
        boolean two,drag,sawTwo,multi,scrolled;
        long start;
        private void keep(View v,boolean mode){if(v.getParent()!=null)v.getParent().requestDisallowInterceptTouchEvent(mode);}
        @Override public boolean onTouch(View v,MotionEvent e){
            if(!foreground()){keep(v,false);return false;}
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    keep(v,true);x=e.getX();y=e.getY();start=e.getEventTime();
                    run=dxLeft=dyLeft=wheel=twoTravel=0;two=drag=sawTwo=multi=scrolled=false;return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if(e.getPointerCount()==2){
                        two=sawTwo=true;x=(e.getX(0)+e.getX(1))*.5f;y=(e.getY(0)+e.getY(1))*.5f;
                    }else{multi=true;two=false;}
                    return true;
                case MotionEvent.ACTION_POINTER_UP:
                    two=false;return true;
                case MotionEvent.ACTION_MOVE:
                    if(two&&e.getPointerCount()==2&&!multi){
                        float mx=(e.getX(0)+e.getX(1))*.5f,my=(e.getY(0)+e.getY(1))*.5f;
                        twoTravel+=Math.abs(mx-x)+Math.abs(my-y);wheel+=my-y;x=mx;y=my;
                        int steps=Math.max(-4,Math.min(4,(int)(wheel/dp(24))));
                        if(steps!=0){client.send("scroll","dy",steps*120);wheel-=steps*dp(24);scrolled=true;}
                    }else if(!sawTwo&&!multi){
                        float dx=e.getX()-x,dy=e.getY()-y;x=e.getX();y=e.getY();
                        run+=Math.abs(dx)+Math.abs(dy);if(run>dp(3.5f))drag=true;
                        if(drag){
                            dxLeft+=dx*sensitivity;dyLeft+=dy*sensitivity;
                            int a=(int)dxLeft,b=(int)dyLeft;dxLeft-=a;dyLeft-=b;client.move(a,b);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    keep(v,false);
                    long elapsed=e.getEventTime()-start;
                    if(!multi&&!drag&&elapsed<=330){
                        if(!sawTwo){v.performClick();click("left",1);}
                        else if(!scrolled&&twoTravel<dp(12)){v.performClick();click("right",1);}
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:keep(v,false);return true;
                default:return true;
            }
        }
    }
}
