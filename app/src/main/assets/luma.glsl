#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D frame;
uniform float level;
// A small brightness copy for measuring camera movement. The mip level
// averages sensor noise before the CPU reads it back.
void main(){
    color=vec4(vec3(dot(textureLod(frame,uv,level).rgb,vec3(.2126,.7152,.0722))),1.);
}
