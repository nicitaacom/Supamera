#version 300 es
precision highp float;
precision highp sampler2D;

uniform sampler2D photo;
uniform highp sampler3D colors; // The table ColorModel chose for this photo.
uniform float learned;
uniform vec4 bounds; // Valid input, including a one-pixel overlap at internal tile edges.
uniform vec4 scene;  // Estimated noise in 8-bit levels, shadows, highlights, contrast.
out vec4 color;

#include "enhance_model.glsl"

const vec3 luma = vec3(.2126, .7152, .0722);
float smallest(vec4 x) { return min(min(x.r, x.g), min(x.b, x.a)); }
float largest(vec4 x) { return max(max(x.r, x.g), max(x.b, x.a)); }

vec3 tap(ivec2 p) {
    return texelFetch(photo, clamp(p, ivec2(bounds.xy), ivec2(bounds.zw)), 0).rgb;
}

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy) + 1;
    vec3 c = tap(p);
    vec3 n = tap(p + ivec2(0, 1)), s = tap(p - ivec2(0, 1));
    vec3 e = tap(p + ivec2(1, 0)), w = tap(p - ivec2(1, 0));
    vec3 ne = tap(p + ivec2(1, 1)), sw = tap(p - ivec2(1, 1));
    vec3 se = tap(p + ivec2(1,-1)), nw = tap(p - ivec2(1,-1));
    vec3 mean = (n+s+e+w+ne+sw+se+nw) * .125;

    // The network sees four pairs of opposite neighbours at each pixel.
    vec4 a = vec4(dot(n,luma), dot(e,luma), dot(ne,luma), dot(se,luma));
    vec4 b = vec4(dot(s,luma), dot(w,luma), dot(sw,luma), dot(nw,luma));
    float sigma = scene.x;
    float scale = 255. / (sigma + 3.);
    vec4 delta = ((a + b) * .5 - dot(c,luma)) * scale;
    vec4 pair = abs(delta);
    vec4 dif = abs(a - b) * (.5 * scale);
    vec4 avg = vec4(.25);
    vec4 f1 = vec4(abs(dot(delta,avg)), dot(pair,avg), smallest(pair), largest(pair));
    vec4 f2 = vec4(dot(dif,avg), smallest(dif), largest(dif), sigma / (sigma + 3.));
    float amount = restoreAmount(min(f1,vec4(6.)), min(f2,vec4(6.)));

    // Protect high-contrast and equal-luminance colour boundaries, including text.
    vec3 spread = abs(mean - c);
    float edge = max(spread.r, max(spread.g, spread.b));
    float mask = 1. - smoothstep(.032 + sigma * .006, .112 + sigma * .009, edge);
    vec3 rgb = c + (mean - c) * (mask * clamp(amount, -.32, .91));
    vec3 lo = min(min(n,s),min(e,w)), hi = max(max(n,s),max(e,w));
    rgb = clamp(rgb, min(c,lo), max(c,hi));

    // Correct exposure gently. Solid black and white stay fixed.
    float y = dot(rgb,luma);
    float k = scene.y * (1.-y) - scene.z * y + scene.w * (2.*y - 1.);
    rgb += k * rgb * (1. - rgb);
    float chroma = max(rgb.r,max(rgb.g,rgb.b)) - min(rgb.r,min(rgb.g,rgb.b));
    if (learned > .5) rgb = texture(colors, (clamp(rgb,0.,1.) * 32. + .5) / 33.).rgb;
    else rgb += (rgb - dot(rgb,luma)) * (.055 * (1. - chroma));
    color = vec4(clamp(rgb,0.,1.),1.);
}
