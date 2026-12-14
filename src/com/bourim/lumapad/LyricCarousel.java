package com.bourim.lumapad;

import java.util.Map;
import java.util.NavigableMap;

/** Three real verses in order, including at track boundaries. Slot 3 is the highlighted index. */
final class LyricCarousel {
    static String[] at(NavigableMap<Long,String> cues,long position) {
        if(position<0||cues==null||cues.isEmpty())return null;
        Map.Entry<Long,String> beat=cues.floorEntry(position);
        Map.Entry<Long,String> active=beat!=null&&!beat.getValue().isEmpty()?beat:null;
        Map.Entry<Long,String> prior=before(cues,beat);
        Map.Entry<Long,String> next=after(cues,beat);
        Map.Entry<Long,String> start;
        if(active!=null) {
            if(prior==null)start=active;
            else if(next==null){Map.Entry<Long,String> extra=before(cues,prior);start=extra==null?prior:extra;}
            else start=prior;
        }else if(prior!=null&&next!=null) {
            Map.Entry<Long,String> extra=before(cues,prior);
            start=after(cues,next)==null&&extra!=null?extra:prior;
        }else if(next!=null)start=next;
        else if(prior!=null){
            start=prior;
            for(int k=0;k<2;k++){Map.Entry<Long,String> extra=before(cues,start);if(extra!=null)start=extra;}
        }else return null;
        String[] rows={"","","","-1"};
        for(int i=0;i<3&&start!=null;i++){
            rows[i]=start.getValue();
            if(active!=null&&start.getKey().equals(active.getKey()))rows[3]=String.valueOf(i);
            start=after(cues,start);
        }
        // Keep the active verse centered if the entire source only supplies two actual verses.
        if(rows[2].isEmpty()&&"0".equals(rows[3])){
            rows[2]=rows[1];rows[1]=rows[0];rows[0]="";rows[3]="1";
        }
        return rows;
    }
    private static Map.Entry<Long,String> before(NavigableMap<Long,String> m,Map.Entry<Long,String> e){
        if(e==null)return null;
        for(Map.Entry<Long,String> p=m.lowerEntry(e.getKey());p!=null;p=m.lowerEntry(p.getKey()))if(!p.getValue().isEmpty())return p;
        return null;
    }
    private static Map.Entry<Long,String> after(NavigableMap<Long,String> m,Map.Entry<Long,String> e){
        for(Map.Entry<Long,String> p=e==null?m.firstEntry():m.higherEntry(e.getKey());p!=null;p=m.higherEntry(p.getKey()))if(!p.getValue().isEmpty())return p;
        return null;
    }
}
