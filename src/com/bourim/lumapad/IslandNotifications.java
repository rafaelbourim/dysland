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
    private static final String KEY = "ping_package";
    private static volatile String lastPackage;
    private static volatile long lastAt;

    /** Null or empty disables previews. The caller presents a user-picked app, never a wildcard. */
    public static void setPreviewPackage(Context context, String packageName) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY, packageName == null ? "" : packageName).apply();
        clear();
    }

    public static String getPreviewPackage(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY, "");
    }

    public static String recentPreviewPackage(Context context) {
        String p = lastPackage;
        return p != null && p.equals(getPreviewPackage(context))
                && SystemClock.elapsedRealtime() - lastAt <= 7000 ? p : null;
    }

    public static void clear() { lastPackage = null; lastAt = 0L; }

    @Override public void onListenerDisconnected() { clear(); }

    @Override public void onNotificationPosted(StatusBarNotification event) {
        if (event == null || !IslandService.isRunning()) return;
        String own = getPackageName();
        String incoming = event.getPackageName();
        if (own.equals(incoming) || !incoming.equals(getPreviewPackage(this))) return;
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
