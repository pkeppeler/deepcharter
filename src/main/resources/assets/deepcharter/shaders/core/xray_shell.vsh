#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// ModelOffset: the view's height in pixels, how many of them a block is wide where the shell is full, and how bright the
// shell is at the least.

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vertexColor;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // Behind the eye the width would turn negative, on a face that reaches round it.
    float pixels = abs(ProjMat[1][1]) * ModelOffset.x / 2.0 / max(gl_Position.w, 0.1);
    vertexColor = vec4(Color.rgb, Color.a * clamp(pixels / ModelOffset.y, ModelOffset.z, 1.0));
}
