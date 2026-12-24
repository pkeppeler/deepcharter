#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 corner;

layout(location = 0) out vec4 fragColor;

void main() {
    // Square, as the blocks and the screen's pixels are: the mark itself, and a glow that ends at the edge.
    float away = max(abs(corner.x), abs(corner.y)) * ModelOffset.z;
    float glow = away <= 1.0 ? 1.0 : 0.35 * (ModelOffset.z - away) / max(ModelOffset.z - 1.0, 0.001);
    fragColor = vec4(vertexColor.rgb * glow, glow);
}
