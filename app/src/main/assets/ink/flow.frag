// 물살. 앞 순간의 물살을 실어 나르고, 목소리가 떨어지는 자리와 붓끝, 잉크의 무게가 힘을 준다.
in vec2 vAt; out vec4 o;
uniform sampler2D uFlow,uInk;
uniform vec2 uCell;          // 한 칸의 크기(0~1 자리)
uniform float uAspect,uDt,uTime,uCurl,uFall,uDrag;
uniform vec4 uDrop[3];       // 떨어지는 자리 x,y, 크기, 세기
uniform vec4 uPen;           // 붓끝 x,y, 크기, 당기는 세기
float curl(vec2 p){ vec2 e=uCell;
  return texture(uFlow,p+vec2(e.x,0)).y-texture(uFlow,p-vec2(e.x,0)).y-texture(uFlow,p+vec2(0,e.y)).x+texture(uFlow,p-vec2(0,e.y)).x; }
void main(){
  vec2 v=texture(uFlow,vAt).xy;
  vec2 back=vAt-v*uDt*vec2(1.0/uAspect,1.0);
  v=texture(uFlow,back).xy*uDrag;
  vec2 e=uCell;
  float l=abs(curl(vAt-vec2(e.x,0))),r=abs(curl(vAt+vec2(e.x,0))),b=abs(curl(vAt-vec2(0,e.y))),t=abs(curl(vAt+vec2(0,e.y))),c=curl(vAt);
  vec2 n=vec2(t-b,l-r); n/=length(n)+1e-4;
  v+=n*c*uCurl*uDt;
  float heavy=dot(texture(uInk,vAt).rgb,vec3(0.9,1.0,1.15));
  // 무거운 잉크는 가라앉고, 물은 아주 느리게 돈다.
  v.y-=uFall*min(heavy,2.2)*uDt;
  vec2 q=vec2(vAt.x*uAspect,vAt.y);
  v+=uDt*0.020*vec2(sin(q.y*7.0+uTime*0.21)+0.6*sin(q.y*13.0-uTime*0.33),0.7*sin(q.x*8.0-uTime*0.17));
  for(int i=0;i<3;i++){ vec4 d=uDrop[i]; vec2 p=vec2((vAt.x-d.x)*uAspect,vAt.y-d.y); float g=exp(-dot(p,p)/(d.z*d.z));
    float side=sin(uTime*(2.1+float(i)*0.7)+float(i)*2.3)*0.42;
    v+=g*d.w*vec2(side,-1.0)*uDt; }
  vec2 p=vec2((uPen.x-vAt.x)*uAspect,uPen.y-vAt.y); float far=length(p);
  v+=uPen.w*p/(far+0.02)*exp(-far*far/(uPen.z*uPen.z))*uDt;
  // 둘레에서는 물이 멎는다.
  vec2 edge=smoothstep(vec2(0.0),e*3.0,vAt)*smoothstep(vec2(0.0),e*3.0,1.0-vAt);
  o=vec4(clamp(v,-1.6,1.6)*edge.x*edge.y,0,1);
}
