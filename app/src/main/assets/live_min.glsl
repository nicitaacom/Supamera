#version 300 es
precision highp float;
uniform highp sampler2D candidates;
out vec4 color;

// Reduce the search to one camera shift on the GPU, 64x64 -> 8x8 -> 1x1.
void main() {
    ivec2 origin=ivec2(gl_FragCoord.xy)*8;
    float best=1e6;
    vec4 winner=vec4(0.);
    for(int y=0;y<8;y++) for(int x=0;x<8;x++){
        vec4 v=texelFetch(candidates,origin+ivec2(x,y),0);
        float cost=dot(v.ba,vec2(256.,1.));
        if(cost<best){best=cost;winner=v;}
    }
    color=winner;
}
