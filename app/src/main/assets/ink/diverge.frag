in vec2 vAt; out vec4 o; uniform sampler2D uFlow; uniform vec2 uCell;
void main(){ vec2 e=uCell;
  o=vec4(0.5*(texture(uFlow,vAt+vec2(e.x,0)).x-texture(uFlow,vAt-vec2(e.x,0)).x+texture(uFlow,vAt+vec2(0,e.y)).y-texture(uFlow,vAt-vec2(0,e.y)).y),0,0,1); }
