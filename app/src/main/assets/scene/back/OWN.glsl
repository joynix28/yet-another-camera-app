vec3 back(vec2 P) { vec2 t = tall(); float a = t.x / t.y; vec2 p = P / t; if (pick.w > a) p.x *= a / pick.w; else p.y *= pick.w / a; return texture2D(own, vec2(p.x + .5, .5 - p.y)).rgb; }
