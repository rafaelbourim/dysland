package com.bourim.lumapad;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.json.JSONObject;

final class UsbFileWire {
    static final int LIMIT=256*1024*1024, BLOCK=65536;
    interface Progress{void update(int done,int size);}
    static final class Offer{
        final String name;final int size;
        Offer(String name,int size)throws IOException{
            if(name==null||name.isEmpty()||name.length()>120||!name.equals(name.trim())||name.endsWith(".")||
               name.matches("(?is)(CON|PRN|AUX|NUL|COM[0-9¹²³]|LPT[0-9¹²³]) *([.].*)?"))
                throw new IOException("Nome inválido");
            for(int i=0;i<name.length();){
                int c=name.codePointAt(i);i+=Character.charCount(c);
                if(c<32||(c>=127&&c<=159)||(c>=0xd800&&c<=0xdfff)||(c>=0x202a&&c<=0x202e)||
                   (c>=0x2066&&c<=0x2069)||"<>:\"/\\|?*".indexOf(c)>=0)throw new IOException("Nome inválido");
            }
            if(size<0||size>LIMIT)throw new IOException("Tamanho inválido");
            this.name=name;this.size=size;
        }
    }
    static void sendLine(OutputStream out,JSONObject item)throws Exception{
        byte[] b=(item.toString()+"\n").getBytes(StandardCharsets.UTF_8);
        if(b.length>4096)throw new IOException("Cabeçalho inválido");
        out.write(b);out.flush();
    }
    static JSONObject readLine(InputStream in)throws Exception{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        for(int i=0;i<4096;i++){
            int c=in.read();if(c<0)throw new EOFException();
            if(c==10)return new JSONObject(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b.toByteArray())).toString());
            b.write(c);
        }
        throw new IOException("Cabeçalho inválido");
    }
    static void auth(InputStream in,OutputStream out,String id,String token)throws Exception{
        sendLine(out,new JSONObject().put("v",1).put("type","auth").put("id",id).put("token",token));
        JSONObject reply=readLine(in);
        if(reply.length()!=2||!Integer.valueOf(1).equals(reply.opt("v"))||!Boolean.TRUE.equals(reply.opt("ok")))
            throw new IOException("Autenticação não aceita");
    }
    static Offer readOffer(InputStream in)throws Exception{
        JSONObject o=readLine(in);
        if(o.length()!=4||!Integer.valueOf(1).equals(o.opt("v"))||!"file".equals(o.opt("type"))||
            !(o.opt("name") instanceof String)||!(o.opt("size") instanceof Integer))throw new IOException("Oferta inválida");
        return new Offer(o.getString("name"),o.getInt("size"));
    }
    static void respond(OutputStream out,String type)throws Exception{sendLine(out,new JSONObject().put("type",type));}
    static void expect(InputStream in,String type)throws Exception{
        JSONObject o=readLine(in);if(o.length()!=1||!type.equals(o.opt("type")))throw new IOException("Transferência não confirmada");
    }
    static void send(InputStream in,OutputStream out,InputStream file,Offer offer,Progress progress)throws Exception{
        sendLine(out,new JSONObject().put("v",1).put("type","file").put("name",offer.name).put("size",offer.size));
        expect(in,"accept");
        byte[] hash=copy(file,out,offer.size,progress);
        if(file.read()!=-1)throw new IOException("O arquivo mudou");
        out.write(hash);out.flush();expect(in,"complete");
    }
    static void receive(InputStream in,OutputStream file,Offer offer,Progress progress)throws Exception{
        byte[] calc=copy(in,file,offer.size,progress),remote=new byte[32];
        new DataInputStream(in).readFully(remote);
        if(!MessageDigest.isEqual(calc,remote))throw new IOException("Verificação do arquivo falhou");
        file.flush();
    }
    private static byte[] copy(InputStream in,OutputStream out,int size,Progress progress)throws Exception{
        MessageDigest h=MessageDigest.getInstance("SHA-256");
        byte[] buf=new byte[BLOCK];int done=0;
        while(done<size){
            int n=in.read(buf,0,Math.min(BLOCK,size-done));
            if(n<=0)throw new EOFException();
            out.write(buf,0,n);h.update(buf,0,n);done+=n;progress.update(done,size);
        }
        return h.digest();
    }
}
