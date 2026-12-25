#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// ColorModulator: the width in pixels at which a mark is gone, the width at which it is full, the view's height,
// the shape that xray_point.fsh draws.
// ModelOffset: the least reach of a mark from its middle, of the view's width and height, and how much wider its glow is.

// The middle of a mark, the same for its four corners; its alpha is its width in half blocks.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out vec2 corner;

void main() {
    int at = gl_VertexIndex % 4;
    corner = vec2(at == 1 || at == 2 ? 1.0 : -1.0, at >= 2 ? 1.0 : -1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vec2 reach = abs(vec2(ProjMat[0][0], ProjMat[1][1])) * Color.a * 255.0 / 4.0;
    float pixels = reach.y / gl_Position.w * ColorModulator.z;
    float shown = clamp((pixels - ColorModulator.x) / (ColorModulator.y - ColorModulator.x), 0.0, 1.0);
    // One that is gone is a square with no area, which costs no pixel.
    gl_Position.xy += corner * max(reach, ModelOffset.xy * gl_Position.w) * ModelOffset.z * (shown > 0.0 ? 1.0 : 0.0);
    vertexColor = vec4(Color.rgb * shown, 1.0);
}
