package com.bourim.lumapad;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;
import android.provider.Settings;

/** Restore only the island, using the Android lifecycle and the user's saved choice. */
public final class IslandStartup extends BroadcastReceiver {
    static final String PREFS="island.lifecycle", ENABLED="enabled";
    static boolean wanted(Context context){
        return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean(ENABLED,true);
    }
    static void setWanted(Context context, boolean value) {
        // Persist the explicit choice before stopping so even a prompt reboot respects it.
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putBoolean(ENABLED,value).commit();
    }
    static boolean canRestore(Context context){
        UserManager user=context.getSystemService(UserManager.class);
        return user!=null&&user.isUserUnlocked()&&wanted(context)&&Settings.canDrawOverlays(context);
    }
    static void restore(Context context){
        if(IslandService.isRunning()||!canRestore(context))return;
        try{context.startForegroundService(new Intent(context,IslandService.class));}
        catch(IllegalStateException|SecurityException ignored){/* Restore on visible app launch if Android declines. */}
    }
    @Override public void onReceive(Context context,Intent event){
        if(event==null)return;
        String action=event.getAction();
        if(Intent.ACTION_BOOT_COMPLETED.equals(action)||Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)){
            restore(context);
        }
    }
}
