#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D merged; // Average of the exposures so far.
uniform float share;
uniform float hold; // Above 0 if the camera shook during the first exposure.
#include "lined_up.glsl"

// Reading between two pixels blurs a little. A video repeats that on every frame,
// so use a curve through four pixels (Catmull-Rom) to keep fine detail.
vec3 sharp(vec2 p) {
    vec2 at = p / pixel;
    vec2 center = floor(at - .5) + .5;
    vec2 f = at - center;
    vec2 w0 = f * (-.5 + f * (1. - .5 * f));
    vec2 w1 = 1. + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (.5 + f * (2. - 1.5 * f));
    vec2 w3 = f * f * (-.5 + .5 * f);
    vec2 w12 = w1 + w2;
    vec2 p0 = (center - 1.) * pixel, p3 = (center + 2.) * pixel;
    vec2 p12 = (center + w2 / w12) * pixel;
    vec4 sum = vec4(texture(next, p12).rgb, 1.) * w12.x * w12.y;
    sum += vec4(texture(next, vec2(p0.x, p12.y)).rgb, 1.) * w0.x * w12.y;
    sum += vec4(texture(next, vec2(p3.x, p12.y)).rgb, 1.) * w3.x * w12.y;
    sum += vec4(texture(next, vec2(p12.x, p0.y)).rgb, 1.) * w12.x * w0.y;
    sum += vec4(texture(next, vec2(p12.x, p3.y)).rgb, 1.) * w12.x * w3.y;
    return clamp(sum.rgb / sum.a, 0., 1.);
}

// A smear spreads light but keeps its average, so compare areas wider than the smear.
float alike(vec2 p, vec2 q) {
    if (any(greaterThan(abs(q - .5), vec2(.5)))) return 0.;
    vec3 diff = vec3(0.);
    for (int y = -3; y <= 3; y++) for (int x = -3; x <= 3; x++) {
        vec2 o = vec2(x, y) * 8. * pixel;
        // Level 3 averages 8 x 8 pixels. Single pixels would hit or miss thin strokes.
        diff += textureLod(next, q + o, 3.).rgb - textureLod(first, p + o, 3.).rgb;
    }
    diff = abs(diff) / 49.;
    return 1. - smoothstep(.05, .10, max(diff.r, max(diff.g, diff.b)));
}

void main() {
    vec2 q = inNext(uv);
    float past = share * sameness(uv, q);
    if (hold > 0.) past = max(past, hold * alike(uv, q));
    color = vec4(mix(texture(merged, uv).rgb, sharp(q), past), 1.);
}
