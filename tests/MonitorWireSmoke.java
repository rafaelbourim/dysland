package app.luma.remote;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
public class MonitorWireSmoke{
  static void check(boolean b){if(!b)throw new AssertionError();}
  public static void main(String[] args)throws Exception{
    String id="0123456789abcdef0123456789abcdef";
    byte[] body=("1\n"+id+"\nPC de teste").getBytes(StandardCharsets.UTF_8);
    byte[] frame=ByteBuffer.allocate(5+body.length).put((byte)MonitorWire.HELLO).putInt(body.length).put(body).array();
    MonitorWire.Hello hello=MonitorWire.parseHello(MonitorWire.read(new DataInputStream(new ByteArrayInputStream(frame))));
    check(id.equals(hello.hostId));check("PC de teste".equals(hello.name));
    MonitorWire.AnnexB a=MonitorWire.parseVideo(new MonitorWire.Packet(MonitorWire.VIDEO,new byte[]{1,0,0,0,1,0x67,1,0,0,1,0x68,2,0,0,1,0x65,3}));
    check(a.sps[0]==0x67&&a.pps[0]==0x68&&a.samples.get(0)[0]==0x65);
    byte[] start=MonitorWire.packet(MonitorWire.START,new byte[]{0,1});
    check(start.length==7&&start[0]==MonitorWire.START);
    System.out.println("4 verificações do protocolo original passaram");
  }
}
