vec3 paint(vec2 P) {
    vec3 c = calm(P, .0022); float l = dot(c, L), s = l * 4., k = (floor(s) + smoothstep(.4, .6, fract(s))) / 4.;
    vec3 o = c / max(l, .03) * (k * .92 + .08); o = mix(vec3(dot(o, L)), o, 1.7);
    vec2 g = turn(P, .7854) * 92.; float r = .60 * smoothstep(.62, .10, l);
    o = mix(o, o * vec3(.50, .48, .62), (1. - smoothstep(r - .10, r + .10, length(fract(g) - .5))) * step(.02, r));
    return o * (1. - smoothstep(.30, .60, ink(P, .0024)));
}
