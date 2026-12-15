using System;
using System.IO;

internal static class GdiNv12Convert {
    static bool Fill(Stream src, byte[] dst) {
        int used = 0;
        while (used < dst.Length) {
            int n = src.Read(dst, used, dst.Length - used);
            if (n == 0) {
                if (used != 0) throw new EndOfStreamException("Truncated image");
                return false;
            }
            used += n;
        }
        return true;
    }

    static int Main(string[] args) {
        int w, h;
        if (args.Length != 2 || !Int32.TryParse(args[0], out w) || !Int32.TryParse(args[1], out h)
           || Math.Min(w,h) < 64 || Math.Min(w,h) > 720 || Math.Max(w,h) > 1280 || (w & 1) != 0 || (h & 1) != 0) return 2;
        int size = w * h;
        var bgra = new byte[size * 4];
        var nv12 = new byte[size * 3 / 2];
        using (var input = Console.OpenStandardInput())
        using (var output = Console.OpenStandardOutput())
        try {
            while (Fill(input,bgra)) {
                int uv = size;
                for (int row = 0; row < h; row += 2) {
                    for (int col = 0; col < w; col += 2) {
                        int rSum=0, gSum=0, bSum=0;
                        for (int dr=0; dr<2; dr++) {
                            int at=(row+dr)*w+col;
                            for(int i=at;i<at+2;i++){
                                int b=bgra[i*4],g=bgra[i*4+1],r=bgra[i*4+2];
                                nv12[i]=(byte)(((47*r+157*g+16*b+128)>>8)+16);
                                rSum+=r;gSum+=g;bSum+=b;
                            }
                        }
                        nv12[uv++]=(byte)(((-26*rSum-86*gSum+112*bSum+512)>>10)+128);
                        nv12[uv++]=(byte)(((112*rSum-102*gSum-10*bSum+512)>>10)+128);
                    }
                }
                output.Write(nv12,0,nv12.Length);
                output.Flush();
            }
            return 0;
        } catch (IOException){return 3;}
    }
}
