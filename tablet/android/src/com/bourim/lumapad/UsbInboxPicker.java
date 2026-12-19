package com.bourim.lumapad;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import java.util.function.BiConsumer;

/** Internal bridge only; the actual UI belongs to Android's document picker. */
public final class UsbInboxPicker extends Activity {
    private static long next;
    private static long pending;
    private static BiConsumer<Uri,Integer> callback;
    static boolean open(android.content.Context c, Intent action, BiConsumer<Uri,Integer> cb) {
        if(callback!=null)return false;
        long token=++next;pending=token;callback=cb;
        try{
            c.startActivity(new Intent(c,UsbInboxPicker.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("token",token).putExtra("saf",action));
            return true;
        }catch(RuntimeException e){callback=null;pending=0;return false;}
    }
    static void cancel(){callback=null;pending=0;}
    private long token;
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        token=getIntent().getLongExtra("token",0);
        if(token==0||token!=pending){finish();return;}
        if(saved!=null)return;
        Intent saf=getIntent().getParcelableExtra("saf");
        if(saf==null){deliver(null,0);return;}
        try{startActivityForResult(saf,1);}
        catch(RuntimeException e){deliver(null,0);}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        Uri uri=request==1&&result==RESULT_OK&&data!=null?data.getData():null;
        int acquired=0;
        if(uri!=null&&token==pending&&"content".equals(uri.getScheme())){
            int flags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            for(android.content.UriPermission p:getContentResolver().getPersistedUriPermissions()){
                if(uri.equals(p.getUri())){
                    if(p.isReadPermission())flags &= ~Intent.FLAG_GRANT_READ_URI_PERMISSION;
                    if(p.isWritePermission())flags &= ~Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                }
            }
            try{if(flags!=0){getContentResolver().takePersistableUriPermission(uri,flags);acquired=flags;}}
            catch(SecurityException unpersistable){uri=null;}
        }else uri=null;
        deliver(uri,acquired);
    }
    private void deliver(Uri uri,int flags){
        if(token==pending){BiConsumer<Uri,Integer> cb=callback;callback=null;pending=0;if(cb!=null)cb.accept(uri,flags);}
        finish();
    }
}