#version 300 es
precision highp float;
precision highp sampler3D;
in vec2 uv;
out vec4 color;
#ifdef LIVE_CAMERA
uniform highp samplerExternalOES frame;
uniform sampler2D previous;
uniform float hasPrevious;
// CAMERA_UV
#else
uniform sampler2D frame;
uniform sampler3D colors; // The table ColorModel chose for this clip.
uniform float learned, roll;
#endif
uniform float neutral, night;
uniform sampler3D cube;
uniform vec2 pixel;
uniform vec4 balance, tone, glow, damage, options, guide, transform;
uniform float time,defocus,denoise;
uniform float motionInput;
const vec3 weights = vec3(.2126,.7152,.0722);
#include "gate.glsl"

float random(vec2 p) {
    vec3 v=fract(p.xyx*vec3(.1031,.1030,.0973));
    v+=dot(v,v.yzx+33.33);
    return fract((v.x+v.y)*v.z);
}
vec3 src(vec2 p) {
#ifdef LIVE_CAMERA
    return texture(frame,sensorUV(p)).rgb;
#else
    return texture(frame,p).rgb;
#endif
}
// Use a robust local guide. Comparing every tap to the noisy center alone
// isolates bright speckles and makes them stand out after lifting shadows.
vec4 nightNeighbor(vec3 reference, vec3 sampleColor, float cutoff) {
    vec3 d=sampleColor-reference;
    float y=dot(d,weights);
    float weight=1.-smoothstep(.0024,cutoff,y*y+.12*dot(d,d));
    return vec4(sampleColor,1.)*weight;
}

vec4 nightDiagonals(vec2 p, vec3 reference, float radius) {
    vec2 d=pixel*radius, r=vec2(d.x,-d.y);
    // Bilinear averages have less noise. Be stricter so a tap straddling a
    // narrow bright line cannot paint a pale fringe beside it.
    return nightNeighbor(reference,src(p+d),.011)+nightNeighbor(reference,src(p-d),.011)
        +nightNeighbor(reference,src(p+r),.011)+nightNeighbor(reference,src(p-r),.011);
}

vec3 cleanNight(vec2 p, vec3 c, vec3 left, vec3 right, vec3 top, vec3 bottom) {
    vec3 lo=min(min(left,right),min(top,bottom));
    vec3 hi=max(max(left,right),max(top,bottom));
    vec3 mid=(left+right+top+bottom-lo-hi)*.5;
    float difference=abs(dot(mid-c,weights));
    // A lone noisy pixel surrounded by similar neighbors can be farther
    // from their median than an edge. Keep thin lines and point lights.
    float uniformity=1.-smoothstep(.04,.11,dot(hi-lo,weights));
    float edge=mix(smoothstep(.060,.135,difference),smoothstep(.15,.29,difference),uniformity);
    vec3 reference=mix(c,mid,.75*(1.-edge));
    vec4 local=vec4(c,1.)+nightNeighbor(reference,left,.025)+nightNeighbor(reference,right,.025)
        +nightNeighbor(reference,top,.025)+nightNeighbor(reference,bottom,.025)
        +nightDiagonals(p,reference,1.5)*1.5;
    // Fractional offsets use the texture's bilinear samples to reach beyond
    // the 2x2 color blocks in camera and video frames.
    vec2 x=vec2(pixel.x*2.5,0.), y=vec2(0.,pixel.y*2.5);
    vec4 wide=local+2.*(nightNeighbor(reference,src(p+x),.014)+nightNeighbor(reference,src(p-x),.014)
        +nightNeighbor(reference,src(p+y),.014)+nightNeighbor(reference,src(p-y),.014));
    if(denoise>.7) wide+=nightDiagonals(p,reference,3.5)*2.;
    vec3 nearColor=local.rgb/local.a, farColor=wide.rgb/wide.a;
    // Smooth colored blotches over a wider area than brightness detail.
    // Estimate strength from the neighborhood, avoiding a noisy cutoff.
    float shade=1.-smoothstep(.10,.62,dot(nearColor,weights));
    float amount=mix(.40,.94,shade)+.16*(denoise-.56);
    vec3 fine=mix(nearColor,farColor,shade*.54);
    float light=dot(mix(c,fine,amount),weights);
    vec3 chroma=mix(c,farColor,.75+.23*shade);
    return clamp(chroma+(light-dot(chroma,weights)),0.,1.);
}

#ifdef LIVE_CAMERA
// Only reuse a previous exposure where the signal agrees. A moving edge,
// changing light or color change should take effect in the very first frame.
vec3 steadyNight(vec3 c) {
    if(hasPrevious<.5) return c;
    vec3 d=texture(previous,uv).rgb-c;
    float change=abs(dot(d,weights));
    float channel=max(abs(d.r),max(abs(d.g),abs(d.b)));
    float match=(1.-smoothstep(.012,.050,change))*(1.-smoothstep(.028,.090,channel));
    float shade=1.-smoothstep(.24,.68,dot(c,weights));
    return c+d*(match*shade*(.40+.25*denoise));
}
#endif

// Keep faint chroma noise from becoming colored patches when lifting near-black values.
vec3 cleanBlacks(vec3 c, float lum) {
    float spread=max(c.r,max(c.g,c.b))-min(c.r,min(c.g,c.b));
    float lowSignal=(1.-smoothstep(.015,.07,lum))*(1.-smoothstep(.03,.08,spread));
    return mix(c,vec3(lum),lowSignal);
}

vec3 nightTone(vec3 c, float lum) {
    // Scale all channels together. A saturated sign can have low luminance
    // even when one channel is already close to clipping.
    float peak=max(c.r,max(c.g,c.b));
    // A gentle toe limits the gain on the darkest few sensor levels.
    float light=1.30*tone.x+.7*guide.w;
    float lift=light*(1.-peak)*(1.-peak)/(1.+2.*lum);
    float shoulder=(tone.y+.35*options.w)*.28*max(peak-.58,0.);
    float gain=1.+lift*lum/(lum+.020);
    return c*(gain-shoulder/max(.001,peak));
}

void main() {
#ifdef NIGHT_INPUT
    vec2 x=vec2(pixel.x,0.), y=vec2(0.,pixel.y);
    vec3 center=src(uv);
    vec3 clean=cleanNight(uv,center,src(uv-x),src(uv+x),src(uv-y),src(uv+y));
    color=vec4(mix(center,steadyNight(clean),options.x),1.);
#else
    vec2 p = (uv-.5)*transform.xy;
#ifndef LIVE_CAMERA
    float wide=pixel.y/pixel.x; // Turn in real pixels, or the picture would skew.
    p=vec2(cos(roll)*p.x-sin(roll)*p.y/wide, sin(roll)*p.x*wide+cos(roll)*p.y);
#endif
    p+=.5+transform.zw;
    vec2 radius = abs(uv-.5)*2.;
    float stamp=floor(time*24.);
    float vhs=damage.w;
    if(vhs>0.) p.x+=.004*vhs*(random(vec2(floor(p.y*180.),stamp))-.5);
    vec3 inputColor=clamp(src(p),0.,1.);
    vec3 c=inputColor;
    if(defocus>.001){
        // A feathered oval keeps the center sharp. A rotating disc avoids axial blur streaks.
        float amount=defocus*smoothstep(.29,.92,length(radius));
        if(amount>.01){
            vec2 dir=vec2(1.,0.);
            vec3 sum=c;
            float weight=1.;
            for(int i=1;i<=16;i++){
                dir=mat2(-.73737,.67549,-.67549,-.73737)*dir;
                vec3 sampleColor=src(p+dir*sqrt(float(i))*.0038*amount*pixel/max(pixel.x,pixel.y));
                float glowWeight=1.+dot(sampleColor,sampleColor);
                sum+=sampleColor*glowWeight;
                weight+=glowWeight;
            }
            c=sum/weight;
        }
    }
    float lum=clamp(dot(c,weights),0.,1.);
    float shadowNoise=night>.5 ? denoise : denoise*(1.-smoothstep(.17,.48,lum));
    if(guide.w>0. && night<.5) c=cleanBlacks(c,lum);
    float edge=0.;
    if (guide.x>.5 || guide.z>.0 || shadowNoise>.001) {
        vec3 left=src(p-vec2(pixel.x,0)), right=src(p+vec2(pixel.x,0));
        vec3 top=src(p+vec2(0,pixel.y)), bottom=src(p-vec2(0,pixel.y));
        vec3 avg=(left+right+top+bottom)*.25;
        edge=abs(dot(inputColor-avg,weights));
        // Suppress low-contrast shadow speckles. Reject neighbors across a
        // strong edge so thin lights and lettering keep their true outline.
        if(shadowNoise>.001 && defocus<=.001) {
            if(night>.5) {
                c=cleanNight(p,inputColor,left,right,top,bottom);
            } else {
                vec3 diff=avg-c;
                float amount=shadowNoise*(1.-smoothstep(.0016,.020,dot(diff,diff)));
                c+=amount*diff;
            }
            lum=clamp(dot(c,weights),0.,1.);
        }
        if(guide.z>0.) {
            // Recover fine detail without pushing the rim of a bright object
            // outside the range of its original neighborhood.
            vec3 lo=min(c,min(min(left,right),min(top,bottom)));
            vec3 hi=max(c,max(max(left,right),max(top,bottom)));
            float strength=guide.z*(1.-shadowNoise)*(1.-smoothstep(.06,.20,edge));
            c=clamp(c+(c-avg)*strength,lo,hi);
        }
    }
#ifndef LIVE_CAMERA
    if(learned>.5) {
        c=texture(colors,(clamp(c,0.,1.)*32.+.5)/33.).rgb;
        lum=dot(c,weights);
        inputColor=c;
    }
#endif
    if(neutral>.5){
        // Apply one gain to all channels, preserving the camera's channel ratios.
        float lift=guide.w*1.35*pow(1.-lum,3.)*min(1.,lum*16.);
        float roll=options.w*.48*max(0.,lum-.60)/max(lum,.001);
        float contrast=options.w*.36*(lum-.44)*smoothstep(.0,.25,lum)*(1.-smoothstep(.60,1.,lum));
        float gain=1.+lift-roll+contrast/max(lum,.001);
        c*=min(gain,1./max(.001,max(c.r,max(c.g,c.b))));
    } else {
        if(night>.5) {
            // Night denoises from the original samples, so clean chroma afterwards.
            c=nightTone(cleanBlacks(c,lum),lum);
        } else {
            float shadows=tone.x+guide.w;
            float protect=tone.y+options.w;
            float toe=shadows*pow(1.-lum,3.)*min(1.,lum*16.);
            c=c*(1.+toe*1.35) - protect*max(vec3(0.),c-.60)*.48;
            if(options.w>0.) c+=.11*(c-.44)*smoothstep(.0,.25,lum)*(1.-smoothstep(.60,1.,lum));
        }
        c*=vec3(1.+balance.x*.31+balance.y*.12,1.-balance.y*.19,1.-balance.x*.34+balance.y*.12);
        c+=tone.w*mix(vec3(-.09,.05,.09),vec3(.12,.025,-.11),smoothstep(.18,.75,lum));
        c=mix(vec3(dot(c,weights)),c,1.+balance.w);
        c=(c-.43)*(1.+balance.z*.76)+.43;
        c=mix(c,vec3(.20)+c*.66,tone.z);
        if(glow.x+glow.y>0.) {
            vec2 d=max(pixel*4.,vec2(.0028));
            vec3 shine=(src(p+d)+src(p-d)+src(p+d*vec2(-1,1))+src(p+d*vec2(1,-1)))*.25;
            vec3 bright=max(shine-.55,vec3(0));
            c+=glow.x*bright*.7+glow.y*dot(bright,weights)*vec3(.95,.18,.04)*(1.-lum);
        }
        if(vhs>0.){
            c.r=mix(c.r,src(p+vec2(.004,0)).r,vhs);
            c*=1.-vhs*.09*(.5+.5*sin(p.y*1450.));
        }
        if(options.z>1.) {
            vec3 coord=(clamp(c,0.,1.)*(options.z-1.)+.5)/options.z;
            c=texture(cube,coord).rgb;
        }
        float grain=random(floor(gl_FragCoord.xy/(1.+options.y*2.))+stamp*7.)-.5;
        c+=grain*damage.x*.31*(1.-shadowNoise);
        c*=1.-glow.z*smoothstep(.22,1.35,length(radius));
        c+=glow.w*vec3(1.,.22,.04)*exp(-9.*uv.x)*(.75+.25*sin(time*2.4));
        if(damage.y>0.){
            float x=random(vec2(floor(stamp*.25),3.7));
            c+=damage.y*(1.-smoothstep(.0001,.001,abs(x-uv.x)))*.65;
        }
        c=mix(inputColor,c,options.x);
        if(motionInput<.5) c=filmGate(c,uv,damage.z);
    }
#ifdef LIVE_CAMERA
    // History contains the graded preview. Exclude animated effects and
    // exposure/focus guides from temporal smoothing.
    if(night>.5 && denoise>0. && damage.x+damage.y+damage.w+glow.w+guide.x+guide.y==0.)
        c=mix(c,steadyNight(c),options.x);
#endif
    if(guide.y>.5 && max(inputColor.r,max(inputColor.g,inputColor.b))>.97 &&
        fract((gl_FragCoord.x+gl_FragCoord.y)/14.)<.48) c*=.74;
    if(guide.x>.5) c*=1.-.27*smoothstep(.073,.135,edge)*(1.-smoothstep(.73,.96,lum));
    color=vec4(clamp(c,0.,1.),1.);
#ifdef LIVE_CAMERA
    // The preview's intermediate texture can carry clean luminance in alpha.
    // Grain, overlays and horizontal tape jitter must never drive the pan estimate.
    if(motionInput>.5) color.a=dot(vhs>0. ? src(uv) : inputColor,weights);
#endif
#endif
}
