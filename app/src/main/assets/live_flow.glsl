#version 300 es
precision highp float;
out vec4 color;
uniform sampler2D prevFrame,nextFrame;
uniform vec2 pixel;

// One fragment per candidate camera translation, from -32 to +31 pixels.
// Use the same well-spaced sample points for every candidate. A regular grid
// can miss an entire narrow vertical light or line up with repeating textures.
void main() {
    vec2 shift=floor(gl_FragCoord.xy)-32.;
    vec2 delta=shift*pixel;
    vec2 extent=max(vec2(.25),1.-66.*pixel);
    float loss=0.;
    for(int i=0;i<256;i++){
        vec2 s=vec2(float(i)+.5,float((i*159)%256)+.5)/256.;
        vec2 p=.5+(s-.5)*extent;
        float a=texture(prevFrame,p).a;
        float b=texture(nextFrame,p+delta).a;
        loss+=abs(a-b);
    }
    // Favor a stationary frame in low light. Reject a large shift that only
    // slightly improves a noisy match. Store two bytes of error in BA.
    float cost=loss*255.+length(shift)*3.;
    if(shift==vec2(0.)) cost=max(0.,cost*.96-24.);
    cost=min(65535.,floor(cost+.5));
    color=vec4(shift+128.,floor(cost/256.),mod(cost,256.))/255.;
}
