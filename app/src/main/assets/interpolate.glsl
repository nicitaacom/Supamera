#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D prevFrame,nextFrame;
uniform vec2 pixel;
// Camera movement as a fraction of the picture: center, change across, change down.
uniform vec3 moveX,moveY;
uniform float t;
// Catmull-Rom filter in nine bilinear taps. A single bilinear tap softens
// the shifted frames, so lettering would pulse between sharp and blurred.
vec3 sharp(sampler2D frame,vec2 p){
    vec2 at=p/pixel, base=floor(at-.5)+.5, f=at-base;
    vec2 w0=f*(-.5+f*(1.-.5*f)), w1=1.+f*f*(-2.5+1.5*f);
    vec2 w2=f*(.5+f*(2.-1.5*f)), w3=f*f*(-.5+.5*f);
    vec2 mid=w1+w2;
    vec2 p0=(base-1.)*pixel, p1=(base+w2/mid)*pixel, p2=(base+2.)*pixel;
    vec3 c=textureLod(frame,p1,0.).rgb*mid.x*mid.y;
    c+=textureLod(frame,vec2(p0.x,p0.y),0.).rgb*w0.x*w0.y+textureLod(frame,vec2(p2.x,p0.y),0.).rgb*w3.x*w0.y;
    c+=textureLod(frame,vec2(p0.x,p2.y),0.).rgb*w0.x*w3.y+textureLod(frame,vec2(p2.x,p2.y),0.).rgb*w3.x*w3.y;
    c+=textureLod(frame,vec2(p1.x,p0.y),0.).rgb*mid.x*w0.y+textureLod(frame,vec2(p1.x,p2.y),0.).rgb*mid.x*w3.y;
    c+=textureLod(frame,vec2(p0.x,p1.y),0.).rgb*w0.x*mid.y+textureLod(frame,vec2(p2.x,p1.y),0.).rgb*w3.x*mid.y;
    return clamp(c,0.,1.);
}
bool outside(vec2 p){ return any(greaterThan(abs(p-.5),vec2(.5))); }
void main(){
    // One smooth motion for the whole picture keeps lettering and edges straight.
    vec3 at=vec3(1.,uv-.5);
    vec2 delta=vec2(dot(moveX,at),dot(moveY,at));
    vec2 p=uv-delta*t, q=uv+delta*(1.-t);
    // Show the nearer exposure alone. Blending two leaves a double image of
    // anything that moves on its own. Borrow the other only at a bare border.
    bool next=t>=.5;
    if(next ? outside(q) && !outside(p) : outside(p) && !outside(q)) next=!next;
    color=vec4(next ? sharp(nextFrame,q) : sharp(prevFrame,p),1.);
}
