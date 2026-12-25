// Reads sensor data: one color per pixel, in rows of red-green and green-blue.
uniform usampler2D sensor;
uniform vec4 crop; // Visible area in pixels: left, top, width, height.
uniform float turn; // Clockwise degrees that make the picture upright.
uniform vec2 level; // Black, and the range up to white.
uniform vec3 gain;

// The sensor pixel under a point of the upright picture.
vec2 sensorAt(vec2 p) {
    if (turn == 90.) p = vec2(p.y, 1. - p.x);
    else if (turn == 180.) p = 1. - p;
    else if (turn == 270.) p = vec2(1. - p.y, p.x);
    return crop.xy + p * crop.zw;
}

float light(ivec2 at) {
    return (float(texelFetch(sensor, at, 0).r) - level.x) / level.y;
}

// Spreads out the shadows, which makes noise about equally strong in dark and bright areas. The
// small offset leaves room for noise around black.
vec3 tone(vec3 v) {
    // A clipped color would tint bright lamps.
    float top = max(v.r, max(v.g, v.b));
    v *= gain;
    v = mix(v, vec3(max(v.r, max(v.g, v.b))), smoothstep(.9, 1., top));
    return sqrt(max(v + .03, 0.));
}
