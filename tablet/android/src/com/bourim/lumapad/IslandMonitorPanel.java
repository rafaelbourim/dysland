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
    private final TextView status, name, liveStatus;
    private final IslandIconAction connect,edit,back;
    private final EditText address, port, identity, fingerprint;
    private boolean showForm;
    private boolean lastUsb;
    private String appliedConnectAction;
    private final Runnable offerClock = new Runnable(){
        @Override public void run() {
            boolean ready = UsbMonitorOfferReceiver.available();
            if (isShown()) {
                if (ready != lastUsb) refresh();
                refreshSession();
            }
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
        back=new IslandIconAction(c,"island_keyboard_back","Voltar ao player");
        back.setOnClickListener(v->hooks.back());
        header.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        name=label("Monitor",15);name.setTypeface(Typeface.create("sans-serif-medium",0));name.setSingleLine(true);
        header.addView(name,new LinearLayout.LayoutParams(0,dp(44),1));
        edit=new IslandIconAction(c,"island_connection_options","Outras conexões");
        connect=new IslandIconAction(c,"monitor","Conectar monitor por USB");
        connect.setOnClickListener(v->launch());
        header.addView(edit,new LinearLayout.LayoutParams(dp(44),dp(44)));
        header.addView(connect,new LinearLayout.LayoutParams(dp(44),dp(44)));
        addView(header);
        liveStatus=label("",12);liveStatus.setVisibility(GONE);addView(liveStatus);
        status=label("",12);status.setTextColor(0xffb2c7d5);status.setVisibility(GONE);addView(status);
        ScrollView pane=new ScrollView(c);pane.setFillViewport(false);
        form=new LinearLayout(c);form.setOrientation(VERTICAL);pane.addView(form);
        address=field("Endereço do PC",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        port=field("Porta do Monitor",InputType.TYPE_CLASS_NUMBER);
        identity=field("ID do host (32 caracteres)",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        fingerprint=field("Impressão digital SHA-256",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        addView(pane,new LinearLayout.LayoutParams(-1,dp(160)));pane.setVisibility(GONE);
        edit.setOnClickListener(v->{showForm=!showForm;pane.setVisibility(showForm?VISIBLE:GONE);refresh();hooks.editing(showForm);});
        refresh();
    }
    void applyPalette(boolean light){
        int ink=light?IslandTheme.INK:Color.WHITE;
        name.setTextColor(ink);
        liveStatus.setTextColor(light?IslandTheme.DARK_SECONDARY:0xffb2c7d5);
        for(IslandIconAction button:new IslandIconAction[]{back,connect,edit})button.setColorFilter(ink);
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
        lastUsb=UsbMonitorOfferReceiver.available();
        status.setVisibility(GONE);
        status.setText("");
        edit.icon(showForm?"island_connection_close":"island_connection_options",showForm?"Fechar outras conexões":"Outras conexões");
        refreshSession();
    }
    private void refreshSession(){
        String value=ConnectionIslandStatus.monitorLabel();
        liveStatus.setVisibility(value==null?GONE:VISIBLE);
        if(value!=null&&!android.text.TextUtils.equals(liveStatus.getText(),value))liveStatus.setText(value);
        boolean disconnect=ConnectionIslandStatus.canDisconnect();
        String action=disconnect?"stop":showForm?"lan":"usb";
        if(action.equals(appliedConnectAction))return;
        appliedConnectAction=action;
        if(disconnect)connect.icon("island_connection_close","Desconectar monitor");
        else connect.icon("monitor",showForm?"Conectar ao PC":"Conectar monitor por USB");
    }
    private void launch(){
        if(ConnectionIslandStatus.canDisconnect()){ConnectionIslandStatus.disconnectMonitor();refreshSession();return;}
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
                status.setVisibility(VISIBLE);status.setText("Confira os dados da conexão.");return;
            }
            i.putExtra("inline_host",h).putExtra("inline_port",p).putExtra("inline_id",id).putExtra("inline_fingerprint",fp);
        }
        hooks.open(i);
    }
}
