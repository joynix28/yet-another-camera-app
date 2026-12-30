// SPDX-License-Identifier: GPL-3.0-or-later
// A face whose 478 points are known: make-up, eyes, teeth, its shape, and what it wears.
// The same colours are mixed on the graphics chip for the viewfinder: see Mirror.kt.
#pragma once
#include "base.hpp"

namespace lab {

struct Rgb { float r, g, b; };
inline Rgb operator*(Rgb a, float k) { return {a.r * k, a.g * k, a.b * k}; }
inline Rgb operator+(Rgb a, Rgb b) { return {a.r + b.r, a.g + b.g, a.b + b.b}; }
inline Rgb mix(Rgb a, Rgb b, float k) { return {a.r + (b.r - a.r) * k, a.g + (b.g - a.g) * k, a.b + (b.b - a.b) * k}; }
inline float light(Rgb c) { return .299f * c.r + .587f * c.g + .114f * c.b; }
inline float ramp(float a, float b, float x) { float t = std::clamp((x - a) / (b - a), 0.f, 1.f); return t * t * (3 - 2 * t); }

// A square cut out of the picture, n by n, three bytes a point. angle: where its right side points in the picture, in radians. Outside is black.
inline void cut(const Nv21& s, float cx, float cy, float side, float angle, int n, uint8_t* o) {
    const float k = side / n, c = std::cos(angle) * k, d = std::sin(angle) * k; const int m = std::clamp((int)std::ceil(k / 1.5f), 1, 8);
    parallel(n, [&](int a, int b) { for (int j = a; j < b; j++) for (int i = 0; i < n; i++) {
        float Y = 0, V = 0, U = 0; int in = 0;
        for (int q = 0; q < m; q++) for (int p = 0; p < m; p++) {
            float u = i + (p + .5f) / m - n * .5f, v = j + (q + .5f) / m - n * .5f; int x = (int)std::floor(cx + u * c - v * d), y = (int)std::floor(cy + u * d + v * c); if (x < 0 || y < 0 || x >= s.w || y >= s.h) continue;
            Y += s.y(y)[x]; const uint8_t* t = s.vu(y / 2) + (x & ~1); V += t[0]; U += t[1]; in++;
        }
        uint8_t* t = o + (size_t)(j * n + i) * 3; if (!in) { t[0] = t[1] = t[2] = 0; continue; }
        float r = 1.f / (m * m), w = in * r; Y *= r; V = V * r - 128 * w; U = U * r - 128 * w; t[0] = u8(Y + 1.402f * V); t[1] = u8(Y - .344f * U - .714f * V); t[2] = u8(Y + 1.772f * U);
    } }, 8);
}

// The same from a small picture in memory, four bytes a point, the bottom line first.
inline void cut(const uint8_t* s, int w, int h, float cx, float cy, float side, float angle, int n, uint8_t* o) {
    const float k = side / n, c = std::cos(angle) * k, d = std::sin(angle) * k;
    parallel(n, [&](int a, int b) { for (int j = a; j < b; j++) for (int i = 0; i < n; i++) {
        float u = i + .5f - n * .5f, v = j + .5f - n * .5f, x = cx + u * c - v * d - .5f, y = cy + u * d + v * c - .5f; uint8_t* t = o + (size_t)(j * n + i) * 4; t[3] = 255; if (x < -.5f || y < -.5f || x > w - .5f || y > h - .5f) { t[0] = t[1] = t[2] = 0; continue; }
        x = std::clamp(x, 0.f, w - 1.001f); y = std::clamp(y, 0.f, h - 1.001f); int X = (int)x, Y = (int)y; x -= X; y -= Y; const uint8_t *p = s + ((size_t)(h - 1 - Y) * w + X) * 4, *q = p - (size_t)w * 4;
        for (int m = 0; m < 3; m++) t[m] = u8((p[m] * (1 - x) + p[m + 4] * x) * (1 - y) + (q[m] * (1 - x) + q[m + 4] * x) * y);
    } }, 32);
}

// Where each point of a rectangle of the picture comes from: a grid of nx by ny shifts, in points, nothing on its border.
struct Bend { float x, y, w, h; int nx, ny; const float* d; };
inline void bend(Nv21& s, const Bend& g) {
    int x0 = std::max(0, (int)g.x) & ~1, y0 = std::max(0, (int)g.y) & ~1, x1 = std::min(s.w, (int)std::ceil(g.x + g.w)) & ~1, y1 = std::min(s.h, (int)std::ceil(g.y + g.h)) & ~1; if (x1 - x0 < 4 || y1 - y0 < 4) return;
    const Nv21 o = s; const float kx = (g.nx - 1) / g.w, ky = (g.ny - 1) / g.h;
    auto shift = [&](float x, float y, float& dx, float& dy) { float u = std::clamp((x - g.x) * kx, 0.f, g.nx - 1.001f), v = std::clamp((y - g.y) * ky, 0.f, g.ny - 1.001f); int i = (int)u, j = (int)v; u -= i; v -= j; const float* a = g.d + (size_t)(j * g.nx + i) * 2; const float* b = a + g.nx * 2;
        dx = (a[0] * (1 - u) + a[2] * u) * (1 - v) + (b[0] * (1 - u) + b[2] * u) * v; dy = (a[1] * (1 - u) + a[3] * u) * (1 - v) + (b[1] * (1 - u) + b[3] * u) * v; };
    auto cubic = [](float t, float* w) { float t2 = t * t, t3 = t2 * t; w[0] = -.5f * t3 + t2 - .5f * t; w[1] = 1.5f * t3 - 2.5f * t2 + 1; w[2] = -1.5f * t3 + 2 * t2 + .5f * t; w[3] = .5f * (t3 - t2); };
    parallel((y1 - y0) / 2, [&](int a, int b) { for (int r = a; r < b; r++) {
        for (int q = 0; q < 2; q++) { int y = y0 + r * 2 + q; uint8_t* p = s.y(y); for (int x = x0; x < x1; x++) {
            float dx, dy; shift(x + .5f, y + .5f, dx, dy); if (std::abs(dx) + std::abs(dy) < .02f) continue; float X = x + dx, Y = y + dy; int i = (int)std::floor(X), j = (int)std::floor(Y); float wx[4], wy[4]; cubic(X - i, wx); cubic(Y - j, wy);
            float v = 0; for (int m = 0; m < 4; m++) { const uint8_t* l = o.y(std::clamp(j + m - 1, 0, o.h - 1)); float t = 0; for (int n = 0; n < 4; n++) t += wx[n] * l[std::clamp(i + n - 1, 0, o.w - 1)]; v += wy[m] * t; } p[x] = u8(v);
        } }
        int cy = y0 / 2 + r; uint8_t* p = s.vu(cy); for (int cx = x0 / 2; cx < x1 / 2; cx++) {
            float dx, dy; shift(cx * 2 + 1.f, cy * 2 + 1.f, dx, dy); if (std::abs(dx) + std::abs(dy) < .02f) continue; float X = std::clamp(cx + dx / 2, 0.f, o.w / 2 - 1.001f), Y = std::clamp(cy + dy / 2, 0.f, o.h / 2 - 1.001f); int i = (int)X, j = (int)Y; float u = X - i, v = Y - j;
            for (int c = 0; c < 2; c++) { const uint8_t *l = o.vu(j) + i * 2 + c, *m = o.vu(j + 1) + i * 2 + c; p[cx * 2 + c] = u8((l[0] * (1 - u) + l[2] * u) * (1 - v) + (m[0] * (1 - u) + m[2] * u) * v); }
        }
    } }, 8);
}

// What tools/face/atlas.py drew: the face laid flat, its triangles, and where each kind of make-up goes.
struct Flat {
    enum { LIPS, BLUSH, LID, SMOKY, LINER, WING, LASHES, BROWS, CONTOUR, LIGHT, FRECKLES, SKIN }; enum { PLAIN, MOUTH, EYE };
    int tris = 0, n = 0; const int16_t* tri = nullptr; const uint8_t* kind = nullptr; const float* uv = nullptr; const uint8_t* planes = nullptr;
    // What the file holds, once unpacked. False when it is something else.
    bool read(const uint8_t* b, size_t size) { if (size < 20 || std::memcmp(b, "FACE", 4)) return false; int32_t v[4]; std::memcpy(v, b + 4, 16); tris = v[1]; n = v[2]; tri = reinterpret_cast<const int16_t*>(b + 20); kind = b + 20 + (size_t)tris * 6; uv = reinterpret_cast<const float*>(kind + tris); planes = kind + tris + (size_t)v[0] * 8; return v[0] == 468 && v[3] == 12 && size >= (size_t)(planes - b) + (size_t)n * n * 12; }
    float at(int p, float u, float v) const { u = std::clamp(u * n - .5f, 0.f, n - 1.001f); v = std::clamp(v * n - .5f, 0.f, n - 1.001f); int i = (int)u, j = (int)v; u -= i; v -= j; const uint8_t *t = planes + (size_t)(p / 4) * n * n * 4 + ((size_t)j * n + i) * 4 + p % 4, *b = t + (size_t)n * 4; return ((t[0] * (1 - u) + t[4] * u) * (1 - v) + (b[0] * (1 - u) + b[4] * u) * v) / 255; }
    float place(int i, int k) const { float v; std::memcpy(&v, reinterpret_cast<const uint8_t*>(uv) + (size_t)(i * 2 + k) * 4, 4); return v; }
};

// Colours 0..1 and how much of each. The order is that of Kit.numbers() in Kotlin.
struct Kit { Rgb lips; float lipsK, gloss; Rgb blush; float blushK; Rgb lid; float lidK; Rgb smoky; float smokyK, liner, wing, lashes, brows, contour, shine, freckles, teeth, eyes; Rgb iris; float irisK; };
static_assert(sizeof(Kit) == 30 * sizeof(float), "one float each");

// A colour that keeps the light and the grain of what is under it. lm: the light of this face.
inline Rgb pigment(Rgb c, Rgb t, float a, float lm, float gloss = 0) {
    if (a <= .002f) return c; float l = light(c) / lm, k = std::pow(std::clamp(l, 0.f, 2.2f), .8f), g = gloss * std::clamp((l - 1.05f) * 1.6f, 0.f, 1.f);
    return mix(c, {std::min(t.r * k + g, 1.f), std::min(t.g * k + g, 1.f), std::min(t.b * k + g, 1.f)}, std::min(a, 1.f));
}
inline Rgb painted(Rgb c, const float* a, const Kit& k, float lm) { // a: the twelve areas at this point
    float q = a[Flat::CONTOUR] * k.contour; c = {c.r * (1 - .24f * q), c.g * (1 - .32f * q), c.b * (1 - .38f * q)};
    c = pigment(c, k.blush, a[Flat::BLUSH] * k.blushK, lm); q = a[Flat::LIGHT] * k.shine; { float l = light(c), g = q * (.10f + .34f * l); c = {c.r + (1 - c.r) * g, c.g + (1 - c.g) * g * .97f, c.b + (1 - c.b) * g * .88f}; }
    q = a[Flat::FRECKLES] * k.freckles; c = {c.r * (1 - .34f * q), c.g * (1 - .48f * q), c.b * (1 - .56f * q)};
    c = pigment(c, k.lid, a[Flat::LID] * k.lidK, lm); c = pigment(c, k.smoky, a[Flat::SMOKY] * k.smokyK, lm); c = pigment(c, {.16f, .10f, .08f}, a[Flat::BROWS] * k.brows * .8f, lm); c = pigment(c, k.lips, a[Flat::LIPS] * k.lipsK, lm * .82f, k.gloss);
    q = std::max(std::max(a[Flat::LINER] * k.liner, a[Flat::WING] * k.wing), a[Flat::LASHES] * k.lashes) * .94f; return mix(c, {.045f, .035f, .04f}, q);
}
inline Rgb whitened(Rgb c, float k, float lm) { float l = light(c), mx = std::max(c.r, std::max(c.g, c.b)), sat = mx > 0 ? (mx - std::min(c.r, std::min(c.g, c.b))) / mx : 0, w = ramp(.45f * lm, .9f * lm, l) * (1 - ramp(.34f, .58f, sat)) * k; c = mix(c, {l, l, l}, .7f * w); float g = .16f * w; return {c.r + (1 - c.r) * g, c.g + (1 - c.g) * g, c.b + (1 - c.b) * g}; }
// d: distance to the middle of the iris, 1 on its edge.
inline Rgb looked(Rgb c, float d, const Kit& k, float lm) {
    float l = light(c), ring = ramp(.30f, .46f, d) * (1 - ramp(.88f, 1.06f, d));
    if (k.irisK > 0) { float t = l / lm; Rgb p = k.iris * (.30f + 1.5f * std::min(t, 1.2f)); p = p * (1 - .5f * ramp(.72f, 1.f, d)); float g = std::max(0.f, t - 1.15f); c = mix(c, {std::min(1.f, p.r + g), std::min(1.f, p.g + g), std::min(1.f, p.b + g)}, ring * k.irisK * .82f); l = light(c); }
    float white = ramp(.95f, 1.15f, d) * ramp(.35f * lm, .8f * lm, l) * k.eyes; c = mix(c, {l, l, l}, .5f * white); float g = .13f * white + .20f * ring * k.eyes * l; return {c.r + (1 - c.r) * g, c.g + (1 - c.g) * g, c.b + (1 - c.b) * g};
}

// p: 478 points, three numbers each, in points of the picture. lm: the light of the face, 0..1. sheet: a paint for the whole skin, side by side, four bytes a point, already multiplied by its own transparency; or nothing.
inline void makeup(Nv21& s, const float* p, const Flat& f, const Kit& k, float lm, const uint8_t* sheet = nullptr, int side = 0) {
    float x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9; for (int i = 0; i < 468; i++) { x0 = std::min(x0, p[i * 3]); x1 = std::max(x1, p[i * 3]); y0 = std::min(y0, p[i * 3 + 1]); y1 = std::max(y1, p[i * 3 + 1]); }
    const int L = std::max(0, (int)x0 - 2) & ~1, T = std::max(0, (int)y0 - 2) & ~1, w = (std::min(s.w, (int)x1 + 4) - L) & ~1, h = (std::min(s.h, (int)y1 + 4) - T) & ~1; if (w < 8 || h < 8) return; lm = std::max(lm, .06f);
    // For each point of the picture, the triangle that is nearest to the lens. Far ones first: what covers them is written over.
    std::vector<int> order(f.tris); for (int i = 0; i < f.tris; i++) order[i] = i; auto depth = [&](int t) { return p[f.tri[t * 3] * 3 + 2] + p[f.tri[t * 3 + 1] * 3 + 2] + p[f.tri[t * 3 + 2] * 3 + 2]; }; std::stable_sort(order.begin(), order.end(), [&](int a, int b) { return depth(a) > depth(b); });
    std::vector<int16_t> who((size_t)w * h, -1);
    for (int t : order) { const float *a = p + f.tri[t * 3] * 3, *b = p + f.tri[t * 3 + 1] * 3, *c = p + f.tri[t * 3 + 2] * 3; float area = (b[0] - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (b[1] - a[1]); if (std::abs(area) < 1e-4f) continue;
        int top = std::max(0, (int)std::floor(std::min(a[1], std::min(b[1], c[1]))) - T), end = std::min(h - 1, (int)std::ceil(std::max(a[1], std::max(b[1], c[1]))) - T);
        for (int y = top; y <= end; y++) { float Y = y + T + .5f, lo = 1e9, hi = -1e9; auto edge = [&](const float* u, const float* v) { if ((u[1] <= Y) == (v[1] <= Y)) return; float x = u[0] + (Y - u[1]) / (v[1] - u[1]) * (v[0] - u[0]); lo = std::min(lo, x); hi = std::max(hi, x); }; edge(a, b); edge(b, c); edge(c, a); int i = std::max(0, (int)std::ceil(lo - .5f) - L), e = std::min(w - 1, (int)std::ceil(hi - .5f) - 1 - L); for (; i <= e; i++) who[(size_t)y * w + i] = (int16_t)t; } }
    const bool plain = k.lipsK + k.blushK + k.lidK + k.smokyK + k.liner + k.wing + k.lashes + k.brows + k.contour + k.shine + k.freckles > 0 || sheet, eyes = k.eyes + k.irisK > 0;
    float iris[2][3]; for (int e = 0; e < 2; e++) { const float* c = p + (468 + e * 5) * 3; float r = 0; for (int i = 1; i < 5; i++) r += std::hypot(c[i * 3] - c[0], c[i * 3 + 1] - c[1]) / 4; iris[e][0] = c[0]; iris[e][1] = c[1]; iris[e][2] = std::max(r, 1.f); }
    parallel(h / 2, [&](int from, int to) { for (int r = from; r < to; r++) for (int cx = 0; cx < w / 2; cx++) {
        uint8_t* c = s.vu((T + r * 2) / 2) + L + cx * 2; float v = c[0] - 128.f, u = c[1] - 128.f, dr = 1.402f * v, dg = -.344f * u - .714f * v, db = 1.772f * u, sv = 0, su = 0; bool any = false;
        for (int q = 0; q < 2; q++) for (int o = 0; o < 2; o++) {
            int x = cx * 2 + o, y = r * 2 + q; uint8_t& Y = s.y(T + y)[L + x]; int t = who[(size_t)y * w + x]; Rgb g{std::clamp((Y + dr) / 255, 0.f, 1.f), std::clamp((Y + dg) / 255, 0.f, 1.f), std::clamp((Y + db) / 255, 0.f, 1.f)};
            if (t >= 0) { int kind = f.kind[t]; const int16_t* i = f.tri + t * 3;
                if (kind == Flat::MOUTH) { if (k.teeth > 0) { g = whitened(g, k.teeth, lm); any = true; } }
                else if (kind == Flat::EYE) { if (eyes) { float X = L + x + .5f, Z = T + y + .5f, a = std::hypot(X - iris[0][0], Z - iris[0][1]) / iris[0][2], b = std::hypot(X - iris[1][0], Z - iris[1][1]) / iris[1][2]; g = looked(g, std::min(a, b), k, lm); any = true; } }
                else if (plain) { const float *a = p + i[0] * 3, *b = p + i[1] * 3, *d = p + i[2] * 3; float X = L + x + .5f, Z = T + y + .5f, area = (b[0] - a[0]) * (d[1] - a[1]) - (d[0] - a[0]) * (b[1] - a[1]), A = ((b[0] - X) * (d[1] - Z) - (d[0] - X) * (b[1] - Z)) / area, B = ((d[0] - X) * (a[1] - Z) - (a[0] - X) * (d[1] - Z)) / area, C = 1 - A - B;
                    float U = A * f.place(i[0], 0) + B * f.place(i[1], 0) + C * f.place(i[2], 0), V = A * f.place(i[0], 1) + B * f.place(i[1], 1) + C * f.place(i[2], 1), m[12]; for (int n = 0; n < 11; n++) m[n] = f.at(n, U, V); g = painted(g, m, k, lm); any = true;
                    if (sheet) { float o[4], b = std::clamp(light(g) / lm, .4f, 1.5f) * std::min(1.f, .35f + lm), P = std::clamp(U * side - .5f, 0.f, side - 1.001f), Q = std::clamp(V * side - .5f, 0.f, side - 1.001f); int I = (int)P, J = (int)Q; P -= I; Q -= J; const uint8_t *t0 = sheet + ((size_t)J * side + I) * 4, *t1 = t0 + (size_t)side * 4; for (int n = 0; n < 4; n++) o[n] = ((t0[n] * (1 - P) + t0[n + 4] * P) * (1 - Q) + (t1[n] * (1 - P) + t1[n + 4] * P) * Q) / 255; g = {std::min(1.f, g.r * (1 - o[3]) + o[0] * b), std::min(1.f, g.g * (1 - o[3]) + o[1] * b), std::min(1.f, g.b * (1 - o[3]) + o[2] * b)}; } } }
            float l = light(g) * 255; sv += (g.r * 255 - l) * .713f; su += (g.b * 255 - l) * .564f; if (t >= 0) Y = u8(l);
        }
        if (any) { c[0] = u8(128 + sv / 4); c[1] = u8(128 + su / 4); }
    } }, 8);
}

// Something worn: a picture with its own transparency, already multiplied by it, whose four corners land on q (top left, top right, bottom left, bottom right). bright: the light of the scene on it.
inline void wear(Nv21& s, const uint8_t* rgba, int w, int h, const float* q, float bright) {
    // A flat thing seen from anywhere near the front: two straight sides are enough.
    const float ax = q[2] - q[0], ay = q[3] - q[1], bx = q[4] - q[0], by = q[5] - q[1], det = ax * by - ay * bx; if (std::abs(det) < 1) return; float X0 = 1e9, X1 = -1e9, Y0 = 1e9, Y1 = -1e9; for (int i = 0; i < 4; i++) { X0 = std::min(X0, q[i * 2]); X1 = std::max(X1, q[i * 2]); Y0 = std::min(Y0, q[i * 2 + 1]); Y1 = std::max(Y1, q[i * 2 + 1]); }
    const int L = std::max(0, (int)X0) & ~1, R = std::min(s.w, (int)X1 + 2) & ~1, T = std::max(0, (int)Y0) & ~1, B = std::min(s.h, (int)Y1 + 2) & ~1; if (R <= L || B <= T) return;
    // Much larger than it will be seen, it is read coarser, or its edges would crawl.
    const int k = std::clamp((int)(std::max(w / std::max(1.f, std::hypot(ax, ay)), h / std::max(1.f, std::hypot(bx, by))) + .5f), 1, 4);
    auto get = [&](float x, float y, float* o) { float u = ((x - q[0]) * by - (y - q[1]) * bx) / det * w - .5f, v = ((y - q[1]) * ax - (x - q[0]) * ay) / det * h - .5f; if (u < -1 || v < -1 || u > w || v > h) return false; int i = (int)std::floor(u), j = (int)std::floor(v); u -= i; v -= j; for (int c = 0; c < 4; c++) o[c] = 0;
        for (int b = 0; b < 2; b++) for (int a = 0; a < 2; a++) { int X = i + a, Y = j + b; if (X < 0 || Y < 0 || X >= w || Y >= h) continue; const uint8_t* t = rgba + ((size_t)Y * w + X) * 4; float m = (a ? u : 1 - u) * (b ? v : 1 - v) / 255; for (int c = 0; c < 4; c++) o[c] += t[c] * m; } return o[3] > .002f; };
    parallel((B - T) / 2, [&](int from, int to) { for (int r = from; r < to; r++) for (int cx = L / 2; cx < R / 2; cx++) {
        uint8_t* c = s.vu(T / 2 + r) + cx * 2; float v = c[0] - 128.f, u = c[1] - 128.f, sv = 0, su = 0; bool any = false;
        for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) { int x = cx * 2 + i, y = T + r * 2 + j; uint8_t& Y = s.y(y)[x]; Rgb g{std::clamp((Y + 1.402f * v) / 255, 0.f, 1.f), std::clamp((Y - .344f * u - .714f * v) / 255, 0.f, 1.f), std::clamp((Y + 1.772f * u) / 255, 0.f, 1.f)};
            float o[4] = {0, 0, 0, 0}; bool in = false; for (int b = 0; b < k; b++) for (int a = 0; a < k; a++) { float t[4]; if (get(x + (a + .5f) / k, y + (b + .5f) / k, t)) { in = true; for (int n = 0; n < 4; n++) o[n] += t[n] / (k * k); } }
            if (in) { any = true; g = {g.r * (1 - o[3]) + o[0] * bright, g.g * (1 - o[3]) + o[1] * bright, g.b * (1 - o[3]) + o[2] * bright}; } float l = light(g) * 255; sv += (g.r * 255 - l) * .713f; su += (g.b * 255 - l) * .564f; if (in) Y = u8(l); }
        if (any) { c[0] = u8(128 + sv / 4); c[1] = u8(128 + su / 4); }
    } }, 8);
}

// Which points of a small map, laid like the picture, belong to skin that may be smoothed: 1 there, 0 on eyes, brows and lips, untouched elsewhere.
inline void bare(const Flat& f, const float* p, int w, int h, float* map, int mw, int mh) {
    const float kx = (float)mw / w, ky = (float)mh / h;
    for (int t = 0; t < f.tris; t++) { const int16_t* i = f.tri + t * 3; float x[3], y[3]; for (int n = 0; n < 3; n++) { x[n] = p[i[n] * 3] * kx; y[n] = p[i[n] * 3 + 1] * ky; } float area = (x[1] - x[0]) * (y[2] - y[0]) - (x[2] - x[0]) * (y[1] - y[0]); if (std::abs(area) < 1e-5f) continue;
        for (int r = std::max(0, (int)std::floor(std::min({y[0], y[1], y[2]}))); r <= std::min(mh - 1, (int)std::ceil(std::max({y[0], y[1], y[2]}))); r++) for (int c = std::max(0, (int)std::floor(std::min({x[0], x[1], x[2]}))); c <= std::min(mw - 1, (int)std::ceil(std::max({x[0], x[1], x[2]}))); c++) {
            float X = c + .5f, Y = r + .5f, A = ((x[1] - X) * (y[2] - Y) - (x[2] - X) * (y[1] - Y)) / area, B = ((x[2] - X) * (y[0] - Y) - (x[0] - X) * (y[2] - Y)) / area, C = 1 - A - B; if (A < -.02f || B < -.02f || C < -.02f) continue;
            map[(size_t)r * mw + c] = f.kind[t] ? 0.f : f.at(Flat::SKIN, A * f.place(i[0], 0) + B * f.place(i[1], 0) + C * f.place(i[2], 0), A * f.place(i[0], 1) + B * f.place(i[1], 1) + C * f.place(i[2], 1)); } }
}

} // namespace lab
