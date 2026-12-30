vec3 back(vec2 P) { return vec3(.012, .012, .016) + vec3(.13, .135, .15) * exp(-dot(P - vec2(0., .10), P - vec2(0., .10)) * 5.) + (hash(P * 900.) - .5) * .008; }
