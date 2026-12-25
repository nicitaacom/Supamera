#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D merged; // Average of the exposures so far.
uniform sampler2D first;
uniform sampler2D next;
uniform vec2 pixel;
uniform vec3 moveX, moveY; // Movement from the first exposure: center, across, down.
uniform float share, limit;

vec2 moved(vec2 p) {
    vec3 at = vec3(1., p - .5);
    return vec2(dot(moveX, at), dot(moveY, at));
}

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

// Largest average color difference in nine spots, spaced out by [gap] pixels.
float change(vec2 q, float gap) {
    vec3 diff = vec3(0.);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 o = vec2(x, y) * gap * pixel;
        diff += texture(next, q + o).rgb - texture(first, uv + o).rgb;
    }
    diff = abs(diff) / 9.;
    return max(diff.r, max(diff.g, diff.b));
}

void main() {
    // The movement is measured halfway between both exposures.
    vec2 shift = moved(uv + moved(uv) * .5);
    vec2 q = uv + shift;
    // A face or hand that moved keeps the first exposure. Averaging it would leave a ghost.
    // The close look finds thin things, such as hair or a cable, that the wide one misses.
    float same = 1. - smoothstep(limit, limit * 2., change(q, 4.));
    same *= 1. - smoothstep(limit * 2., limit * 4., change(q, 1.));
    if (any(greaterThan(abs(q - .5), vec2(.5)))) same = 0.;
    color = vec4(mix(texture(merged, uv).rgb, sharp(q), share * same), 1.);
}
