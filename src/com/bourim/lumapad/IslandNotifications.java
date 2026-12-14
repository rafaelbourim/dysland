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
 * notification pings. No notification body, title, sender, or actionable intent is read.
 */
public final class IslandNotifications extends NotificationListenerService {
    private static final String PREFS = "island_opt_in";
    private static final String KEY = "ping_package_v2";
    static final String ALL = "*";
    private static volatile String lastPackage;
    private static volatile long lastAt;

    /** Empty disables notices. ALL receives generic notices across apps when Android permission is granted. */
    public static void setPreviewPackage(Context context, String packageName) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY, packageName == null ? "" : packageName).apply();
        clear();
    }

    public static String getPreviewPackage(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY, ALL);
    }

    public static String recentPreviewPackage(Context context) {
        String p = lastPackage;
        String mode=getPreviewPackage(context);
        return p!=null && (ALL.equals(mode)||p.equals(mode)) && SystemClock.elapsedRealtime()-lastAt<=7000 ? p:null;
    }

    public static void clear() { lastPackage = null; lastAt = 0L; }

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
        lastAt = SystemClock.elapsedRealtime();
        lastPackage = incoming;
    }
}
