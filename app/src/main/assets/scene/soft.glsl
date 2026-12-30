// Reduced, and how much each point is behind: the first step towards what is behind somebody.
uniform vec2 px;
void main() { vec3 c = (see(q + px) + see(q - px) + see(q + vec2(px.x, -px.y)) + see(q + vec2(-px.x, px.y))) * .25; gl_FragColor = vec4(c, 1. - smoothstep(0., .5, person(q))); }
