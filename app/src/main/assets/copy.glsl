#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D frame;
void main() { color = vec4(texture(frame, uv).rgb, 1.); }
