package com.bourim.lumapad;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.*;
import android.widget.*;

final class IslandMonitorPanel extends LinearLayout {
    interface Host { void back(); void editing(boolean yes); void open(Intent launch); }
    private final Host hooks;
    private final android.content.SharedPreferences pairing;
    private final LinearLayout form;
    private final TextView status, connect, edit, name, back;
    private final EditText address, port, identity, fingerprint;
    private boolean showForm;
    private boolean lastUsb;
    private final Runnable offerClock = new Runnable(){
        @Override public void run() {
            boolean ready = UsbMonitorOfferReceiver.available();
            if (isShown() && ready != lastUsb) refresh();
            if (isAttachedToWindow()) postDelayed(this,850);
        }
    };
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();post(offerClock);}
    @Override protected void onDetachedFromWindow(){removeCallbacks(offerClock);super.onDetachedFromWindow();}
    @Override protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);
        if (visibility==VISIBLE && status!=null) refresh();
    }
    IslandMonitorPanel(Context c, Host h) {
        super(c);hooks=h;setOrientation(VERTICAL);setPadding(dp(7),dp(3),dp(7),dp(6));
        pairing=c.getSharedPreferences("monitor_pair_v1",Context.MODE_PRIVATE);
        LinearLayout header=new LinearLayout(c);header.setGravity(Gravity.CENTER_VERTICAL);
        name=label("Monitor do PC",15);name.setTypeface(Typeface.create("sans-serif-medium",0));
        header.addView(name,new LinearLayout.LayoutParams(0,dp(40),1));
        back=label("‹",24);back.setGravity(Gravity.CENTER);back.setContentDescription("Voltar ao player");
        back.setFocusable(true);back.setOnClickListener(v->hooks.back());header.addView(back,new LinearLayout.LayoutParams(dp(44),dp(40)));addView(header);
        status=label("",12);status.setTextColor(0xffb2c7d5);addView(status);
        ScrollView pane=new ScrollView(c);pane.setFillViewport(false);
        form=new LinearLayout(c);form.setOrientation(VERTICAL);pane.addView(form);
        address=field("Endereço do PC",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        port=field("Porta do Monitor",InputType.TYPE_CLASS_NUMBER);
        identity=field("ID do host (32 caracteres)",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        fingerprint=field("Impressão digital SHA-256",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        addView(pane,new LinearLayout.LayoutParams(-1,dp(160)));pane.setVisibility(GONE);
        LinearLayout actions=new LinearLayout(c);actions.setGravity(Gravity.CENTER_VERTICAL);
        edit=label("",13);edit.setGravity(Gravity.CENTER);edit.setFocusable(true);
        edit.setOnClickListener(v->{showForm=!showForm;pane.setVisibility(showForm?VISIBLE:GONE);refresh();hooks.editing(showForm);});
        connect=label("Conectar",13);connect.setGravity(Gravity.CENTER);connect.setFocusable(true);connect.setOnClickListener(v->launch());
        actions.addView(edit,new LinearLayout.LayoutParams(0,dp(44),1));actions.addView(connect,new LinearLayout.LayoutParams(0,dp(44),1));
        addView(actions);refresh();
    }
    void applyPalette(boolean light){
        int ink=light?IslandTheme.INK:Color.WHITE;
        for(TextView button:new TextView[]{name,back,connect,edit})button.setTextColor(ink);
        status.setTextColor(light?IslandTheme.DARK_SECONDARY:0xffb2c7d5);
        for(EditText field:new EditText[]{address,port,identity,fingerprint}){
            field.setTextColor(ink);
            field.setHintTextColor(light?IslandTheme.DARK_SECONDARY:0xffa4b3bf);
        }
    }
    private TextView label(String s,int size){TextView t=new TextView(getContext());t.setText(s);t.setTextSize(size);t.setTextColor(Color.WHITE);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
    private EditText field(String hint,int input){EditText e=new EditText(getContext());e.setTextSize(13);e.setSingleLine(true);e.setInputType(input);e.setHint(hint);e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);e.setTextColor(Color.WHITE);e.setHintTextColor(0xffa4b3bf);form.addView(e,new LinearLayout.LayoutParams(-1,dp(40)));return e;}
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    void reload(){
        showForm=false;((View)form.getParent()).setVisibility(GONE);clearFocus();
        address.setText(pairing.getString("host",""));port.setText(pairing.getString("port","43971"));
        identity.setText(pairing.getString("id",""));fingerprint.setText(pairing.getString("fingerprint",""));refresh();
    }
    private void refresh(){
        boolean paired=pairing.getBoolean("verified",false);
        lastUsb=UsbMonitorOfferReceiver.available();
        if(!showForm){
            status.setText(lastUsb?"Monitor USB disponível neste Galaxy.":"Conecte o Galaxy ao PC para usar o Monitor USB.");
            edit.setText("Outras conexões");
            connect.setVisibility(VISIBLE);
            connect.setText("Conectar por USB");
            return;
        }
        status.setText(showForm?"Use os dados exibidos pelo serviço de Monitor do PC.":paired?"PC pareado. Abra a tela para reconectar.":"Nenhum PC pareado.");
        edit.setText(showForm?"Cancelar":paired?"Editar par":"Parear PC");
        connect.setVisibility(showForm||paired?VISIBLE:GONE);
        connect.setText(showForm?"Conectar":"Abrir tela");
    }
    private void launch(){
        if(!showForm){
            Intent launchUsb=new Intent(getContext(),app.luma.remote.MonitorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("island_usb_gesture_at",android.os.SystemClock.elapsedRealtime());
            hooks.open(launchUsb);
            return;
        }
        Intent i=new Intent(getContext(),app.luma.remote.MonitorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if(showForm){
            String h=address.getText().toString().trim(),p=port.getText().toString().trim(),
                    id=identity.getText().toString().trim(),fp=fingerprint.getText().toString().trim().replace(":","");
            boolean portOk=false;try{int n=Integer.parseInt(p);portOk=n>=1&&n<=65535;}catch(NumberFormatException ignored){}
            if(h.isEmpty()||!portOk||!id.matches("[a-fA-F0-9]{32}")||!fp.matches("[a-fA-F0-9]{64}")){
                status.setText("Confira endereço, porta, ID de 32 e impressão de 64 caracteres.");return;
            }
            i.putExtra("inline_host",h).putExtra("inline_port",p).putExtra("inline_id",id).putExtra("inline_fingerprint",fp);
        }
        hooks.open(i);
    }
}
