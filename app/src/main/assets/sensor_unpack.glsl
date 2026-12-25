#version 300 es
precision highp float;
precision highp int;
precision highp usampler2D;
out uvec4 value;
uniform usampler2D bytes;

// Four pixels take five bytes. The fifth holds their two low bits.
void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    int group = at.x / 4 * 5, part = at.x & 3;
    uint high = texelFetch(bytes, ivec2(group + part, at.y), 0).r;
    uint low = texelFetch(bytes, ivec2(group + 4, at.y), 0).r;
    value = uvec4((high << 2) | ((low >> uint(part * 2)) & 3u), 0u, 0u, 1u);
}
