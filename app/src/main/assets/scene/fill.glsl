// SPDX-License-Identifier: GPL-3.0-or-later
// Out of focus, then further and further into the place of somebody: what is around fills what is hidden. keep: how much of what is known already stays.
precision highp float; varying vec2 q; uniform sampler2D stage; uniform vec2 r; uniform float keep;
void main() { vec3 c = vec3(0.); float w = 1e-4; for (int i = 0; i < 56; i++) { float f = float(i) + .5; vec4 t = texture2D(stage, q + vec2(cos(f * 2.39996), sin(f * 2.39996)) * sqrt(f / 56.) * r); c += t.rgb * t.a * t.a; w += t.a * t.a; } vec4 o = texture2D(stage, q); gl_FragColor = vec4(mix(c / w, o.rgb, keep * o.a), max(keep * o.a, clamp(w * .09, 0., 1.))); }
