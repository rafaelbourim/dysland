package com.bourim.lumapad;

import android.app.Activity;
import android.app.KeyguardManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.Toast;

/** Non-exported, empty foreground host for the public Activity.showAssist API. */
public final class AssistantGestureActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean attempted, requested;
    private final Runnable timeout=()->{
        if(!requested&&!isFinishing())warn();
        dismiss();
    };

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        if(Build.VERSION.SDK_INT>=34){
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN,0,0);
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE,0,0);
        }else overridePendingTransition(0,0);
        main.postDelayed(timeout,650L);
    }

    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused&&!attempted&&!isFinishing())getWindow().getDecorView().post(this::requestAssist);
        if(!focused&&requested)dismiss();
    }

    private void requestAssist(){
        if(attempted||isFinishing()||!hasWindowFocus())return;
        KeyguardManager lock=getSystemService(KeyguardManager.class);
        if(lock!=null&&lock.isKeyguardLocked()){dismiss();return;}
        attempted=true;
        try {requested=showAssist(null);}catch(RuntimeException unavailable){requested=false;}
        android.util.Log.i("DyslandAssist",requested?"System assistant requested":"System assistant unavailable");
        if(!requested){warn();dismiss();return;}
        main.removeCallbacks(timeout);
        main.postDelayed(timeout,270L);
    }

    private void warn(){Toast.makeText(this,"O assistente padrão não respondeu.",Toast.LENGTH_SHORT).show();}
    private void dismiss(){
        if(isFinishing())return;
        finish();
        if(Build.VERSION.SDK_INT<34)overridePendingTransition(0,0);
    }
    @Override public void onDestroy(){main.removeCallbacksAndMessages(null);super.onDestroy();}
}