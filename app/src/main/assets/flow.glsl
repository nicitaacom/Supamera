#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D prevFrame,nextFrame;
uniform vec2 pixel;
// Estimate a symmetric displacement about the midpoint of each tile. Mip levels
// make the coarse pass tolerant to noise. The center candidate wins flat regions.
float cost(vec2 d,float level) {
    vec2 stride=pixel*exp2(level+1.);
    float total=0.;
    for(int i=-1;i<=1;i++) for(int j=-1;j<=1;j++){
        vec2 q=uv+vec2(i,j)*stride;
        vec3 a=textureLod(prevFrame,q-d*.5,level).rgb;
        vec3 b=textureLod(nextFrame,q+d*.5,level).rgb;
        total+=dot(abs(a-b),vec3(.22,.6,.18));
    }
    return total+dot(d,d)*28.;
}
void main() {
    vec2 delta=vec2(0.);
    float score=0.;
    for(int i=4;i>=0;i--){
        vec2 stride=pixel*exp2(float(i));
        float level=max(float(i)-1.,0.);
        score=cost(delta,level);
        vec2 best=delta;
        for(int x=-1;x<=1;x++)for(int y=-1;y<=1;y++){
            if(x==0 && y==0)continue;
            vec2 test=delta+vec2(x,y)*stride;
            float s=cost(test,level);
            if(s<score){score=s;best=test;}
        }
        delta=best;
    }
    float baseline=cost(vec2(0.),0.);
    float trust=(1.-smoothstep(.35,1.2,score))*smoothstep(.025,.16,baseline-score);
    // Store confidence-weighted motion so filtering across a flat tile
    // preserves the neighboring edge's velocity instead of slowing it twice.
    color=vec4((128.+delta/pixel*(4.*trust))/255.,trust,1.-smoothstep(.75,2.1,score));
}
