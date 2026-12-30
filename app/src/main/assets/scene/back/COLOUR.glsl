// A sheet of studio paper, lit from the front.
vec3 back(vec2 P) { vec3 c = mix(vec3(1.), hue(pick.x), pick.y) * pick.z; float d = length(P - vec2(0., .12)); return c * (1.12 - .62 * smoothstep(.05, 1.05, d)) + (hash(P * 900.) - .5) * .008; }
