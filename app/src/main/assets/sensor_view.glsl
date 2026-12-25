#version 300 es
precision highp float;
precision highp int;
precision highp usampler2D;
in vec2 uv;
out vec4 color;
#include "sensor.glsl"

// Half-size picture for lining up: one color from each block of four sensor pixels.
void main() {
    ivec2 at = ivec2(sensorAt(uv)) / 2 * 2;
    float green = (light(at + ivec2(1, 0)) + light(at + ivec2(0, 1))) / 2.;
    color = vec4(tone(vec3(light(at), green, light(at + 1))), 1.);
}
