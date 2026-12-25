#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 corner;

layout(location = 0) out vec4 fragColor;

void main() {
    // ColorModulator.w: 0 a square, as the blocks are; 1 a diamond; 2 round, and brightest in the middle.
    vec2 from = abs(corner) * ModelOffset.z;
    float away = ColorModulator.w < 0.5 ? max(from.x, from.y) : ColorModulator.w < 1.5 ? from.x + from.y : length(from);
    float edge = ColorModulator.w < 1.5 ? 1.0 : 0.4;
    // The mark itself, and a glow that ends at the edge.
    float most = ColorModulator.w < 1.5 ? 0.35 : 1.0;
    float glow = away <= edge ? 1.0 : most * max(0.0, ModelOffset.z - away) / max(ModelOffset.z - edge, 0.001);
    fragColor = vec4(vertexColor.rgb * glow, glow);
}
