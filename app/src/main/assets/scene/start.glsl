// SPDX-License-Identifier: GPL-3.0-or-later
// What every scene begins with. A scene of the folder "trick" gives vec3 paint(vec2 P), one of the folder "back" gives vec3 back(vec2 P): see Scene.kt.
// P: where we are when the picture stands head up. The middle is 0, y goes up, the short side is 1 long.
precision highp float;
varying vec2 q;
uniform sampler2D stage;  // the picture
#ifdef PHOTO
uniform sampler2D chroma; // a photo comes in two: its light, then its colours twice as coarse, the top line first
#endif
uniform sampler2D who;    // 1 on somebody, 0 behind
uniform sampler2D soft;   // what is behind, out of focus, with nobody in it
uniform sampler2D own;    // a picture of the user's
uniform vec2 head;        // how the picture lies: cosine and sine
uniform vec3 lay;         // the same for the mask; then 1 when its top line comes first
uniform vec2 size;        // of the picture, in points
uniform float time;       // seconds
uniform vec4 pick;        // the colour that was chosen: hue, how strong, how light; then the shape of that picture
const vec3 L = vec3(.299, .587, .114);
vec2 tall() { return (abs(head.y) > .5 ? size.yx : size) / min(size.x, size.y); }
vec2 at(vec2 P) { vec2 d = P / tall(); return vec2(d.x * head.x - d.y * head.y, d.y * head.x + d.x * head.y) + .5; }
vec2 place() { vec2 d = q - .5; return vec2(d.x * head.x + d.y * head.y, d.y * head.x - d.x * head.y) * tall(); }
#ifdef PHOTO
vec3 see(vec2 p) { p.y = 1. - p.y; float y = texture2D(stage, p).r; vec2 c = texture2D(chroma, p).ra - .50196; return clamp(vec3(y + 1.402 * c.x, y - .714 * c.x - .344 * c.y, y + 1.772 * c.y), 0., 1.); }
#else
vec3 see(vec2 p) { return texture2D(stage, p).rgb; }
#endif
float person(vec2 p) { vec2 d = p - .5; d = vec2(d.x * lay.x + d.y * lay.y, d.y * lay.x - d.x * lay.y); return texture2D(who, vec2(d.x, lay.z > .5 ? -d.y : d.y) + .5).r; }
vec3 look(vec2 P) { return see(at(P)); }
float mass(vec2 P) { vec2 p = at(P); return p.x < 0. || p.y < 0. || p.x > 1. || p.y > 1. ? 0. : person(p); }
float hash(float n) { return fract(sin(n * 12.9898) * 43758.547); }
float hash(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float noise(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3. - 2. * f); return mix(mix(hash(i), hash(i + vec2(1., 0.)), f.x), mix(hash(i + vec2(0., 1.)), hash(i + 1.), f.x), f.y); }
float cloud(vec2 p) { float s = 0., a = .5; for (int i = 0; i < 5; i++) { s += a * noise(p); p = mat2(1.6, 1.2, -1.2, 1.6) * p; a *= .5; } return s; }
vec3 hue(float h) { return clamp(abs(fract(h + vec3(0., .6667, .3333)) * 6. - 3.) - 1., 0., 1.); }
vec2 turn(vec2 p, float a) { float c = cos(a), s = sin(a); return vec2(p.x * c - p.y * s, p.x * s + p.y * c); }
// How much the light changes around here.
float ink(vec2 P, float r) { float a = dot(look(P + vec2(-r, -r)), L), b = dot(look(P + vec2(0., -r)), L), c = dot(look(P + vec2(r, -r)), L), d = dot(look(P + vec2(-r, 0.)), L), e = dot(look(P + vec2(r, 0.)), L), f = dot(look(P + vec2(-r, r)), L), g = dot(look(P + vec2(0., r)), L), h = dot(look(P + vec2(r, r)), L); return length(vec2(c + 2. * e + h - a - 2. * d - f, f + 2. * g + h - a - 2. * b - c)); }
// The mean of whichever corner around here is the calmest: colours lie flat and edges stay.
vec3 calm(vec2 P, float s) { vec3 best = vec3(0.); float low = 9.; for (int k = 0; k < 4; k++) { vec2 d = vec2(k == 0 || k == 3 ? 1. : -1., k < 2 ? 1. : -1.) * s; vec3 m = vec3(0.), v = vec3(0.); for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) { vec3 c = look(P + d * vec2(float(i), float(j))); m += c; v += c * c; } m /= 16.; v = abs(v / 16. - m * m); float e = v.r + v.g + v.b; if (e < low) { low = e; best = m; } } return best; }
