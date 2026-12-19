package app.luma.remote;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.BiConsumer;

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
    static final byte[] SC={0,0,0,1};

    MonitorDecoder(Surface target,Runnable ready,BiConsumer<Integer,Integer> size,BiConsumer<Long,Long> presented){
        this.target=target;this.ready=ready;this.size=size;this.presented=presented;
    }

    boolean video(MonitorWire.Packet p)throws IOException{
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
                MediaFormat f=MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,dimensions[0],dimensions[1]);
                f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,MonitorWire.MAX_VIDEO);
                f.setByteBuffer("csd-0",withStart(sps));f.setByteBuffer("csd-1",withStart(pps));
                codec=MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                codec.configure(f,target,null,0);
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
            needKey=false;drain(!rendered?10000:0);
            return true;
        }catch(IllegalArgumentException|IllegalStateException e){throw new IOException("O dispositivo não decodificou este Monitor.",e);}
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

            }else return;
        }
    }
    private void release(){MediaCodec old=codec;codec=null;if(old!=null)old.release();}
    @Override public void close(){release();}
}
