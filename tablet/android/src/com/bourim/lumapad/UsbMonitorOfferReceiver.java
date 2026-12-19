package com.bourim.lumapad;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

public final class UsbMonitorOfferReceiver extends BroadcastReceiver {
    private static final String OFFER = "com.bourim.lumapad.action.OFFER_USB";
    private static final String CLEAR = "com.bourim.lumapad.action.CLEAR_USB";
    private static final long TTL = 90_000;
    private static Offer pending;
    private static String claimedId;
    private static long claimedUntil;

    private static final class Offer {
        final String port, id, fingerprint, code;
        final long updated;
        Offer(String port, String id, String fingerprint, String code, long now) {
            this.port = port; this.id = id; this.fingerprint = fingerprint; this.code = code; updated = now;
        }
    }
    private static boolean hex(String value, int size) {
        return value != null && value.length() == size && value.matches("[0-9a-f]+");
    }
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !isOrderedBroadcast()) return;
        String action = intent.getAction();
        try {
            if (CLEAR.equals(action)) {
                String id = intent.getStringExtra("usb_id");
                if (hex(id,32) && clear(id)) setResultCode(28);
                return;
            }
            if (!OFFER.equals(action)) return;
            String port = intent.getStringExtra("usb_port"), id = intent.getStringExtra("usb_id");
            String pin = intent.getStringExtra("usb_fingerprint"), code = intent.getStringExtra("usb_code");
            intent.removeExtra("usb_code");
            if (!hex(id,32) || !hex(pin,64) || !hex(code,64) || port == null || !port.matches("[0-9]{5}")) return;
            int number = Integer.parseInt(port);
            if (number < 49152 || number > 65535) return;
            save(new Offer(port,id,pin,code,SystemClock.elapsedRealtime()));
            setResultCode(28);
        } catch (RuntimeException ignored) {
            // Incomplete or malformed extras never create an offer.
        }
    }

    private static synchronized void save(Offer offer) {
        if (offer.id.equals(claimedId) && offer.updated < claimedUntil) return;
        pending = offer;
    }
    private static synchronized boolean clear(String id) {
        if (pending != null && id.equals(pending.id)) { pending = null; return true; }
        return id.equals(claimedId);
    }
    static synchronized boolean available() {
        if (pending != null && SystemClock.elapsedRealtime() - pending.updated >= TTL) pending = null;
        return pending != null;
    }
    public static synchronized Intent take(Context context) {
        if (!available()) return null;
        Offer offer = pending; pending = null;
        claimedId = offer.id;
        claimedUntil = SystemClock.elapsedRealtime() + TTL;
        return new Intent(context, app.luma.remote.MonitorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("inline_host","127.0.0.1")
            .putExtra("inline_port",offer.port)
            .putExtra("inline_id",offer.id)
            .putExtra("inline_fingerprint",offer.fingerprint)
             .putExtra("inline_usb_code",offer.code)
            .putExtra("inline_usb_accepted_until",offer.updated+TTL);
    }
}
