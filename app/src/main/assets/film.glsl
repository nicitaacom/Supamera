#version 300 es
precision highp float;
precision highp sampler3D;
in vec2 uv;
out vec4 color;
#ifdef LIVE_CAMERA
uniform highp samplerExternalOES frame;
// CAMERA_UV
#else
uniform sampler2D frame;
#endif
uniform float neutral;
uniform sampler3D cube;
uniform vec2 pixel;
uniform vec4 balance, tone, glow, damage, options, guide, transform;
uniform float time,defocus;
const vec3 weights = vec3(.2126,.7152,.0722);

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
void main() {
    vec2 p = (uv-.5)*transform.xy+.5+transform.zw;
    vec2 radius = abs(uv-.5)*2.;
    float stamp=floor(time*24.);
    float vhs=damage.w;
    if(vhs>0.) p.x+=.004*vhs*(random(vec2(floor(p.y*180.),stamp))-.5);
    vec3 inputColor=src(p);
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
    float lum=dot(c,weights);
    // Avoid turning faint sensor chroma noise into colored patches when lifting near-black values.
    if(guide.w>0.){
        float spread=max(c.r,max(c.g,c.b))-min(c.r,min(c.g,c.b));
        float lowSignal=(1.-smoothstep(.015,.07,lum))*(1.-smoothstep(.03,.08,spread));
        c=mix(c,vec3(lum),lowSignal);
    }
    float edge=0.;
    if (guide.x>.5 || guide.z>.0) {
        vec3 avg=(src(p+vec2(pixel.x,0))+src(p-vec2(pixel.x,0))+
                  src(p+vec2(0,pixel.y))+src(p-vec2(0,pixel.y)))*.25;
        edge=abs(dot(c-avg,weights));
        c+=(c-avg)*guide.z;
    }
    if(neutral>.5){
        // Apply one gain to all channels, preserving the camera's channel ratios.
        float lift=guide.w*1.35*pow(1.-lum,3.)*min(1.,lum*16.);
        float roll=options.w*.48*max(0.,lum-.60)/max(lum,.001);
        float contrast=options.w*.36*(lum-.44)*smoothstep(.0,.25,lum)*(1.-smoothstep(.60,1.,lum));
        float gain=1.+lift-roll+contrast/max(lum,.001);
        c*=min(gain,1./max(.001,max(c.r,max(c.g,c.b))));
    } else {
        // A luminance-dependent shoulder and toe preserve hue in blue skies and deep shade.
        float shadows=tone.x+guide.w;
        float protect=tone.y+options.w;
        float toe=shadows*pow(1.-lum,3.)*min(1.,lum*16.);
        c=c*(1.+toe*1.35) - protect*max(vec3(0.),c-.60)*.48;
        if(options.w>0.) c+=.11*(c-.44)*smoothstep(.0,.25,lum)*(1.-smoothstep(.60,1.,lum));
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
        c+=grain*damage.x*.31;
        c*=1.-glow.z*smoothstep(.22,1.35,length(radius));
        c+=glow.w*vec3(1.,.22,.04)*exp(-9.*uv.x)*(.75+.25*sin(time*2.4));
        if(damage.y>0.){
            float x=random(vec2(floor(stamp*.25),3.7));
            c+=damage.y*(1.-smoothstep(.0001,.001,abs(x-uv.x)))*.65;
        }
        c=mix(inputColor,c,options.x);
        if(damage.z>.5) {
            vec2 corner=max(radius-vec2(.87,.86),0.);
            float gate=length(corner*vec2(1.,.8));
            c*=1.-smoothstep(.079,.085,gate);
            if(damage.z>1.5 && abs(uv.x-.039)<.019 && abs(uv.y-.54)<.052) c=vec3(.99,.97,.9);
        }
    }
    if(guide.y>.5 && max(inputColor.r,max(inputColor.g,inputColor.b))>.97 &&
        fract((gl_FragCoord.x+gl_FragCoord.y)/14.)<.48) c=vec3(.12);
    if(guide.x>.5 && edge>.073)c=vec3(lum>.5 ? .08 : .96);
    color=vec4(clamp(c,0.,1.),1.);
}
