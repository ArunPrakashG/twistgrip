package com.arunprakashg.pitwall.bike3d

/** The bike's OpenGL ES 3 programs. The iPhone app's Metal ones do the same sums, so both apps show the same bike. */
internal object BikeShaders {
    private const val TOP = "#version 300 es\nprecision highp float;precision highp int;\n"

    /** uA: each material's colour and metal. uB: its roughness, glow and zone. */
    const val BIKE_V = TOP + """
layout(location=0) in vec3 aP;layout(location=1) in uint aI;layout(location=2) in float aAO;layout(location=3) in vec3 aN;
uniform mat4 uM;uniform vec3 uO;uniform vec4 uA[64];uniform vec4 uB[64];
out vec3 vP,vN;out float vAO;flat out vec4 vA,vB;
void main(){vP=aP/28000.+uO;vN=aN;vAO=aAO;vA=uA[aI];vB=uB[aI];gl_Position=uM*vec4(vP,1.);}"""

    /**
     * uMode: 0 the bike, 1 the fuel cut at uLevel, 2 the tank as glass, 3 the clear lenses. uPick writes the zone
     * under each pixel instead of its colour. The room's lights are neutral greys, so that paint keeps its colour.
     */
    const val BIKE_F = TOP + """
in vec3 vP,vN;in float vAO;flat in vec4 vA,vB;
uniform vec3 uE,uStripeC,uFuel;uniform vec2 uYaw,uSel;uniform sampler2D uTex;uniform int uStripe,uPick,uMode;uniform float uAlpha,uLevel,uFade;
out vec4 o;
float box(vec3 d,vec3 c,vec3 r,float s,float w){float x=dot(d,r),z=dot(d,normalize(cross(c,r))),f=dot(d,c);vec2 q=abs(vec2(x,z))-vec2(s,.16);return smoothstep(w,-w,max(q.x,q.y))*step(0.,f);}
vec3 env(vec3 d,float r){
 float w=mix(.03,.55,r),k=1./(1.+1.6*r);
 vec3 c=mix(vec3(.030,.032,.038),vec3(.16,.17,.20),smoothstep(-.35,.9,d.z));
 c+=smoothstep(.80-w,.86+w*.5,d.z)*vec3(1.55,1.58,1.65)*k;
 c+=box(d,normalize(vec3(-.75,-.45,.42)),normalize(vec3(.51,-.86,0.)),.55,w)*vec3(2.0,2.0,2.05)*k;
 c+=box(d,normalize(vec3(.86,-.20,.32)),normalize(vec3(.23,.97,0.)),.40,w)*vec3(.85,.90,1.02)*k;
 c+=box(d,normalize(vec3(-.3,.9,.25)),normalize(vec3(.95,.32,0.)),.7,w)*vec3(.62,.64,.68)*k;
 return c;}
vec3 irr(vec3 n){
 vec3 c=mix(vec3(.17,.175,.19),vec3(.50,.51,.54),n.z*.5+.5);
 c+=max(0.,dot(n,normalize(vec3(-.55,-.65,.52))))*vec3(.62,.61,.60);
 c+=max(0.,dot(n,normalize(vec3(.8,-.45,.4))))*vec3(.38,.41,.47);
 c+=max(0.,dot(n,normalize(vec3(-.2,.9,.3))))*vec3(.15,.155,.17);
 return c;}
void main(){
 int zone=int(vB.z+.5);
 if(uPick==1){o=vec4(float(zone)*10./255.,0.,0.,1.);return;}
 float fade=clamp(gl_FragCoord.y/uFade,0.,1.);
 vec3 V=normalize(uE-vP),N=normalize(vN);bool back=dot(N,V)<0.;
 if(uMode==1){
  if(vP.z>uLevel)discard;
  vec3 c=uFuel;float g=smoothstep(.76,uLevel,vP.z);c=back?c*1.05:c*mix(.30,.78,g);
  o=vec4(pow(c,vec3(1./2.2)),1.)*fade;return;}
 if(back)N=-N;
 vec3 base=vA.rgb;float metal=vA.a,rough=vB.x;
 bool painted=zone>=1&&zone<=4||zone==9;
 if(uStripe>0&&painted){
  float y=vP.y,a=abs(y),e=fwidth(y)*.75+.0002,s=0.;
  if(uStripe==1)s=smoothstep(.040+e,.040-e,a);
  if(uStripe==2)s=smoothstep(.048+e,.048-e,a)*smoothstep(.013-e,.013+e,a);
  if(uStripe==3){float t=y+.075;s=smoothstep(.030+e,.030-e,abs(t))+smoothstep(.006+e,.006-e,abs(t-.046));}
  base=mix(base,uStripeC,clamp(s,0.,1.));}
 if(zone==1||zone==2||zone==9){
  vec4 r=zone==9?vec4(-.83,.66,.43,.28):vec4(-.19,.73,.61,.26);
  vec2 q=(vP.xz-r.xy)/r.zw;bool right=vP.y<0.;if(!right)q.x=1.-q.x;
  vec2 uv=zone==9?vec2((right?0.:.5)+q.x*.5,(872.+(1.-q.y)*334.)/1400.):vec2(q.x,((right?0.:436.)+(1.-q.y)*436.)/1400.);
  vec4 t=texture(uTex,uv);
  if(all(greaterThan(q,vec2(.002)))&&all(lessThan(q,vec2(.998)))){
   float k=smoothstep(.10,.34,abs(N.y));
   base=base*(1.-t.a*k)+pow(t.rgb/max(t.a,.001),vec3(2.2))*t.a*k;}}
 vec3 n=vec3(uYaw.x*N.x+uYaw.y*N.y,-uYaw.y*N.x+uYaw.x*N.y,N.z),v=vec3(uYaw.x*V.x+uYaw.y*V.y,-uYaw.y*V.x+uYaw.x*V.y,V.z),R=reflect(-v,n);
 float nv=max(dot(n,v),0.),ao=vAO*vAO*.6+vAO*.4;
 vec3 F0=mix(vec3(.04),base,metal),F=F0+(max(vec3(1.-rough),F0)-F0)*pow(1.-nv,5.);
 vec3 c=base*(1.-metal)*irr(n)*ao*.82+env(R,rough)*F*mix(1.,ao,.75)*1.15;
 c+=base*vB.y*.9;
 c+=vec3(.135,.14,.15)*pow(1.-nv,3.)*(.35+.65*max(0.,n.z+.4))*ao;
 if(zone>0&&float(zone)==uSel.x)c+=(vec3(.63,.95,.05)*(.12+.8*pow(1.-nv,2.)))*uSel.y;
 c+=base*(1.-metal)*max(0.,.05-dot(base,vec3(.33)))*9.*ao*irr(n);
 c*=1.16;c=(c*(2.51*c+.03))/(c*(2.43*c+.59)+.14);c=pow(clamp(c,0.,1.),vec3(1./2.2));
 if(uMode==2){float a=mix(1.,clamp(.10+.95*pow(1.-nv,2.2),0.,.95),uAlpha);o=vec4(c*a+vec3(.10,.11,.12)*uAlpha*.35*a,a)*fade;return;}
 if(uMode==3){float a=.10+.6*pow(1.-nv,3.);o=vec4(vec3(.9,.95,1.)*a*.6,a*.5)*fade;return;}
 o=vec4(c,1.)*fade;}"""

    /** The floor: the bike's soft shadow, the contact under each wheel, and two rings. */
    const val FLOOR_V = TOP + """
uniform mat4 uM;out vec2 q;
void main(){q=vec2(float(gl_VertexID&1)*2.-1.,float(gl_VertexID>>1)*2.-1.)*vec2(2.6,2.6);gl_Position=uM*vec4(q,0.,1.);}"""
    const val FLOOR_F = TOP + """
in vec2 q;uniform float uRing,uFade;out vec4 o;
float e(vec2 p,vec2 r){return exp(-dot(p/r,p/r));}
void main(){
 float s=.62*e(q,vec2(.80,.20))+.8*e(q-vec2(.679,0.),vec2(.15,.07))+.8*e(q+vec2(.679,0.),vec2(.15,.09));s=min(s,.92);
 float d=length(q),w=fwidth(d),g=0.;
 g+=smoothstep(w*1.3,0.,abs(d-1.22))*.34+smoothstep(w*1.3,0.,abs(d-1.62))*.16;
 float p=exp(-d*d*.75)*.10;
 vec3 c=vec3(.80,.97,.25)*(g+p*.5)*uRing;float a=max(s,(g+p)*uRing*.8);
 o=vec4(c*(1.-s),a)*clamp(gl_FragCoord.y/uFade,0.,1.);}"""
}
