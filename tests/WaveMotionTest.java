package com.bourim.lumapad;
public final class WaveMotionTest {
 static double positionAtPeak(long ms,int layer) {
   double best=-1,x=0;
   for(int i=0;i<=100;i++){double t=i/100.0,h=WaveMotion.height(t,ms,layer);if(h>best){best=h;x=t;}}
   return x;
 }
 public static void main(String[] args){
    for(int layer=0;layer<2;layer++) {
      if(WaveMotion.height(0,200,layer)!=0||WaveMotion.height(1,200,layer)!=0)throw new AssertionError();
      if(positionAtPeak(550,layer)>=positionAtPeak(300,layer))throw new AssertionError();
      for(int j=1;j<100;j++) if(WaveMotion.height(j/100d,450,layer)>1)throw new AssertionError();
    }
    if(positionAtPeak(450,0)==positionAtPeak(450,1))throw new AssertionError();
    System.out.println("Wave motion verified: two swells, bounded fill, movement independent from progress");
 }
}
