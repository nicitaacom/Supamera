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

void main() {
    // The movement is measured halfway between both exposures.
    vec2 shift = moved(uv + moved(uv) * .5);
    vec2 q = uv + shift;
    vec3 diff = vec3(0.);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 o = vec2(x, y) * 4. * pixel;
        diff += texture(next, q + o).rgb - texture(first, uv + o).rgb;
    }
    diff = abs(diff) / 9.;
    // A face or hand that moved keeps the first exposure. Averaging it would leave a ghost.
    float same = 1. - smoothstep(limit, limit * 2., max(diff.r, max(diff.g, diff.b)));
    if (any(greaterThan(abs(q - .5), vec2(.5)))) same = 0.;
    color = vec4(mix(texture(merged, uv).rgb, texture(next, q).rgb, share * same), 1.);
}
