package com.bourim.lumapad;

import android.app.KeyguardManager;
import android.app.Notification;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * The Android system grants this role explicitly for MediaSessionManager and optional
 * notification pings. A title/body is read in memory only on the user's tap while unlocked.
 */
public final class IslandNotifications extends NotificationListenerService {
    private static final String PREFS = "island_opt_in";
    private static final String KEY = "ping_package_v2";
    static final String ALL = "*";
    private static final java.util.concurrent.atomic.AtomicLong cueSequence=new java.util.concurrent.atomic.AtomicLong();
    static final class Cue {
        final long sequence=cueSequence.incrementAndGet();
        final String pkg;final long at;private final Notification notification;
        Cue(String p,long t,Notification n){pkg=p;at=t;notification=n;}
    }
    private static volatile Cue latest;

    /** Empty disables notices. ALL receives generic notices across apps when Android permission is granted. */
    public static void setPreviewPackage(Context context, String packageName) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY, packageName == null ? "" : packageName).apply();
        clear();
    }

    public static String getPreviewPackage(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY, ALL);
    }

    static Cue recent(Context context) {
        Cue cue=latest;
        String mode=getPreviewPackage(context);
        return cue!=null&&(ALL.equals(mode)||cue.pkg.equals(mode))&&SystemClock.elapsedRealtime()-cue.at<=6500?cue:null;
    }
    static boolean unlocked(Context c){
        KeyguardManager lock=c.getSystemService(KeyguardManager.class);
        PowerManager power=c.getSystemService(PowerManager.class);
        return lock!=null&&!lock.isKeyguardLocked()&&power!=null&&power.isInteractive();
    }
    static String[] expand(Context c,Cue cue){
        if(cue==null||recent(c)!=cue||!unlocked(c))return null;
        Notification n=cue.notification;
        if(n==null||n.extras==null||n.visibility==Notification.VISIBILITY_SECRET)return null;
        String title=safe(n.extras.getCharSequence(Notification.EXTRA_TITLE),110);
        CharSequence big=n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        String body=safe(big!=null?big:n.extras.getCharSequence(Notification.EXTRA_TEXT),520);
        String low=(title+" "+body).toLowerCase(java.util.Locale.ROOT);
        if(low.matches("(?s).*(código de verificação|codigo de verificacao|verification code|one.?time code|one.?time password|código de segurança|authentication code|senha temporária).*"))return null;
        return new String[]{title,body};
    }
    private static String safe(CharSequence text,int cap){
        if(text==null)return "";
        String s=text.toString().replaceAll("[\\p{Cntrl}&&[^\\n\\t]]","").replaceAll("[\\u202A-\\u202E\\u2066-\\u2069]","").trim();
        return s.length()>cap?s.substring(0,cap)+"…":s;
    }
    public static void clear() { latest=null; }

    @Override public void onListenerDisconnected() { clear(); }

    @Override public void onNotificationPosted(StatusBarNotification event) {
        if (event == null || !IslandService.isRunning()) return;
        String own = getPackageName();
        String incoming = event.getPackageName();
        String mode=getPreviewPackage(this);
        if (incoming==null || own.equals(incoming) || !(ALL.equals(mode)||incoming.equals(mode))) return;
        KeyguardManager guard = getSystemService(KeyguardManager.class);
        PowerManager power = getSystemService(PowerManager.class);
        if (guard == null || guard.isKeyguardLocked() || power == null || !power.isInteractive()) return;
        Notification n = event.getNotification();
        if (n == null || event.isOngoing() || n.visibility == Notification.VISIBILITY_SECRET
                || Notification.CATEGORY_CALL.equals(n.category)
                || Notification.CATEGORY_SYSTEM.equals(n.category)
                || Notification.CATEGORY_SERVICE.equals(n.category)
                || Notification.CATEGORY_ERROR.equals(n.category)
                || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        latest=new Cue(incoming,SystemClock.elapsedRealtime(),n);
    }
}
