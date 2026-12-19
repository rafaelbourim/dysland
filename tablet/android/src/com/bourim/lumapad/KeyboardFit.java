package com.bourim.lumapad;
public final class KeyboardFit {
    private KeyboardFit(){}
    public static int keyHeightDp(int h){return Math.max(48,Math.min(101,(int)(h*.111f)));}
    public static int padHeightDp(int h){return Math.max(82,Math.min(174,(int)(h*.19f)));}
    public static int[] edges(int width,float[] weights){
        int[] edges=new int[weights.length+1];
        if(weights.length==0)return edges;
        double total=0,progress=0;for(float weight:weights)total+=weight;
        if(total<=0)throw new IllegalArgumentException("weights");
        for(int i=0;i<weights.length;i++){progress+=weights[i];edges[i+1]=(int)Math.round(width*progress/total);}
        edges[weights.length]=width;
        return edges;
    }
}
