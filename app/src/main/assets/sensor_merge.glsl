#version 300 es
precision highp float;
precision highp int;
precision highp usampler2D;
in vec2 uv;
layout(location = 0) out vec4 sum;
layout(location = 1) out vec4 weight;
uniform float spread; // Reach of one sensor pixel, in sensor pixels.
#include "sensor.glsl"
#include "lined_up.glsl"

// Collects the sensor pixels around each photo pixel. The hand moves a little between exposures,
// so together they fill in the colors a single one has to guess.
void main() {
    vec2 q = inNext(uv);
    float same = sameness(uv, q);
    vec2 p = sensorAt(q);
    ivec2 center = ivec2(floor(p)), size = textureSize(sensor, 0);
    vec3 total = vec3(0.), count = vec3(0.);
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        ivec2 at = center + ivec2(x, y);
        if (any(lessThan(at, ivec2(0))) || any(greaterThanEqual(at, size))) continue;
        vec2 away = vec2(at) + .5 - p;
        float w = exp(-dot(away, away) / (2. * spread * spread));
        int site = (at.x & 1) + (at.y & 1);
        vec3 one = vec3(site == 0, site == 1, site == 2) * w;
        total += one * light(at);
        count += one;
    }
    sum = vec4(total * same, 1.);
    weight = vec4(count * same, 1.);
}
