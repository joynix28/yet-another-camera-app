vec3 back(vec2 P) { vec2 g = (floor(P * 22.) + .5) / 22.; return texture2D(soft, at(g)).rgb; }
