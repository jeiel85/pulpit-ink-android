in vec2 vAt; out vec4 o; uniform sampler2D uPress,uDiv; uniform vec2 uCell; uniform float uKeep;
void main(){ vec2 e=uCell;
  float s=texture(uPress,vAt+vec2(e.x,0)).x+texture(uPress,vAt-vec2(e.x,0)).x+texture(uPress,vAt+vec2(0,e.y)).x+texture(uPress,vAt-vec2(0,e.y)).x;
  o=vec4((s*uKeep-texture(uDiv,vAt).x)*0.25,0,0,1); }
