package com.bourim.lumapad;

import android.os.SystemClock;

/** Main-thread session status. Does not hold a context after a session ends. */
public final class ConnectionIslandStatus {
    private static Object monitorOwner, keyboardOwner;
    private static Runnable monitorStop;
    private static String monitorPhase, keyboardPhase;
    private static final RenderedCadence cadence = new RenderedCadence();
    private ConnectionIslandStatus() {}
    public static void monitor(Object owner, String phase, Runnable stop) {
        if (monitorOwner != owner || !"Conectado".equals(phase)) cadence.reset();
        monitorOwner=owner; monitorPhase=phase; monitorStop=stop;
    }
    public static void rendered(Object owner, long pts, long surfaceNanos) {
        if (owner==monitorOwner && "Conectado".equals(monitorPhase))
            cadence.record(pts,surfaceNanos);
    }
    public static void endMonitor(Object owner) {
        if(owner!=monitorOwner)return;
        monitorOwner=null; monitorStop=null; monitorPhase=null; cadence.reset();
    }
    public static void keyboard(Object owner,String phase){
        keyboardOwner=owner; keyboardPhase=phase;
    }
    public static void endKeyboard(Object owner){
        if(owner==keyboardOwner){keyboardOwner=null;keyboardPhase=null;}
    }
    public static String compactLabel(){
        return monitorPhase!=null ? "Monitor: "+monitorPhase
             : keyboardPhase!=null ? "Teclado: "+keyboardPhase : null;
    }
    public static String keyboardLabel(){
        return keyboardPhase==null?"Teclado":"Teclado: "+keyboardPhase;
    }
    public static String monitorLabel(){
        if(monitorPhase==null)return null;
        if(!"Conectado".equals(monitorPhase))return monitorPhase;
        int fps=cadence.fps(System.nanoTime());
        return fps<0?"Conectado · medindo FPS"
                    :fps==0?"Conectado · sem quadros recentes"
                    : "Conectado · "+fps+" FPS";
    }
    public static boolean canDisconnect(){return monitorStop!=null;}
    public static void disconnectMonitor(){Runnable stop=monitorStop;if(stop!=null)stop.run();}
}