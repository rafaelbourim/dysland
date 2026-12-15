.pragma library
// Direct translation: LumaMotion.cs MotionSpring.Step; ShellWindows.cs ApplyFrame.
function spring(value) { return {value:value,velocity:0,target:value} }
function step(s,seconds,response,damping,tolerance) {
 if(!Number.isFinite(seconds)||seconds<=0)return false;
 var w=8/Math.max(.06,response),z=Math.max(.55,Math.min(1,damping));
 var y=s.value-s.target,v=s.velocity,t=Math.min(seconds,2);
 if(z>=.999){var c=v+w*y,e=Math.exp(-w*t);s.value=s.target+(y+c*t)*e;s.velocity=(v-w*c*t)*e;}
 else{var a=z*w,b=w*Math.sqrt(1-z*z),c=(v+a*y)/b,sn=Math.sin(b*t),cs=Math.cos(b*t),e=Math.exp(-a*t),displacement=y*cs+c*sn;s.value=s.target+e*displacement;s.velocity=e*(-a*displacement-y*b*sn+c*b*cs);}
 if(Math.abs(s.value-s.target)>tolerance||Math.abs(s.velocity)>tolerance*w)return false;
 s.value=s.target;s.velocity=0;return true;
}
function targets(count,pointer,amount,runningCount,utilityCount) {
 if(utilityCount===undefined)utilityCount=2;
 if(runningCount===undefined)runningCount=count-4;var scales=[],expansion=0,offsets=[],before=0;var separators=runningCount>0?2:1;
 for(var i=0;i<count;i++){var center=24+i*48+((runningCount>0&&i>=utilityCount)?9:0)+(i>=runningCount+utilityCount?9:0);var scale=1+Math.max(0,Math.min(.30,amount*1.25))*Math.exp(-Math.pow((center-pointer)/58,2));scales.push(scale);expansion+=36*(scale-1);}
 for(var i=0;i<count;i++){var extra=36*(scales[i]-1);offsets.push(before+extra/2-expansion/2);before+=extra;}
 return {scales:scales,offsets:offsets,plateScale:1+expansion/Math.max(1,count*48+32+separators*9)};
}

 // Windows uses a continuous row of 48 px slots (no Linux spacer items).
 function continuousTargets(count,pointer,lift) {
   const scales=[], offsets=[], extras=[];
   const amplitude=.25*Math.max(0,Math.min(1,lift));
   let expansion=0;
   for (let i=0;i<count;i++) {
     const distance=(24+48*i-pointer)/64;
     const extra=36*amplitude*Math.exp(-(distance*distance));
     extras.push(extra);
     scales.push(1+extra/36);
     expansion+=extra;
   }
   let before=0;
   for (let j=0;j<count;j++) {
     offsets.push(before+extras[j]/2-expansion/2);
     before+=extras[j];
   }
   return {scales:scales,offsets:offsets,plateScale:1+expansion/Math.max(1,count*48+32)};
 }
