package com.bourim.lumapad;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.function.BiPredicate;

/** Clipboard is read only when the user taps paste in the focused island. */
final class IslandExchangePanel extends LinearLayout {
    private final TextView title, preview;
    private final IslandIconAction send, paste, undo, clear, inbox;
    private final SketchPad sketch;
    private final BiPredicate<String,byte[]> sendHook;
    private int mode;
    private byte[] textBytes;
    private boolean encoding, light;
    private int revision;

    IslandExchangePanel(Context c,Runnable openInbox,BiPredicate<String,byte[]> sendHook) {
        super(c);this.sendHook=sendHook;
        setOrientation(VERTICAL);setPadding(dp(8),0,dp(8),dp(8));
        LinearLayout header=new LinearLayout(c);header.setGravity(Gravity.CENTER_VERTICAL);
        title=label("Texto",16);title.setTypeface(Typeface.create("sans-serif-medium",0));
        header.addView(title,new LayoutParams(0,dp(44),1));
        paste=new IslandIconAction(c,"island_exchange_clipboard","Carregar texto copiado do Galaxy");
        paste.setOnClickListener(v->loadClipboard());header.addView(paste,new LayoutParams(dp(44),dp(44)));
        inbox=new IslandIconAction(c,"island_usb_files","Ver itens recebidos");
        inbox.setOnClickListener(v->openInbox.run());header.addView(inbox,new LayoutParams(dp(44),dp(44)));
        undo=new IslandIconAction(c,"island_exchange_undo","Desfazer traço");
        undo.setOnClickListener(v->sketchUndo());header.addView(undo,new LayoutParams(dp(44),dp(44)));
        clear=new IslandIconAction(c,"island_exchange_clear","Limpar desenho");
        clear.setOnClickListener(v->sketchClear());header.addView(clear,new LayoutParams(dp(44),dp(44)));
        send=new IslandIconAction(c,"island_exchange_send","Enviar ao PC");
        send.setOnClickListener(v->send());header.addView(send,new LayoutParams(dp(44),dp(44)));
        addView(header,new LayoutParams(-1,dp(44)));
        preview=label("",15);preview.setMaxLines(4);
        preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
        preview.setGravity(Gravity.CENTER_VERTICAL);preview.setPadding(dp(13),dp(9),dp(13),dp(9));
        addView(preview,new LayoutParams(-1,dp(90)));
        sketch=new SketchPad(c);
        int h=Math.min(228,Math.max(132,getResources().getConfiguration().screenHeightDp-176));
        addView(sketch,new LayoutParams(-1,dp(h)));
        preview.setOnClickListener(v->loadClipboard());
        preview.setContentDescription("Colar texto copiado");
        showPage(1);
    }
    private void feedback(String text){android.widget.Toast.makeText(getContext(),text,android.widget.Toast.LENGTH_SHORT).show();}
    private int dp(int x){return Math.round(getResources().getDisplayMetrics().density*x);}
    private TextView label(String s,int sp){TextView t=new TextView(getContext());t.setText(s);t.setTextSize(sp);return t;}
    private GradientDrawable surface(int fill,int border,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setStroke(dp(1),border);d.setCornerRadius(dp(r));return d;
    }
    void applyPalette(boolean light){this.light=light;
        final int text=light?IslandTheme.INK:0xfff0f4ff;
        title.setTextColor(text);preview.setTextColor(0xfff2f4f7);
        preview.setBackground(surface(Color.BLACK,0xff303238,14));
        sketch.setBackground(surface(0xfffffcf5,0xffe7e0d2,16));sketch.setClipToOutline(true);
        for(IslandIconAction icon:new IslandIconAction[]{send,paste,undo,clear,inbox})icon.setColorFilter(text);
    }
    void showPage(int selected){
        mode=selected;revision++;encoding=false;
        boolean drawing=selected==3;
        title.setText(drawing?"Rascunho":"Texto");
        sketch.setVisibility(drawing?VISIBLE:GONE);preview.setVisibility(drawing?GONE:VISIBLE);
        paste.setVisibility(drawing?GONE:VISIBLE);inbox.setVisibility(drawing?GONE:VISIBLE);
        undo.setVisibility(drawing?VISIBLE:GONE);clear.setVisibility(drawing?VISIBLE:GONE);
        preview.setText(textBytes==null?"":new String(textBytes,StandardCharsets.UTF_8));
        applyPalette(light);refreshActions();
    }
    void clearText(){revision++;encoding=false;textBytes=null;preview.setText("");}
    private void sketchUndo(){sketch.undo();refreshActions();}
    private void sketchClear(){sketch.clearInk();refreshActions();}
    private void refreshActions(){
        final boolean draft=mode==3;
        send.setEnabled(!encoding&&(draft?sketch.hasInk():textBytes!=null));
        send.setAlpha(send.isEnabled()?1f:.4f);
        undo.setEnabled(draft&&sketch.hasInk());undo.setAlpha(undo.isEnabled()?1f:.4f);
        clear.setEnabled(undo.isEnabled());clear.setAlpha(undo.getAlpha());
        sketch.changed=this::refreshActions;
    }
    private void loadClipboard(){
        ClipboardManager manager=getContext().getSystemService(ClipboardManager.class);
        ClipData clip=null;
        try{if(manager!=null)clip=manager.getPrimaryClip();}catch(RuntimeException ignored){}
        textBytes=null;
        if(clip!=null){
            android.os.PersistableBundle extra=clip.getDescription().getExtras();
            if(extra!=null&&extra.getBoolean("android.content.extra.IS_SENSITIVE",false)){
                preview.setText("Esse item foi marcado como sensível e não será enviado.");refreshActions();return;
            }
        }
        CharSequence entry=clip==null||clip.getItemCount()==0?null:clip.getItemAt(0).getText();
        if(entry==null||entry.length()==0){preview.setText("Não encontrei texto copiado. Copie um texto e tente de novo.");refreshActions();return;}
        if(entry.length()>65536){preview.setText("Texto maior que o limite de 64 KiB.");refreshActions();return;}
        byte[] bytes=entry.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>65536){preview.setText("Texto maior que o limite de 64 KiB.");refreshActions();return;}
        textBytes=bytes;preview.setText(entry.toString());refreshActions();
    }
    private void send(){
        if(mode==1&&textBytes!=null){
            if(sendHook.test("Dysland-texto.txt",textBytes)){
                textBytes=null;preview.setText("");
            } else feedback("No PC, toque em Receber texto.");
            refreshActions();return;
        }
        if(mode!=3||encoding||!sketch.hasInk())return;
        final int stamp=revision;
        final ArrayList<SketchPad.Line> snapshot=sketch.snapshot();
        encoding=true;refreshActions();
        final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(()->{
            byte[] png=null;Bitmap bitmap=null;
            try{
                bitmap=Bitmap.createBitmap(1024,550,Bitmap.Config.ARGB_8888);
                Canvas canvas=new Canvas(bitmap);canvas.drawColor(0xfffffcf5);
                SketchPad.drawInk(canvas,snapshot,1024,550);
                ByteArrayOutputStream output=new ByteArrayOutputStream();
                if(bitmap.compress(Bitmap.CompressFormat.PNG,100,output))png=output.toByteArray();
            }catch(RuntimeException unavailable){}finally{if(bitmap!=null)bitmap.recycle();}
            final byte[] ready=png;
            ui.post(()->{
                if(stamp!=revision||!isShown())return;
                encoding=false;refreshActions();
                if(ready==null){feedback("Não consegui preparar o PNG.");return;}
                if(!sendHook.test("Dysland-esboco.png",ready))feedback("No PC, toque em Receber arquivo.");

            });
        },"dysland-sketch-export").start();
    }

    private static final class SketchPad extends View {
        private static final int MAX_POINTS=30000, MAX_LINES=160;
        static final class Point {
            final float x,y,pressure;
            Point(float x,float y,float pressure){this.x=x;this.y=y;this.pressure=pressure;}
        }
        static final class Line {final ArrayList<Point> points=new ArrayList<>();}
        private final ArrayList<Line> ink=new ArrayList<>();
        private final Paint inkPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private Line active;
        private int points,pointer=-1;
        Runnable changed;
        SketchPad(Context c){super(c);setContentDescription("Área para desenhar");}
        boolean hasInk(){return !ink.isEmpty();}
        void undo(){if(!ink.isEmpty())points-=ink.remove(ink.size()-1).points.size();active=null;pointer=-1;invalidate();}
        void clearInk(){ink.clear();points=0;active=null;pointer=-1;invalidate();}
        ArrayList<Line> snapshot(){ArrayList<Line> copy=new ArrayList<>();for(Line line:ink){Line c=new Line();c.points.addAll(line.points);copy.add(c);}return copy;}
        private void add(float x,float y,float pressure){
            if(active==null||getWidth()==0||getHeight()==0||points>=MAX_POINTS)return;
            active.points.add(new Point(Math.max(0,Math.min(1,x/getWidth())),Math.max(0,Math.min(1,y/getHeight())),
                    Math.max(.08f,Math.min(1,pressure))));points++;
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                if(ink.size()>=MAX_LINES||points>=MAX_POINTS)return true;
                active=new Line();ink.add(active);pointer=e.getPointerId(0);
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            int i=e.findPointerIndex(pointer);
            if(i>=0&&(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_UP)){
                boolean pen=e.getToolType(i)==MotionEvent.TOOL_TYPE_STYLUS;
                for(int h=0;h<e.getHistorySize();h++)add(e.getHistoricalX(i,h),e.getHistoricalY(i,h),pen?e.getHistoricalPressure(i,h):.52f);
                add(e.getX(i),e.getY(i),pen?e.getPressure(i):.52f);
                invalidate();if(action==MotionEvent.ACTION_DOWN&&changed!=null)changed.run();
            }
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||
              (action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(e.getActionIndex())==pointer)){active=null;pointer=-1;}
            return true;
        }
        @Override protected void onDraw(Canvas c){super.onDraw(c);draw(c,ink,getWidth(),getHeight(),inkPaint);}
        static void drawInk(Canvas c,ArrayList<Line> lines,int w,int h){draw(c,lines,w,h,new Paint(Paint.ANTI_ALIAS_FLAG));}
        static void draw(Canvas c,ArrayList<Line> lines,int w,int h,Paint paint){
            paint.setColor(0xff172330);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            float scale=Math.max(1,Math.min(w,h)*.012f);
            for(Line line:lines){
                Point prev=null;
                for(Point next:line.points){
                    float px=next.x*w,py=next.y*h;
                    float stroke=scale*(.29f+.81f*next.pressure);
                    if(prev==null)c.drawCircle(px,py,stroke*.5f,paint);
                    else{paint.setStrokeWidth(stroke);c.drawLine(prev.x*w,prev.y*h,px,py,paint);}
                    prev=next;
                }
            }
        }
    }
}
