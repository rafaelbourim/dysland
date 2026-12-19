package com.bourim.lumapad;

import android.content.*;
import android.os.SystemClock;

public final class UsbInputOfferReceiver extends BroadcastReceiver {
    static final long TTL=90000;
    static final String ACTION="com.bourim.lumapad.action.";
    private static Offer pending;
    private static String claimed;
    private static long claimedUntil;
    static final class Offer {
        final String id,pin,token;
        final long expires;
        Offer(String i,String p,String t,long e){id=i;pin=p;token=t;expires=e;}
    }
    private static boolean hex(String s,int n){return s!=null&&s.length()==n&&s.matches("[0-9a-f]+");}
    private static synchronized boolean fresh(){if(pending!=null&&SystemClock.elapsedRealtime()>=pending.expires)pending=null;return pending!=null;}
    static synchronized boolean available(){return fresh();}
    static synchronized Offer take(){
        if(!fresh())return null;
        Offer o=pending;pending=null;claimed=o.id;claimedUntil=o.expires;return o;
    }
    @Override public void onReceive(Context context,Intent intent){
        if(intent==null||!isOrderedBroadcast())return;
        try{
            String action=intent.getAction(), id=intent.getStringExtra("usb_id");
            if(!hex(id,32))return;
            synchronized(UsbInputOfferReceiver.class){
                if((ACTION+"CLEAR_INPUT_USB").equals(action)){
                    if(pending!=null&&id.equals(pending.id)){pending=null;setResultCode(29);}
                    else if(id.equals(claimed))setResultCode(29);
                }else if((ACTION+"OFFER_INPUT_USB").equals(action)){
                    String p=intent.getStringExtra("usb_fingerprint"),t=intent.getStringExtra("usb_code");
                    intent.removeExtra("usb_code");
                    if(!"59714".equals(intent.getStringExtra("usb_port"))||!hex(p,64)||!hex(t,64))return;
                    long now=SystemClock.elapsedRealtime();
                    if(!id.equals(claimed)||now>=claimedUntil)pending=new Offer(id,p,t,now+TTL);
                    setResultCode(29);
                }
            }
        }catch(RuntimeException ignored){}
    }
}
