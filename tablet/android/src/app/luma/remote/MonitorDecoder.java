package app.luma.remote;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaCodecInfo;
import android.os.Build;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One decoder on the stream worker. Drops late frames rather than queueing a backlog. */
final class MonitorDecoder implements AutoCloseable {
    private final Surface target;
    private final Runnable ready;
    private final BiConsumer<Long,Long> presented;
    private final BiConsumer<Integer,Integer> size;
    private volatile MediaCodec codec;
    private byte[] sps,pps;
    private boolean needKey=true;
    private volatile boolean rendered;
    private long lastPts=-1;
    /** Three short, nonblocking probes after input goes idle, never periodic. */
    private static final int[] IDLE_PROBES_MS={8,16,24}; // cumulative 8, 24, 48 ms
    private final boolean usbIdleDrain;
    private ScheduledThreadPoolExecutor idleWorker;
    private ScheduledFuture<?> idleTask;
    private long idleGeneration;
    private int pendingOutput;
    private IOException idleFailure;
    private boolean closed;
    static final byte[] SC={0,0,0,1};

    MonitorDecoder(Surface target,Runnable ready,BiConsumer<Integer,Integer> size,BiConsumer<Long,Long> presented,boolean usbIdleDrain){
        this.target=target;this.ready=ready;this.size=size;this.presented=presented;this.usbIdleDrain=usbIdleDrain;
    }

    synchronized boolean video(MonitorWire.Packet p)throws IOException{
        failIfIdleDrainFailed();
        if(closed)throw new IOException("Monitor encerrado.");
        try{
            if(!target.isValid())throw new IOException("Superfície do Monitor indisponível.");
            MonitorWire.AnnexB n=MonitorWire.parseVideo(p);
            boolean changedSps=n.sps!=null&&sps!=null&&!Arrays.equals(n.sps,sps);
            if(changedSps||
               n.pps!=null&&pps!=null&&!Arrays.equals(n.pps,pps)){release();needKey=true;if(changedSps)pps=null;}
            if(n.sps!=null)sps=n.sps;
            if(n.pps!=null)pps=n.pps;
            boolean idr=false,hasVcl=false;
            for(byte[] b:n.samples){int kind=b[0]&31;if(kind==5)idr=true;if(kind==5||kind==1)hasVcl=true;}
            if(!hasVcl){drain(0);return !needKey;}
            if(needKey&&(!idr||sps==null||pps==null))return false;
            if(codec==null){
                int[] dimensions=MonitorAvcSize.read(sps);
                codec=createConfiguredCodec(dimensions);
                codec.setOnFrameRenderedListener((source,pts,nanos)->{
                    if(source==codec){if(!rendered){rendered=true;ready.run();}presented.accept(pts,nanos);}
                },new android.os.Handler(android.os.Looper.getMainLooper()));
                codec.start();
            }
            drain(0);
            int i=codec.dequeueInputBuffer(10000);
            if(i<0){needKey=true;return false;}
            ByteBuffer data=codec.getInputBuffer(i);
            if(data==null)throw new IOException("Sem buffer do decoder.");
            data.clear();
            for(byte[] b:n.samples){if(data.remaining()<SC.length+b.length)throw new IOException("Quadro maior que o buffer.");data.put(SC).put(b);}
            lastPts=Math.max(lastPts+1,System.nanoTime()/1000);
            codec.queueInputBuffer(i,0,data.position(),lastPts,idr?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
            if(usbIdleDrain&&pendingOutput<Integer.MAX_VALUE)pendingOutput++;
            needKey=false;drain(!rendered?10000:0);
            if(usbIdleDrain){cancelIdle();scheduleIdle(idleGeneration,0);}
            return true;
        }catch(IllegalArgumentException|IllegalStateException e){throw new IOException("O dispositivo não decodificou este Monitor.",e);}
    }

    private MediaFormat makeFormat(int[] dimensions,boolean lowLatency){
        MediaFormat f=MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,dimensions[0],dimensions[1]);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,MonitorWire.MAX_VIDEO);
        f.setByteBuffer("csd-0",withStart(sps));f.setByteBuffer("csd-1",withStart(pps));
        if(lowLatency)f.setInteger(MediaFormat.KEY_LOW_LATENCY,1);
        return f;
    }
    private static String lowLatencyComponent(MediaCodec selected){
        try{
            MediaCodecInfo info=selected.getCodecInfo();
            if(info.isEncoder()||!info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency))return null;
            String component=selected.getName();
            return component==null||component.isEmpty()?null:component;
        }catch(IllegalArgumentException|IllegalStateException notAdvertised){
            return null;
        }
    }
    private MediaCodec createConfiguredCodec(int[] dimensions)throws IOException{
        MediaCodec selected=MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        try{
            String component=usbIdleDrain&&Build.VERSION.SDK_INT>=30?lowLatencyComponent(selected):null;
            if(component!=null){
                try{
                    selected.configure(makeFormat(dimensions,true),target,null,0);
                    MediaCodec configured=selected;selected=null;return configured;
                }catch(IllegalArgumentException|IllegalStateException refused){
                    MediaCodec rejected=selected;selected=null;rejected.release();
                    if(!target.isValid())throw new IOException("Superfície do Monitor indisponível.",refused);
                    // Do not switch to a different codec or retry with submitted input.
                    selected=MediaCodec.createByCodecName(component);
                }
            }
            selected.configure(makeFormat(dimensions,false),target,null,0);
            MediaCodec configured=selected;selected=null;return configured;
        }finally{if(selected!=null)selected.release();}
    }

    private static ByteBuffer withStart(byte[] n){
        ByteBuffer b=ByteBuffer.allocate(n.length+SC.length);b.put(SC).put(n);b.flip();return b;
    }
    private void drain(long timeout){
        if(codec==null)return;
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        for(int i=0;i<12;i++){
            int n=codec.dequeueOutputBuffer(info,timeout);timeout=0;
            if(n==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                MediaFormat f=codec.getOutputFormat();
                int w=f.getInteger(MediaFormat.KEY_WIDTH),h=f.getInteger(MediaFormat.KEY_HEIGHT);
                if(f.containsKey("crop-right")&&f.containsKey("crop-left"))w=f.getInteger("crop-right")-f.getInteger("crop-left")+1;
                if(f.containsKey("crop-bottom")&&f.containsKey("crop-top"))h=f.getInteger("crop-bottom")-f.getInteger("crop-top")+1;
                if(w>0&&h>0&&w<=4096&&h<=4096)size.accept(w,h);
            }else if(n>=0){
                boolean frame=info.size>0;
                codec.releaseOutputBuffer(n,frame);
                if(frame&&pendingOutput>0)pendingOutput--;
            }else return;
        }
    }
    synchronized void heartbeat()throws IOException{
        failIfIdleDrainFailed();
        if(usbIdleDrain&&!closed&&codec!=null&&pendingOutput>0){
            try{drain(0);}catch(IllegalStateException e){throw new IOException("Saída do decoder indisponível.",e);}
        }
    }

    private void failIfIdleDrainFailed()throws IOException{
        if(idleFailure!=null)throw idleFailure;
    }
    private void cancelIdle(){
        idleGeneration++;
        if(idleTask!=null){idleTask.cancel(false);idleTask=null;}
    }
    private void scheduleIdle(long generation,int probe){
        if(closed||codec==null||pendingOutput==0||probe==IDLE_PROBES_MS.length)return;
        if(idleWorker==null){
            idleWorker=new ScheduledThreadPoolExecutor(1,r->{
                Thread t=new Thread(r,"dysland-usb-decode-tail");t.setDaemon(true);return t;
            });
            idleWorker.setRemoveOnCancelPolicy(true);
        }
        idleTask=idleWorker.schedule(()->drainIdle(generation,probe),IDLE_PROBES_MS[probe],TimeUnit.MILLISECONDS);
    }
    private synchronized void drainIdle(long generation,int probe){
        if(generation!=idleGeneration||closed)return;
        idleTask=null;
        if(codec==null||pendingOutput==0)return;
        try{
            drain(0);
            scheduleIdle(generation,probe+1);
        }catch(IllegalArgumentException|IllegalStateException e){
            idleFailure=new IOException("Saída do decoder indisponível.",e);
            cancelIdle();
        }
    }
    private void release(){
        cancelIdle();pendingOutput=0;
        MediaCodec old=codec;codec=null;if(old!=null)old.release();
    }
    @Override public synchronized void close(){
        closed=true;
        try{release();}finally{if(idleWorker!=null)idleWorker.shutdownNow();}
    }
}
