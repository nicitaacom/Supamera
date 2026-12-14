#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D prevFrame,nextFrame,pan;
uniform vec2 pixel;
uniform float t;
uniform float gate;
#include "gate.glsl"

void main(){
    if(t>=1.) {
        color=vec4(filmGate(texture(nextFrame,uv).rgb,uv,gate),1.);
        return;
    }
    vec4 match=texelFetch(pan,ivec2(0),0);
    // One rigid translation keeps straight edges straight. For cuts and
    // unrelated frames use the nearer exposure without displacing it.
    bool cut=match.b>.12;
    vec2 delta=cut ? vec2(0.) : (round(match.xy*255.)-128.)*pixel;
    vec2 p=uv-delta*t, q=uv+delta*(1.-t);
    vec4 a=texture(prevFrame,p), b=texture(nextFrame,q);
    float nearer=step(.5,t);
    float phase=cut ? nearer : mix(t,nearer,smoothstep(.22,.55,abs(a.a-b.a)));
    // Newly uncovered borders have only one valid source.
    if(any(greaterThan(abs(p-.5),vec2(.5)))) phase=1.;
    if(any(greaterThan(abs(q-.5),vec2(.5)))) phase=0.;
    color=vec4(filmGate(mix(a.rgb,b.rgb,phase),uv,gate),1.);
}
