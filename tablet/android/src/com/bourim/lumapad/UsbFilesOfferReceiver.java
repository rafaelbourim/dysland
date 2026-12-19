package com.bourim.lumapad;
import android.content.*;
import android.os.SystemClock;
public final class UsbFilesOfferReceiver extends BroadcastReceiver {
    static final String PREFIX="com.bourim.lumapad.action.";
    static Offer pending;
    static final class Offer{
        final String id,pin,code,direction;final long until;
        Offer(String i,String p,String c,String d){id=i;pin=p;code=c;direction=d;until=SystemClock.elapsedRealtime()+90000;}
    }
    static synchronized Offer peek(){if(pending!=null&&SystemClock.elapsedRealtime()>=pending.until)pending=null;return pending;}
    static synchronized Offer claim(Offer expected){if(peek()!=expected)return null;pending=null;return expected;}
    static boolean hex(String v,int n){return v!=null&&v.length()==n&&v.matches("[0-9a-f]+");}
    @Override public void onReceive(Context context,Intent i){
        if(i==null||!isOrderedBroadcast())return;
        try{
            String id=i.getStringExtra("usb_id");
            if(!hex(id,32))return;
            synchronized(UsbFilesOfferReceiver.class){
                if((PREFIX+"CLEAR_FILES_USB").equals(i.getAction())){
                    if(peek()!=null&&pending.id.equals(id))pending=null;
                }else if((PREFIX+"OFFER_FILES_USB").equals(i.getAction())){
                    String p=i.getStringExtra("usb_fingerprint"),c=i.getStringExtra("usb_code"),d=i.getStringExtra("usb_direction");
                    i.removeExtra("usb_code");
                    if(!"59715".equals(i.getStringExtra("usb_port"))||!hex(p,64)||!hex(c,64)||!("send".equals(d)||"receive".equals(d)))return;
                    pending=new Offer(id,p,c,d);
                }else return;
                setResultCode(30);
            }
        }catch(RuntimeException ignored){}
    }
}
