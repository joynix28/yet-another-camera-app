vec3 back(vec2 P) { float l = dot(look(P), L); return vec3(l * l * (3. - 2. * l) * .92); }
