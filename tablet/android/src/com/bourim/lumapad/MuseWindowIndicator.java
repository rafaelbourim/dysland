package com.bourim.lumapad;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.List;

/** Opt-in indicator. Keeps only a boolean; does not read node text or record audio. */
public final class MuseWindowIndicator extends AccessibilityService {
    static final String PACKAGE = "com.facebook.aura";
    static boolean visible;
    static Runnable changed;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable check = this::refresh;

    @Override protected void onServiceConnected() { schedule(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e != null && (e.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                || e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)) schedule();
    }
    private void schedule() {
        handler.removeCallbacks(check);
        handler.postDelayed(check, 48);
    }
    private void refresh() {
        boolean open = false;
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            for (AccessibilityWindowInfo w : windows) {
                // Android can report a voice-interaction window as unknown (-1).
                if (w.getType() != -1 && w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                if (android.os.Build.VERSION.SDK_INT >= 33 && w.getDisplayId() != Display.DEFAULT_DISPLAY) continue;
                AccessibilityNodeInfo root = android.os.Build.VERSION.SDK_INT >= 33 ? w.getRoot(0) : w.getRoot();
                if (root == null) continue;
                try { if (PACKAGE.contentEquals(root.getPackageName() == null ? "" : root.getPackageName())) open = true; }
                finally { root.recycle(); }
                if (open) break;
            }
        } catch (RuntimeException ignored) { open = false; }
        setVisible(open);
    }
    private static void setVisible(boolean open) {
        if (visible == open) return;
        visible = open;
        android.util.Log.d("DyslandMuse", open ? "assistant_visible" : "assistant_closed");
        if (changed != null) changed.run();
    }
    @Override public void onInterrupt() { reset(); }
    @Override public boolean onUnbind(android.content.Intent intent) { reset(); return super.onUnbind(intent); }
    @Override public void onDestroy() { reset(); super.onDestroy(); }
    private void reset() { handler.removeCallbacks(check); setVisible(false); }
}