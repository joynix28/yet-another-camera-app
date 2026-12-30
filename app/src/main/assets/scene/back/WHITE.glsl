vec3 back(vec2 P) { float d = length(P * vec2(1., .8) - vec2(0., .10)); return vec3(.985, .985, .98) * (1. - .16 * smoothstep(.15, 1.05, d)); }
