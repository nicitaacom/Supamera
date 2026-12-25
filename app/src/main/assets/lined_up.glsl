uniform sampler2D first;
uniform sampler2D next;
uniform vec2 pixel;
uniform vec3 moveX, moveY; // Movement from the first exposure: center, across, down.
uniform float limit;

vec2 moved(vec2 p) {
    vec3 at = vec3(1., p - .5);
    return vec2(dot(moveX, at), dot(moveY, at));
}

// Where [p] of the first exposure lies in the next one.
vec2 inNext(vec2 p) {
    // The movement is measured halfway between both exposures.
    return p + moved(p + moved(p) * .5);
}

// Largest average color difference in nine spots, spaced out by [gap] pixels.
float change(vec2 p, vec2 q, float gap) {
    vec3 diff = vec3(0.);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 o = vec2(x, y) * gap * pixel;
        diff += texture(next, q + o).rgb - texture(first, p + o).rgb;
    }
    diff = abs(diff) / 9.;
    return max(diff.r, max(diff.g, diff.b));
}

// 1 where both exposures show the same, 0 where something moved. A face or hand that moved keeps
// the first exposure. Averaging it would leave a ghost.
float sameness(vec2 p, vec2 q) {
    if (any(greaterThan(abs(q - .5), vec2(.5)))) return 0.;
    // The close look finds thin things, such as hair or a cable, that the wide one misses.
    float same = 1. - smoothstep(limit, limit * 2., change(p, q, 4.));
    return same * (1. - smoothstep(limit * 2., limit * 4., change(p, q, 1.)));
}
