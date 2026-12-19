package app.luma.remote;

import java.io.IOException;

/** Reads SPS original display dimensions; does not change the transport or trust decision. */
final class MonitorAvcSize {
    static int[] read(byte[] nal)throws IOException{
        if(nal==null || nal.length<5 || (nal[0]&31)!=7 || nal.length>65536)
            throw new IOException("Parâmetros AVC inválidos.");
        byte[] rbsp=new byte[nal.length-1];
        int count=0,zeros=0;
        for(int i=1;i<nal.length;i++){
            int b=nal[i]&255;
            if(zeros==2 && b==3){zeros=0;continue;}
            rbsp[count++]=nal[i];
            zeros=b==0?Math.min(zeros+1,2):0;
        }
        Bits t=new Bits(rbsp,count);
        int profile=t.bits(8);t.bits(16);t.ue();
        int chroma=1; boolean separateColor=false;
        if(profile==44||profile==83||profile==86||profile==100||profile==110||profile==118||profile==122||
           profile==128||profile==134||profile==135||profile==138||profile==139||profile==144||profile==244){
            chroma=t.ue();
            if(chroma>3)throw new IOException("Canal AVC inválido.");
            if(chroma==3)separateColor=t.bit()!=0;
            t.ue();t.ue();t.bit();
            if(t.bit()!=0){
                for(int i=0;i<(chroma==3?12:8);i++)if(t.bit()!=0){
                    int last=8,next=8;
                    for(int k=0;k<(i<6?16:64);k++){
                        if(next!=0)next=(last+t.se()+256)&255;
                        if(next!=0)last=next;
                    }
                }
            }
        }
        t.ue();
        int order=t.ue();
        if(order==0)t.ue();
        else if(order==1){
            t.bit();t.se();t.se();
            int n=t.ue();
            if(n>255)throw new IOException("Ordem AVC inválida.");
            for(int i=0;i<n;i++)t.se();
        }else if(order!=2)throw new IOException("Ordem AVC inválida.");
        t.ue();t.bit();
        long w=16L*(1+t.ue()), h=16L*(1+t.ue());
        int frame=t.bit();
        h*=2-frame;
        if(frame==0)t.bit();
        t.bit();
        if(t.bit()!=0){
            if(separateColor)chroma=0;
            long cropX=chroma==1||chroma==2?2:1;
            long cropY=(chroma==1?2:1)*(2-frame);
            w-=cropX*((long)t.ue()+t.ue());
            h-=cropY*((long)t.ue()+t.ue());
        }
        if(w<1||h<1||w>4096||h>4096)throw new IOException("Dimensões AVC fora do limite.");
        return new int[]{(int)w,(int)h};
    }

    private static final class Bits {
        final byte[] data;
        final int limit;
        int at=0;
        Bits(byte[] data,int bytes){this.data=data;this.limit=8*bytes;}
        int bit()throws IOException{
            if(at>=limit)throw new EOF();
            int pos=at++;
            return (data[pos/8]>>(7-pos%8))&1;
        }
        int bits(int n)throws IOException{int v=0;for(int i=0;i<n;i++)v=(v<<1)|bit();return v;}
        int ue()throws IOException{
            int n=0;while(bit()==0){if(++n>23)throw new EOF();}
            return (1<<n)-1+bits(n);
        }
        int se()throws IOException{int v=ue();return (v&1)==0?-(v/2):(v+1)/2;}
    }
    private static final class EOF extends IOException { EOF(){super("Parâmetros AVC truncados.");} }
}