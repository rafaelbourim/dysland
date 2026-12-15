package app.luma.remote;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Transport-independent implementation of the Monitor 1823 packet contract. No network or decoder. */
final class MonitorWire {
    static final int MAX_VIDEO=4*1024*1024;
    static final int HELLO=1, START=2, VIDEO=3, ERROR=4, HEARTBEAT=5, REQUEST_KEY=6,
            POINTER=7, CHANGE_RESOLUTION=8, RESOLUTION_CHANGED=9, AUTH=10,
            AUTHENTICATED=11, PHYSICAL=12, DISPLAY_ACTIVATE=13, DISPLAY_READY=14,
            VIEWPORT_CHALLENGE=15, VIEWPORT_RESIZE=16, VIEWPORT_RESIZED=17, USB_ORIENTATION=18;

    static final class Packet {
       final int kind;final byte[] data;
       Packet(int k,byte[] d){kind=k;data=d;}
    }
    static final class Hello {
       final String hostId,name;final byte[] nonce;
       Hello(String i,String n,byte[] b){hostId=i;name=n;nonce=b;}
    }
    static Packet read(DataInputStream in)throws IOException{
       int k=in.readUnsignedByte(),size=in.readInt();
       switch(k){
         case VIDEO:
           if(size<2||size>MAX_VIDEO)throw new IOException("Vídeo fora do limite.");break;
         case HEARTBEAT: if(size!=0)throw new IOException("Heartbeat inválido.");break;
         case RESOLUTION_CHANGED: if(size!=2)throw new IOException("Resolução inválida.");break;
         case VIEWPORT_CHALLENGE: if(size!=32)throw new IOException("Challenge inválido.");break;
         case VIEWPORT_RESIZED: if(size!=9)throw new IOException("Viewport inválido.");break;
         case HELLO: case ERROR: case AUTHENTICATED: case DISPLAY_READY:
           if(size<1||size>1024)throw new IOException("Resposta longa ou vazia.");break;
         default:throw new IOException("Tipo de resposta inválido.");
       }
       byte[] b=new byte[size];in.readFully(b);
       if(k==VIDEO&&(b[0]&255)>1)throw new IOException("Flags inválidos.");
       return new Packet(k,b);
    }
    static Hello parseHello(Packet p)throws IOException{
       if(p.kind!=HELLO||p.data.length>256)throw new IOException("Saudação inválida.");
       String[] f=new String(p.data,StandardCharsets.UTF_8).split("\n",-1);
       boolean external=f.length==4&&f[0].equals("2");
       if(!(f.length==3&&f[0].equals("1")||external)||!f[1].matches("[a-f0-9]{32}")||
          f[2].isEmpty()||f[2].chars().anyMatch(x->x<32||x==127))
           throw new IOException("Identidade de Monitor inválida.");
       return new Hello(f[1],f[2],external?hex(f[3],32):null);
    }
    private static byte[] hex(String s,int size)throws IOException{
       if(s.length()!=size*2||!s.matches("[a-fA-F0-9]+"))throw new IOException("Hex inválido.");
       byte[] out=new byte[size];
       for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);
       return out;
    }
    static byte[] externalProof(Hello hello,String pinnedHostId,String token)throws GeneralSecurityException,IOException{
       if(hello.nonce==null||hello.nonce.length!=32||!hello.hostId.equals(pinnedHostId)||token==null||token.isEmpty())
           throw new IOException("Autenticação de Monitor recusada.");
       Mac mac=Mac.getInstance("HmacSHA256");
       mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
       byte[] sub=mac.doFinal("luma.external-monitor.v2.auth\0".getBytes(StandardCharsets.UTF_8));
       mac.init(new SecretKeySpec(sub,"HmacSHA256"));
       mac.update("luma.external-monitor.v2.challenge\0".getBytes(StandardCharsets.UTF_8));
       mac.update(hello.nonce);
       return mac.doFinal(hello.hostId.getBytes(StandardCharsets.UTF_8));
    }
    static byte[] packet(int kind,byte[] body)throws IOException{
       switch(kind){
         case START: case REQUEST_KEY: case POINTER: case HEARTBEAT: case CHANGE_RESOLUTION:
         case AUTH: case PHYSICAL: case DISPLAY_ACTIVATE: case VIEWPORT_RESIZE: case USB_ORIENTATION:break;
         default:throw new IOException("Tipo de comando inválido.");
       }
       boolean valid=(kind==START&&(body.length==2||body.length==3))||
         ((kind==REQUEST_KEY||kind==HEARTBEAT||kind==DISPLAY_ACTIVATE)&&body.length==0)||
         (kind==POINTER&&(body.length==5||body.length==7))||
         (kind==CHANGE_RESOLUTION&&body.length==1)||
         (kind==AUTH&&body.length==32)||
         (kind==PHYSICAL&&body.length>=2&&body.length<=512)||
         (kind==VIEWPORT_RESIZE&&body.length==40)||(kind==USB_ORIENTATION&&body.length==1&&(body[0]==0||body[0]==1));
       if(!valid)throw new IOException("Corpo de comando inválido.");
       return ByteBuffer.allocate(5+body.length).put((byte)kind).putInt(body.length).put(body).array();
    }
    static byte[] pointer(int phase,int x,int y,int wheel)throws IOException{
       if(phase<0||phase>5||x<0||x>65535||y<0||y>65535||
          (phase==4&&(wheel<-32768||wheel>32767))||phase!=4&&wheel!=0)
           throw new IOException("Entrada de Monitor inválida.");
       ByteBuffer b=ByteBuffer.allocate(phase==4?7:5).put((byte)phase).putShort((short)x).putShort((short)y);
       if(phase==4)b.putShort((short)wheel);
       return packet(POINTER,b.array());
    }

    /** Extract copies of parameter and sample NAL units. Client must wait for config + keyframe before starting. */
    static final class AnnexB {
       final byte[] sps,pps;final List<byte[]> samples;
       AnnexB(byte[] s,byte[] p,List<byte[]> a){sps=s;pps=p;samples=a;}
    }
    private static int prefix(byte[] data,int start){
       if(start+2>=data.length||data[start]!=0||data[start+1]!=0)return 0;
       if(data[start+2]==1)return 3;
       return start+3<data.length&&data[start+2]==0&&data[start+3]==1?4:0;
    }
    static AnnexB parseVideo(Packet p)throws IOException{
       if(p.kind!=VIDEO||p.data.length<2||p.data.length>MAX_VIDEO||(p.data[0]&255)>1)throw new IOException("Quadro inválido.");
       byte[] b=p.data,sps=null,pps=null;
       List<byte[]> samples=new ArrayList<>();
       int i=1,n=0,in=prefix(b,i);
       if(in==0)throw new IOException("Fluxo não é Annex B.");
       while(in!=0){
          int begin=i+in,end=begin;
          while(end<b.length&&prefix(b,end)==0)end++;
          if(begin==end||++n>4096)throw new IOException("NAL inválido ou excessivo.");
          int type=b[begin]&31;
          byte[] data=Arrays.copyOfRange(b,begin,end);
          if(type==7)sps=data;else if(type==8)pps=data;else if(type==1||type==5||type==6)samples.add(data);
          i=end;in=prefix(b,i);
       }
       return new AnnexB(sps,pps,samples);
    }
}
