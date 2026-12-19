#version 440
// Optical trace from Rafael Bourim, RB Liquid Glass (MIT).
// Upstream 8237ed29f6af9aa712fe400b5b2f88249fd700cb, assets/analytic.js. Qt transport and rounded alpha only.
layout(location = 0) in vec2 qt_TexCoord0;
layout(location = 0) out vec4 fragColor;
layout(std140, binding = 0) uniform buf {
    mat4 qt_Matrix;
    float qt_Opacity;
    vec2 viewport;
    vec2 lens;
    vec2 stage;
    vec2 offset;
    float radius;
    float bezel;
    float bend;
    float magnify;
    float spectrum;
};
layout(binding = 1) uniform sampler2D source;
vec4 trace(vec2 pixel){
    vec2 p=pixel-lens*.5;
    vec2 q=abs(p)-(lens*.5-radius);
    vec2 outside=max(q,0.);
    float lengthOutside=length(outside);
    float d=lengthOutside+min(max(q.x,q.y),0.)-radius;
    vec2 outward=lengthOutside>.0001?outside/lengthOutside*sign(p):(q.x>q.y?vec2(sign(p.x),0.):vec2(0.,sign(p.y)));
    // Circular cross-section of the bevel. Apply spectral residuals only on that curved surface.
    float t=clamp(-d/bezel,0.,1.);
    float edge=1.-sqrt((2.-t)*t);
    vec2 r=-outward*edge*bend;
    vec2 uv=(offset+pixel+p*(1./magnify-1.)+r)/stage;
    vec2 delta=r*spectrum/stage;
    vec3 color=texture(source,uv).rgb;
    if(edge>.00001){
      color.r=texture(source,uv+delta).r;
      color.b=texture(source,uv-delta).b;
    }
    float rim=smoothstep(-1.3,.15,d)*pow(abs(outward.y),3.)*.17;
    return vec4(mix(color,vec3(.88,.84,.77),rim),1.);
  }
void main(){
    vec2 pixel=qt_TexCoord0*lens;
    vec2 sub=.25*lens/viewport;
    vec4 color=.25*(trace(pixel+sub)+trace(pixel-sub)+trace(pixel+vec2(sub.x,-sub.y))+trace(pixel+vec2(-sub.x,sub.y)));
    vec2 q=abs(pixel-lens*.5)-(lens*.5-radius);
    float d=length(max(q,0.))+min(max(q.x,q.y),0.)-radius;
    float aa=.5*max(lens.x/viewport.x,lens.y/viewport.y);
    fragColor=color*(1.-smoothstep(-aa,aa,d))*qt_Opacity;
}

