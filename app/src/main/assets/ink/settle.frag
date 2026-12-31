in vec2 vAt; out vec4 o; uniform sampler2D uPress,uFlow; uniform vec2 uCell;
void main(){ vec2 e=uCell; vec2 v=texture(uFlow,vAt).xy;
  v-=0.5*vec2(texture(uPress,vAt+vec2(e.x,0)).x-texture(uPress,vAt-vec2(e.x,0)).x,texture(uPress,vAt+vec2(0,e.y)).x-texture(uPress,vAt-vec2(0,e.y)).x);
  o=vec4(v,0,1); }
