// The film border is fixed to the screen, even during a camera pan.
vec3 filmGate(vec3 c,vec2 uv,float gate) {
    if(gate>.5) {
        vec2 corner=max(abs(uv-.5)*2.-vec2(.87,.86),0.);
        c*=1.-smoothstep(.079,.085,length(corner*vec2(1.,.8)));
        if(gate>1.5 && abs(uv.x-.039)<.019 && abs(uv.y-.54)<.052) c=vec3(.99,.97,.9);
    }
    return c;
}
