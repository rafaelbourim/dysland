package com.bourim.lumapad;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class ReverseMonitorPairing extends BroadcastReceiver {
    static final int PORT = 39084;
    static final String PREFIX = "com.bourim.lumapad.action.";
    private static final String KEY = "proof";
    static String proof(Context context) {
        return context.getSharedPreferences("reverse_monitor_usb", Context.MODE_PRIVATE).getString(KEY, "");
    }
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !isOrderedBroadcast()) return;
        if (Build.VERSION.SDK_INT >= 34) {
            int sender = getSentFromUid();
            // Explicit ADB shell broadcasts can withhold identity on some builds.
            // The manifest requires the platform DUMP permission even then.
            if (sender >= 0 && sender != 2000 && sender != Process.SYSTEM_UID) return;
        }
        String incoming = intent.getStringExtra(KEY);
        intent.removeExtra(KEY);
        if (incoming == null || !incoming.matches("[0-9a-f]{64}")) return;
        String action = intent.getAction();
        if ((PREFIX + "PAIR_REVERSE_USB").equals(action)) {
            if (context.getSharedPreferences("reverse_monitor_usb", Context.MODE_PRIVATE)
                    .edit().putString(KEY, incoming).commit()) setResultCode(29);
        } else if ((PREFIX + "CLEAR_REVERSE_USB").equals(action)
                && MessageDigest.isEqual(proof(context).getBytes(StandardCharsets.US_ASCII),
                                         incoming.getBytes(StandardCharsets.US_ASCII))) {
            if (context.getSharedPreferences("reverse_monitor_usb", Context.MODE_PRIVATE)
                    .edit().remove(KEY).commit()) setResultCode(29);
        }
    }
}
