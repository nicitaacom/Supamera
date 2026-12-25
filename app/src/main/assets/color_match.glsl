#version 300 es
precision highp float;
precision highp sampler2D;
precision highp sampler3D;
in vec2 uv;
out vec4 color;
uniform sampler2D photo;
uniform sampler3D red, green, blue; // Weights for each area and brightness, see ColorMatch.
uniform vec2 pixel;
uniform float sharpen, dither;

const vec3 gray = vec3(.299, .587, .114);

// Collecting several sensor pixels for each photo pixel blurs a little. Give edges that back, but
// leave out differences as small as noise.
vec3 crisp(vec3 v) {
    vec3 around = texture(photo, uv + vec2(pixel.x, 0.)).rgb + texture(photo, uv - vec2(pixel.x, 0.)).rgb;
    around += texture(photo, uv + vec2(0., pixel.y)).rgb + texture(photo, uv - vec2(0., pixel.y)).rgb;
    float edge = dot(v - around * .25, gray);
    return max(v + sharpen * edge * smoothstep(.004, .012, abs(edge)), 0.);
}

void main() {
    vec4 v = vec4(crisp(texture(photo, uv).rgb), 1.);
    vec3 at = vec3(uv, min(dot(v.rgb, gray) * 1.25, 1.));
    vec3 c = vec3(dot(texture(red, at), v), dot(texture(green, at), v), dot(texture(blue, at), v));
    // Hide the steps between 8-bit tones in smooth, dark walls.
    c += (fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(.06711056, .00583715)))) - .5) * dither;
    color = vec4(clamp(c, 0., 1.), 1.);
}
