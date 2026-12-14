#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D prevFrame,nextFrame;
uniform vec2 pixel;

// One vector per small tile, once per camera pair. The live path samples
// only a cross around each candidate so it never needs a full mip pyramid.
float difference(vec2 p, vec2 offset) {
    vec3 a=texture(prevFrame,p-offset).rgb;
    vec3 b=texture(nextFrame,p+offset).rgb;
    return abs(dot(a-b,vec3(.25,.625,.125)));
}
float cost(vec2 d,vec2 stepSize) {
    vec2 shift=d*pixel*.5;
    vec2 dx=vec2(stepSize.x,0.),dy=vec2(0.,stepSize.y);
    return difference(uv,shift)+difference(uv+dx,shift)+difference(uv-dx,shift)
        +difference(uv+dy,shift)+difference(uv-dy,shift)+dot(d,d)*.000028;
}
void main() {
    vec2 delta=vec2(0.);
    float error=0.;
    float stride=16.;
    for(int pass=0;pass<5;pass++){
        vec2 spread=pixel*max(6.,stride);
        error=cost(delta,spread);
        vec2 winner=delta;
        for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++){
            if(i==0 && j==0) continue;
            vec2 test=delta+vec2(i,j)*stride;
            float candidate=cost(test,spread);
            if(candidate<error) {winner=test;error=candidate;}
        }
        delta=winner;
        stride*=.5;
    }
    float gain=cost(vec2(0.),pixel*6.)-error;
    float trust=(1.-smoothstep(.15,.55,error))*smoothstep(.04,.20,gain);
    color=vec4((128.+delta*(4.*trust))/255.,trust,1.-smoothstep(.3,1.05,error));
}
