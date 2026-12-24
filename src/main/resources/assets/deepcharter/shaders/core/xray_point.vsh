#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// The middle of a mark, the same for its four corners; its alpha is its width in half blocks.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out vec2 corner;

void main() {
    int at = gl_VertexIndex % 4;
    corner = vec2(at == 1 || at == 2 ? 1.0 : -1.0, at >= 2 ? 1.0 : -1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // ModelOffset holds the least reach of a mark, of the view's width and height, and how much wider its glow is.
    vec2 reach = vec2(ProjMat[0][0], ProjMat[1][1]) * Color.a * 255.0 / 4.0;
    vec2 least = ModelOffset.xy * gl_Position.w;
    gl_Position.xy += corner * max(reach, least) * ModelOffset.z;
    // One drawn larger than it is grows dim instead, so that a mine seen from afar is not all marks.
    vertexColor = vec4(Color.rgb * sqrt(min(reach.y / least.y, 1.0)), 1.0);
}
