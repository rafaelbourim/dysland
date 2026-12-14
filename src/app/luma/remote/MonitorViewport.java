package app.luma.remote;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Wire-compatible with iPad build 1823; no storage, network, credentials or UI. */
final class MonitorViewport {
    static final int COMPACT_BUDGET=1280*960;
    static final long MAX_ID=0xffffffffL;
    private static final byte[] LABEL="luma-monitor-viewport-v1".getBytes(StandardCharsets.UTF_8);

    static final class Size {
        final int width,height;
        Size(int width,int height){this.width=width;this.height=height;}
        boolean restore(){return width==0&&height==0;}
        boolean validRequest(){return restore()||width>=480&&height>=480&&width<=2048&&height<=2048
            &&(width&1)==0&&(height&1)==0;}
        boolean near(Size x){return restore()||x.restore()?restore()==x.restore():
            Math.abs(width-x.width)<=18&&Math.abs(height-x.height)<=18;}
    }
    static final class Ack {
        final long id;
        final Size size;
        final boolean success;
        Ack(long id,Size size,boolean success){this.id=id;this.size=size;this.success=success;}
    }

    static Size choose(double width,double height,double scale,int budget){
        if(!Double.isFinite(width)||!Double.isFinite(height)||!Double.isFinite(scale)||
            width<200||height<200||scale<=0||budget<=0)return null;
        double cap=Math.min(Math.sqrt(budget/(width*height)),2048/Math.max(width,height));
        double min=480/Math.min(width,height);
        if(min>cap)return null;
        double use=Math.min(cap,Math.max(min,Math.min(2,scale)));
        Size size=new Size(Math.max(480,(int)Math.floor(width*use/2)*2),Math.max(480,(int)Math.floor(height*use/2)*2));
        return size.validRequest()&&(long)size.width*size.height<=budget?size:null;
    }

    static byte[] probe()throws IOException{
        return MonitorWire.packet(MonitorWire.CHANGE_RESOLUTION,new byte[]{(byte)255});
    }
    static byte[] request(long id,Size size,byte[] challenge,byte[] token)throws IOException,GeneralSecurityException{
        if(id<=0||id>MAX_ID||size==null||!size.validRequest()||
           challenge==null||challenge.length!=32||token==null||token.length==0||token.length>512)
            throw new IOException("Solicitação de viewport inválida.");
        byte[] header=ByteBuffer.allocate(8).putInt((int)id).putShort((short)size.width).putShort((short)size.height).array();
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(token,"HmacSHA256"));
        mac.update(LABEL);mac.update(challenge);
        byte[] signed=ByteBuffer.allocate(40).put(header).put(mac.doFinal(header)).array();
        return MonitorWire.packet(MonitorWire.VIEWPORT_RESIZE,signed);
    }
    static Ack ack(MonitorWire.Packet p,long awaited)throws IOException{
        if(p.kind!=MonitorWire.VIEWPORT_RESIZED||p.data.length!=9)throw new IOException("Ack de viewport inválido.");
        ByteBuffer b=ByteBuffer.wrap(p.data);
        long id=Integer.toUnsignedLong(b.getInt());
        Size result=new Size(Short.toUnsignedInt(b.getShort()),Short.toUnsignedInt(b.getShort()));
        int flag=Byte.toUnsignedInt(b.get());
        if(id==0||flag>1||flag==1&&(result.width<=0||result.height<=0||
            result.width>4096||result.height>4096))throw new IOException("Ack de viewport inválido.");
        return id==awaited?new Ack(id,result,flag==1):null;
    }
}
