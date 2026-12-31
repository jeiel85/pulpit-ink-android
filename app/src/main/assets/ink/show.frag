// 물속의 빛. 위에서 내려오는 빛이 잉크를 지나며 줄어들고, 잉크 결의 기울기로 부피를 살린다.
in vec2 vAt; out vec4 o;
uniform sampler2D uInk,uNoise; uniform vec2 uCell; uniform float uAspect,uTime,uVeil,uDim,uShow,uVoice,uCrop; uniform vec4 uPen;
const vec3 LAPIS=vec3(0.085,0.250,0.900),RED=vec3(0.980,0.170,0.060),GOLD=vec3(1.000,0.660,0.240);
float mass(vec2 p){ return dot(texture(uInk,p).rgb,vec3(1)); }
void main(){
  // 물은 화면 위로 조금 더 이어진다. 잉크가 떨어지는 첫 자리는 화면 밖에 둔다.
  vec2 at=vec2(vAt.x,vAt.y*uCrop);
  vec2 q=vec2(at.x*uAspect,at.y);
  // 깊은 물: 위쪽 한가운데에서 아주 여린 빛이 내려온다.
  float up=smoothstep(0.0,1.0,at.y);
  float shaft=exp(-pow((at.x-0.5-(1.0-at.y)*0.10*sin(uTime*0.05))*uAspect/(0.13+0.42*(1.0-at.y)),2.0));
  vec3 water=mix(vec3(0.0007,0.0009,0.0018),vec3(0.0012,0.0024,0.0062),up);
  float haze=texture(uNoise,q*0.55+vec2(uTime*0.0035,-uTime*0.006)).r*0.6+texture(uNoise,q*1.3+vec2(-uTime*0.004,uTime*0.005)).r*0.4;
  water+=vec3(0.0030,0.0068,0.0160)*shaft*up*(0.35+0.9*haze)*(0.75+0.5*uVoice);
  vec3 c=texture(uInk,at).rgb; float m=c.r+c.g+c.b;
  vec2 e=uCell*1.25;
  float mx=mass(at+vec2(e.x,0))-mass(at-vec2(e.x,0)),my=mass(at+vec2(0,e.y))-mass(at-vec2(0,e.y));
  vec3 n=normalize(vec3(-mx,-my,0.34+0.10*m));
  vec3 L=normalize(vec3(-0.28,0.86,0.42));
  float lit=0.5+0.5*dot(n,L);
  // 빛이 오는 쪽으로 몇 걸음 걸어 가며 그늘을 잰다.
  float shade=0.0; vec2 s=vec2(-0.0052/uAspect,0.0150);
  for(int i=1;i<=6;i++){ float k=float(i); shade+=mass(at+s*k*(0.6+0.16*k)); }
  float light=exp(-shade*0.135);
  float body=1.0-exp(-m*1.15);
  vec3 pig=(LAPIS*c.r+RED*c.g+GOLD*c.b)/max(m,1e-3);
  // 얇은 데서는 안료 빛이 맑게, 두꺼운 데서는 짙게 가라앉는다.
  vec3 thin=pig*1.25+0.03, thick=pig*pig*0.85+pig*0.10;
  vec3 ink=mix(thin,thick,smoothstep(0.25,2.6,m));
  ink*=0.16+1.55*lit*lit*light+0.30*light;
  float rim=pow(1.0-n.z,2.0); ink+=pig*rim*light*0.85;
  vec3 col=mix(water,ink,body);
  // 옅게 번진 잉크가 둘레 물에 물든다.
  vec3 far=textureLod(uInk,at,4.0).rgb*0.6+textureLod(uInk,at,5.5).rgb*0.4; col+=(LAPIS*far.r+RED*far.g+GOLD*far.b)*0.050*(1.0-body*0.6);
  // 붓끝에 맺힌 빛.
  if(uPen.w>0.001){ float d=length(vec2((uPen.x-at.x)*uAspect,uPen.y-at.y)); col+=GOLD*(exp(-d*d/0.00006)*0.55+exp(-d*24.0)*0.055)*(0.35+uVoice); }
  // 글이 얹히는 화면에서는 물을 가라앉힌다. 잉크가 오래 쌓여도 글보다 밝아지지 않게 밝은 쪽을 더 누른다.
  col*=mix(1.0,0.22,uVeil);
  col=mix(col,vec3(dot(col,vec3(0.3,0.5,0.2)))*vec3(0.55,0.75,1.15),uVeil*0.25);
  // 눈부시지 않게 밝은 쪽을 누른다.
  col=col/(1.0+(0.55+2.6*uVeil)*max(col.r,max(col.g,col.b)));
  col*=uDim*uShow;
  col=pow(max(col,0.0),vec3(1.0/2.2));
  col+=(texture(uNoise,gl_FragCoord.xy/256.0+fract(uTime*vec2(7.13,3.71))).g-0.5)*0.014;
  o=vec4(col,1);
}
