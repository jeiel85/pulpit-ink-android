// 잉크. 세 안료(청금석, 주홍, 금)의 짙기를 물살에 실어 나른다. 결이 뭉개지지 않게 세제곱으로 읽는다.
in vec2 vAt; out vec4 o;
uniform sampler2D uInk,uFlow; uniform vec2 uCell,uGrid; uniform float uAspect,uDt,uFade,uFloor;
uniform vec4 uDrop[3]; uniform vec3 uTint[3]; uniform vec4 uPen;
vec4 cubic(sampler2D t,vec2 p,vec2 e){
  vec2 s=p/e,c=floor(s-0.5)+0.5,f=s-c;
  vec2 w0=f*(-0.5+f*(1.0-0.5*f)),w1=1.0+f*f*(-2.5+1.5*f),w2=f*(0.5+f*(2.0-1.5*f)),w3=f*f*(-0.5+0.5*f);
  vec2 w12=w1+w2,a=(c-1.0)*e,b=(c+w2/w12)*e,d=(c+2.0)*e;
  vec4 r=texture(t,vec2(b.x,a.y))*w12.x*w0.y+texture(t,vec2(a.x,b.y))*w0.x*w12.y+texture(t,b)*w12.x*w12.y+texture(t,vec2(d.x,b.y))*w3.x*w12.y+texture(t,vec2(b.x,d.y))*w12.x*w3.y;
  return r/(w12.x*w0.y+w0.x*w12.y+w12.x*w12.y+w3.x*w12.y+w12.x*w3.y);
}
// 물살은 성긴 칸에 있으므로 부드러운 곡면으로 읽는다. 그냥 읽으면 잉크에 칸 무늬가 짜인다.
vec2 flow(vec2 p){
  vec2 s=p/uGrid-0.5,i=floor(s),f=s-i,f2=f*f,f3=f2*f;
  vec2 w0=(1.0-3.0*f+3.0*f2-f3)/6.0,w1=(4.0-6.0*f2+3.0*f3)/6.0,w3=f3/6.0,w2=1.0-w0-w1-w3;
  vec2 g0=w0+w1,g1=w2+w3,a=(i-0.5+w1/g0)*uGrid,b=(i+1.5+w3/g1)*uGrid;
  return (texture(uFlow,a).xy*g0.x+texture(uFlow,vec2(b.x,a.y)).xy*g1.x)*g0.y+(texture(uFlow,vec2(a.x,b.y)).xy*g0.x+texture(uFlow,b).xy*g1.x)*g1.y;
}
void main(){
  vec2 v=flow(vAt);
  vec2 mid=vAt-0.5*v*uDt*vec2(1.0/uAspect,1.0);
  vec2 back=vAt-flow(mid)*uDt*vec2(1.0/uAspect,1.0);
  vec4 near=texture(uInk,back);
  vec4 c=cubic(uInk,back,uCell);
  // 세제곱 보간이 만드는 넘침을 이웃 값 안으로 가둔다.
  vec4 a1=texture(uInk,back+uCell*vec2(1,0)),a2=texture(uInk,back-uCell*vec2(1,0)),a3=texture(uInk,back+uCell*vec2(0,1)),a4=texture(uInk,back-uCell*vec2(0,1));
  c=clamp(c,min(near,min(min(a1,a2),min(a3,a4))),max(near,max(max(a1,a2),max(a3,a4))));
  float low=1.0-smoothstep(uFloor-0.02,uFloor+0.16,vAt.y);
  c.rgb*=exp(-uDt*(uFade+low*2.4));
  for(int i=0;i<3;i++){ vec4 d=uDrop[i]; vec2 p=vec2((vAt.x-d.x)*uAspect,vAt.y-d.y); float r=d.z*0.62; c.rgb+=uTint[i]*exp(-dot(p,p)/(r*r))*uDt; }
  vec2 p=vec2((uPen.x-vAt.x)*uAspect,uPen.y-vAt.y); c.rgb*=1.0-0.9*step(0.001,uPen.w)*exp(-dot(p,p)/0.00012);
  if(back.y>1.0||back.y<0.0||back.x<0.0||back.x>1.0) c*=0.0;
  o=vec4(clamp(c.rgb,0.0,6.0),1);
}
