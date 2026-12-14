#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D prevFrame,nextFrame,vectors;
uniform vec2 pixel;
uniform float t;
void main(){
    vec4 flow=texture(vectors,uv);
    vec2 delta=(flow.xy*255.-128.)*pixel*(.25/max(.20,flow.z));
    vec3 a=texture(prevFrame,uv-delta*t).rgb;
    vec3 b=texture(nextFrame,uv+delta*(1.-t)).rgb;
    float mismatch=smoothstep(.2,.62,length(a-b));
    float phase=mix(step(.5,t),t,flow.w*(1.-mismatch));
    color=vec4(mix(a,b,phase),1.);
}
