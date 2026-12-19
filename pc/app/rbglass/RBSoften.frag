#version 440
layout(location=0) in vec2 qt_TexCoord0;
layout(location=0) out vec4 fragColor;
layout(std140,binding=0) uniform buf {
    mat4 qt_Matrix;
    float qt_Opacity;
    vec2 sampleStep;
};
layout(binding=1) uniform sampler2D source;
void main(){
    vec2 uv=qt_TexCoord0;
    vec2 d=sampleStep;
    vec4 base=texture(source,uv)*.38;
    base+=.155*(texture(source,uv+vec2(d.x,d.y))
             +texture(source,uv+vec2(d.x,-d.y))
             +texture(source,uv+vec2(-d.x,d.y))
             +texture(source,uv-vec2(d.x,d.y)));
    fragColor=base*qt_Opacity;
}

