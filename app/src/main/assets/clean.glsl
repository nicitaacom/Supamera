#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D photo;      // This size of the photo.
uniform sampler2D small;      // Half of it.
uniform sampler2D smallClean; // The same half without specks.
uniform vec2 pixel;
uniform float hasSmall, dither;
uniform vec2 noise; // Brightness and color noise at this size.

const mat3 split = mat3(.299, -.1687, .5, .587, -.3313, -.4187, .114, .5, -.0813);

// Take the large specks out first. Only the small ones are left to average here.
vec3 at(vec2 p) {
    vec3 c = textureLod(photo, p, 0.).rgb;
    if (hasSmall > .5) c += textureLod(smallClean, p, 0.).rgb - textureLod(small, p, 0.).rgb;
    return c;
}

void main() {
    vec3 center = at(uv);
    vec3 sum = center;
    float total = 1.;
    vec3 scale = 1. / vec3(noise.x, noise.yy);
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        if (x == 0 && y == 0) continue;
        vec3 c = at(uv + vec2(x, y) * pixel);
        vec3 d = (split * (c - center)) * scale;
        // Neighbours that differ by more than noise belong to another object.
        float w = exp(-dot(d, d) * .5 - float(x * x + y * y) * .154);
        sum += c * w;
        total += w;
    }
    vec3 c = sum / total;
    // Hide the steps between 8-bit tones in smooth, dark walls.
    c += (fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(.06711056, .00583715)))) - .5) * dither;
    color = vec4(clamp(c, 0., 1.), 1.);
}
