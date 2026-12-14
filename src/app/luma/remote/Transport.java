package app.luma.remote;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.util.regex.Pattern;
import javax.net.ssl.*;

final class Transport {
    static final int MAX_RESPONSE=4*1024*1024;
    private static final Pattern HOST=Pattern.compile("^[A-Za-z0-9][A-Za-z0-9.-]{0,252}$");
    private static final Pattern PIN=Pattern.compile("^[a-f0-9]{64}$");
    private static final Pattern BEARER=Pattern.compile("^[A-Za-z0-9._~+/=-]{24,512}$");

    static final class Pair {
        final String host, pin, token;
        final int port;
        Pair(String host,int port,String pin,String token) throws IOException {
            host=host.trim();
            if(host.startsWith("[")&&host.endsWith("]"))host=host.substring(1,host.length()-1);
            pin=pin.trim().toLowerCase(java.util.Locale.ROOT).replace(":","");
            if((!HOST.matcher(host).matches()&&!host.matches("^[0-9A-Fa-f:]{3,39}$"))||
               !PIN.matcher(pin).matches()||!BEARER.matcher(token).matches()||port<1||port>65535)
                throw new IOException("Pareamento inválido.");
            try { if(new URI("https",null,host,port,"/v1/state",null,null).getHost()==null)
                    throw new IOException("Endereço inválido.");
            } catch(URISyntaxException e){throw new IOException("Endereço inválido.");}
            this.host=host;this.port=port;this.pin=pin;this.token=token;
        }
    }
    static final class AuthException extends IOException {AuthException(){super("Pareamento recusado pelo PC.");}}
    private final Pair pair;
    private final SSLSocketFactory factory;

    Transport(Pair pair) throws GeneralSecurityException {
        this.pair=pair;
        byte[] expected=new byte[32];
        for(int i=0;i<expected.length;i++)
            expected[i]=(byte)Integer.parseInt(pair.pin.substring(i*2,i*2+2),16);
        X509TrustManager pinned=new X509TrustManager(){
            @Override public void checkClientTrusted(X509Certificate[] chain,String authType)throws CertificateException{
                throw new CertificateException("Certificado de cliente não aceito.");
            }
            @Override public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            @Override public void checkServerTrusted(X509Certificate[] chain,String authType)throws CertificateException{
                if(chain==null||chain.length==0) throw new CertificateException("Sem certificado.");
                try {
                    chain[0].checkValidity();
                    byte[] digest=MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                    if(!MessageDigest.isEqual(expected,digest))throw new CertificateException("Certificado diferente do pareamento.");
                }catch(GeneralSecurityException e){throw new CertificateException("Certificado diferente ou expirado.",e);}
            }
        };
        SSLContext context=SSLContext.getInstance("TLS");
        context.init(null,new TrustManager[]{pinned},new SecureRandom());
        factory=context.getSocketFactory();
    }
    SSLSocketFactory pinnedSocketFactory(){return factory;}

    byte[] request(String path,byte[] body) throws IOException {
        switch(path){case "/v1/state":case "/v1/dock":case "/v1/artwork":case "/v1/command":case "/v1/transfer":break;
            default:throw new IOException("Rota inválida.");}
        try{
            HttpsURLConnection c=(HttpsURLConnection)new URI("https",null,pair.host,pair.port,path,null,null)
                    .toURL().openConnection(Proxy.NO_PROXY);
            try {
                c.setSSLSocketFactory(factory);
                // The iPad protocol pins the entire DER leaf, not a DNS name.
                c.setHostnameVerifier((host,session)->{
                    try {byte[] cert=session.getPeerCertificates()[0].getEncoded();
                    byte[] digest=MessageDigest.getInstance("SHA-256").digest(cert);
                    StringBuilder hex=new StringBuilder();
                    for(byte v:digest)hex.append(String.format(java.util.Locale.ROOT,"%02x",v&255));
                    return MessageDigest.isEqual(pair.pin.getBytes(StandardCharsets.US_ASCII),
                                                   hex.toString().getBytes(StandardCharsets.US_ASCII));
                    }catch(GeneralSecurityException|SSLPeerUnverifiedException e){return false;}
                });
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setConnectTimeout(2500);c.setReadTimeout(path.equals("/v1/dock")?5000:2500);
                c.setRequestProperty("Authorization","Bearer "+pair.token);
                c.setRequestProperty("Accept","application/json");
                if(body!=null){
                    if(body.length>512*1024)throw new IOException("Solicitação grande demais.");
                    c.setRequestMethod("POST");c.setDoOutput(true);
                    c.setRequestProperty("Content-Type","application/json");
                    c.setFixedLengthStreamingMode(body.length);
                    try(OutputStream out=c.getOutputStream()){out.write(body);}
                }
                int status=c.getResponseCode();
                if(status==401||status==403)throw new AuthException();
                if(status<200||status>=300)throw new IOException("O PC recusou a solicitação.");
                if(c.getContentLengthLong()>MAX_RESPONSE)throw new IOException("Resposta grande demais.");
                try(InputStream in=c.getInputStream()){
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    byte[] b=new byte[8192];
                    for(int n;(n=in.read(b))!=-1;){if(out.size()+n>MAX_RESPONSE)throw new IOException("Resposta grande demais.");out.write(b,0,n);}
                    return out.toByteArray();
                }
            } finally{c.disconnect();}
        }catch(URISyntaxException e){throw new IOException("Endereço inválido.");}
    }
}
