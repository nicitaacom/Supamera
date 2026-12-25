#version 300 es
precision highp float;
precision highp int;
precision highp usampler2D;
precision highp sampler2D;
out vec4 color;
uniform sampler2D sums;
uniform sampler2D weights;
uniform float top; // First row of this strip.
#include "sensor.glsl"

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy) - ivec2(0, int(top));
    vec3 v = texelFetch(sums, at, 0).rgb / max(texelFetch(weights, at, 0).rgb, 1e-4);
    v = tone(v);
    // Lamps can be many times brighter than the photo. Fit them in below 1.
    color = vec4(v / (1. + v), 1.);
}
