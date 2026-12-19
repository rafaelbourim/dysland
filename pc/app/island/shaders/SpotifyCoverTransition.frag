#version 440

layout(location = 0) in vec2 qt_TexCoord0;
layout(location = 0) out vec4 fragColor;

layout(std140, binding = 0) uniform buf {
    mat4 qt_Matrix;
    float qt_Opacity;
    vec2 viewportSize;
    float cornerRadius;
    float softness;
    float darkness;
    vec4 backgroundTone;
};

layout(binding = 1) uniform sampler2D source;

void main()
{
    vec2 uv = qt_TexCoord0;
    vec2 size = max(vec2(1.0), viewportSize);
    float radius = min(cornerRadius, min(size.x, size.y) * 0.5);
    vec2 edge = abs((uv - 0.5) * size) - (size * 0.5 - radius);
    float distance = length(max(edge, 0.0)) + min(max(edge.x, edge.y), 0.0) - radius;
    float shape = 1.0 - smoothstep(-0.75, 0.25, distance);

    // Sample directly from the cover's texture as the capsule grows.
    float side = max(size.x, size.y);
    vec2 artworkUV = (uv - 0.5) * (size / side) + 0.5;
    vec2 delta = vec2(softness / side);
    vec3 art = texture(source, artworkUV).rgb * 0.32
             + texture(source, artworkUV + delta).rgb * 0.17
             + texture(source, artworkUV - delta).rgb * 0.17
             + texture(source, artworkUV + vec2(delta.x, -delta.y)).rgb * 0.17
             + texture(source, artworkUV + vec2(-delta.x, delta.y)).rgb * 0.17;
    fragColor = vec4(mix(art, backgroundTone.rgb, darkness), 1.0) * (shape * qt_Opacity);
}
