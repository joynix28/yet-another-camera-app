// SPDX-License-Identifier: GPL-3.0-or-later
// What is chosen by taste: the colours of a style, its grain and dark corners, and the skin.
#pragma once
#include "base.hpp"
#include "face.hpp"

namespace lab {

// t: n*n*n colours, red fastest. The same table paints the viewfinder (see Painter.kt).
inline void paint(Nv21& s, const uint8_t* t, int n) {
    std::vector<float> T((size_t)n * n * n * 3); for (size_t i = 0; i < T.size(); i++) T[i] = t[i];
    const float k = (n - 1) / 255.f; const int G = n * 3, B = n * n * 3;
    parallel(s.h / 2, [&](int a, int z) { for (int r = a; r < z; r++) { uint8_t* c = s.vu(r); for (int x = 0; x < s.w; x += 2) {
        float v = c[x] - 128.f, u = c[x + 1] - 128.f, dr = 1.402f * v, dg = -.344f * u - .714f * v, db = 1.772f * u, sr = 0, sg = 0, sb = 0;
        for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) {
            uint8_t& y = s.y(2 * r + j)[x + i]; float R = std::clamp(y + dr, 0.f, 255.f) * k, V = std::clamp(y + dg, 0.f, 255.f) * k, U = std::clamp(y + db, 0.f, 255.f) * k;
            int ri = std::min((int)R, n - 2), gi = std::min((int)V, n - 2), bi = std::min((int)U, n - 2); float fr = R - ri, fg = V - gi, fb = U - bi; const float* p = &T[(size_t)bi * B + gi * G + ri * 3]; float o[3];
            for (int q = 0; q < 3; q++, p++) { auto m = [](float A, float C, float f) { return A + (C - A) * f; }; o[q] = m(m(m(p[0], p[3], fr), m(p[G], p[G + 3], fr), fg), m(m(p[B], p[B + 3], fr), m(p[B + G], p[B + G + 3], fr), fg), fb); }
            y = u8(.299f * o[0] + .587f * o[1] + .114f * o[2]); sr += o[0]; sg += o[1]; sb += o[2];
        }
        float l = .299f * sr + .587f * sg + .114f * sb; c[x] = u8(128 + (sr - l) * .25f * .713f); c[x + 1] = u8(128 + (sb - l) * .25f * .564f);
    } } });
}

// The same table on a picture already in red, green and blue: panoramas are made that way. Four bytes a point.
inline void paint(uint8_t* p, int w, int h, int stride, const uint8_t* t, int n) {
    const float k = (n - 1) / 255.f; const int G = n * 3, B = n * n * 3;
    parallel(h, [&](int a, int z) { for (int y = a; y < z; y++) { uint8_t* q = p + (size_t)y * stride; for (int x = 0; x < w; x++, q += 4) { float R = q[0] * k, V = q[1] * k, U = q[2] * k; int ri = std::min((int)R, n - 2), gi = std::min((int)V, n - 2), bi = std::min((int)U, n - 2); float fr = R - ri, fg = V - gi, fb = U - bi; const uint8_t* s = t + (size_t)bi * B + gi * G + ri * 3;
        for (int i = 0; i < 3; i++, s++) { auto m = [](float A, float C, float f) { return A + (C - A) * f; }; q[i] = u8(m(m(m(s[0], s[3], fr), m(s[G], s[G + 3], fr), fg), m(m(s[B], s[B + 3], fr), m(s[B + G], s[B + G + 3], fr), fg), fb)); } } } });
}

// Grain is larger than a point, or it would vanish when the photo is made smaller; it is weaker in black and in white.
inline void finishing(Nv21& s, float vignette, float grain) {
    if (vignette <= 0 && grain <= 0) return; const float cx = s.w * .5f, cy = s.h * .5f, d = 1 / (cx * cx + cy * cy), cell = std::max(1.f, std::max(s.w, s.h) / 2200.f);
    const int S = 256; std::vector<float> g((size_t)S * S); uint32_t q = 2463534242u; auto rnd = [&] { q ^= q << 13; q ^= q >> 17; q ^= q << 5; return (q & 0xffff) / 65535.f - .5f; }; for (float& v : g) v = rnd() + rnd() + rnd();
    parallel(s.h, [&](int a, int b) { for (int y = a; y < b; y++) { uint8_t* p = s.y(y); float dy = (y - cy) * (y - cy); for (int x = 0; x < s.w; x++) {
        float v = p[x]; if (vignette > 0) { float r = ((x - cx) * (x - cx) + dy) * d; v *= 1 - vignette * r * r * .85f; }
        if (grain > 0) { float X = x / cell, Y = y / cell; int xi = (int)X, yi = (int)Y; float fx = X - xi, fy = Y - yi; auto at = [&](int i, int j) { return g[(size_t)((yi + j) & (S - 1)) * S + ((xi + i + ((yi + j) >> 8) * 91) & (S - 1))]; }; float n = (at(0, 0) * (1 - fx) + at(1, 0) * fx) * (1 - fy) + (at(0, 1) * (1 - fx) + at(1, 1) * fx) * fy; float m = v / 255; v += n * grain * 26 * (.25f + 3 * m * (1 - m)); }
        p[x] = u8(v);
    } } });
}

// Is it skin? 0..1. Wide on purpose: every skin has nearly the same hue, only its light changes.
inline float skin(float y, float v, float u) { float h = v * .82f - u * .57f, across = v * .57f + u * .82f; auto in = [](float x, float a, float b, float s) { return std::clamp((x - a) / s, 0.f, 1.f) * std::clamp((b - x) / s, 0.f, 1.f); }; return in(h, 5, 62, 7) * in(across, -22, 24, 8) * in(y, 18, 252, 22); }

// Smooths the skin of the people in the mask, and nothing else: eyes, hair and lips are edges, or are not skin. smooth, glow, even: 0..1.
// Where a face is known point by point, those points say what is skin: brows, eyes and lips are left alone. p: 478 points for each face.
inline void beauty(Nv21& s, const float* mask, int mw, int mh, float smooth, float glow, float even, const Flat* flat = nullptr, const float* p = nullptr, int faces = 0) {
    const int K = std::max(1, (int)std::lround(std::max(s.w, s.h) / 2000.)) * 2; const int lw = s.w / K, lh = s.h / K; const size_t n = (size_t)lw * lh; std::vector<float> mk(mask, mask + (size_t)mw * mh), Y(n), V(n), U(n), m(n);
    parallel(lh, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < lw; x++) {
        float t = 0, v = 0, u = 0; for (int j = 0; j < K; j++) for (int i = 0; i < K; i++) t += s.y(y * K + j)[x * K + i]; for (int j = 0; j < K / 2; j++) for (int i = 0; i < K / 2; i++) { const uint8_t* c = s.vu(y * K / 2 + j) + (x * K / 2 + i) * 2; v += c[0]; u += c[1]; }
        size_t i = (size_t)y * lw + x; Y[i] = t / (K * K * 255.f); V[i] = v / (K * K / 4) - 128; U[i] = u / (K * K / 4) - 128; m[i] = skin(Y[i] * 255, V[i], U[i]) * std::clamp((sample(mk, mw, mh, (x + .5f) * mw / lw - .5f, (y + .5f) * mh / lh - .5f) - .3f) * 2.5f, 0.f, 1.f);
    } });
    if (flat && faces > 0) { std::vector<float> z(n, -1.f); for (int k = 0; k < faces; k++) bare(*flat, p + (size_t)k * 478 * 3, s.w, s.h, z.data(), lw, lh); for (size_t i = 0; i < n; i++) if (z[i] >= 0) m[i] = skin(Y[i] * 255, V[i], U[i]) * z[i]; }
    double W = 0, mv = 0, mu = 0; for (size_t i = 0; i < n; i++) { W += m[i]; mv += m[i] * V[i]; mu += m[i] * U[i]; } if (W < n * 2e-4) return; mv /= W; mu /= W;
    std::vector<float> base = Y; guided(Y, base, lw, lh, std::max(3, lw / 110), .0016f); guided(Y, m, lw, lh, std::max(2, lw / 160), .0009f);
    parallel(s.h / 2, [&](int a, int b) { for (int r = a; r < b; r++) {
        for (int j = 0; j < 2; j++) { int y = 2 * r + j; uint8_t* p = s.y(y); for (int x = 0; x < s.w; x++) { float X = (x + .5f) / K - .5f, Q = (y + .5f) / K - .5f, k = std::clamp(sample(m, lw, lh, X, Q), 0.f, 1.f); if (k < .01f) continue;
            float v = p[x], lo = sample(Y, lw, lh, X, Q) * 255, ba = sample(base, lw, lh, X, Q) * 255; // the pores (what is finer than the small picture) stay for the most part: without them skin is plastic
            float o = v + (ba - lo) * smooth * .88f - (v - lo) * smooth * .35f; float l = o / 255; o += glow * 46 * l * (1 - l) * (1.25f - .5f * l); p[x] = u8(v + (o - v) * k); } }
        uint8_t* c = s.vu(r); for (int x = 0; x < s.w; x += 2) { float X = (x + 1.f) / K - .5f, Q = (2 * r + 1.f) / K - .5f, k = std::clamp(sample(m, lw, lh, X, Q), 0.f, 1.f); if (k < .01f) continue; float e = k * even * .55f; c[x] = u8(c[x] + ((float)mv + 128 - c[x]) * e); c[x + 1] = u8(c[x + 1] + ((float)mu + 128 - c[x + 1]) * e); }
    } });
}

// The last of the grain. In each small neighbourhood, what moves no more than the grain of the flat parts of the same light is grain, and goes;
// what moves more is cloth, skin or hair, and stays. k: 0 nothing, 1 usual. black: how much the darkest tones are deepened, 0..1.
inline void quiet(Nv21& s, float k, float black) {
    auto calm = [&](std::vector<float>& a, const std::vector<float>& light, int w, int h, int r, float force) { // light: 0..255, says which grain to expect
        const size_t n = (size_t)w * h; std::vector<float> m(n), d(n), e(n), E(n); box(a, m, w, h, r); parallel(h, [&](int p, int q) { for (size_t i = (size_t)p * w; i < (size_t)q * w; i++) { d[i] = a[i] - m[i]; e[i] = d[i] * d[i]; } }); box(e, E, w, h, r * 3 + 1);
        // The calmest tenth of the places of each light shows the grain alone.
        const int B = 12; std::vector<float> of[B]; for (int y = 2; y < h; y += 5) for (int x = 2; x < w; x += 5) { size_t i = (size_t)y * w + x; of[std::min(B - 1, (int)(light[i] * B / 256))].push_back(E[i]); } float g[B + 1]; float all = -1;
        for (int b = 0; b < B; b++) { if (of[b].size() < 300) { g[b] = -1; continue; } auto t = of[b].begin() + of[b].size() / 10; std::nth_element(of[b].begin(), t, of[b].end()); g[b] = *t; if (all < 0 || g[b] < all) all = g[b]; }
        if (all < 0) return; for (int b = 0; b < B; b++) if (g[b] < 0) g[b] = all; g[B] = g[B - 1]; for (int b = 1; b < B; b++) g[b] = std::min(g[b], 2.2f * g[b - 1] + .3f); for (int b = B - 2; b >= 0; b--) g[b] = std::min(g[b], 2.2f * g[b + 1] + .3f); // one light cannot be much worse than the next
        parallel(h, [&](int p, int q) { for (size_t i = (size_t)p * w; i < (size_t)q * w; i++) { float l = std::clamp(light[i] * B / 256 - .5f, 0.f, B - 1.f); int b = (int)l; float N = (g[b] + (g[b + 1] - g[b]) * (l - b)) * force, keep = std::clamp((E[i] - N) / (E[i] + 1e-4f), 0.f, 1.f), own = e[i] / (N * 11 + 1e-4f); keep = std::max(keep, std::min(1.f, own * own)); a[i] = m[i] + d[i] * keep; } });
    };
    const int w = s.w, h = s.h; const size_t n = (size_t)w * h;
    if (k > 0) {
        std::vector<float> Y(n), L(n); for (size_t i = 0; i < n; i++) Y[i] = s.d[i]; box(Y, L, w, h, 4); calm(Y, L, w, h, 1, 1.8f * k); calm(Y, L, w, h, 3, 1.5f * k);
        const int cw = w / 2, ch = h / 2; std::vector<float> l((size_t)cw * ch); parallel(ch, [&](int p, int q) { for (int y = p; y < q; y++) for (int x = 0; x < cw; x++) l[(size_t)y * cw + x] = L[(size_t)2 * y * w + 2 * x]; });
        for (int c = 0; c < 2; c++) { std::vector<float> C((size_t)cw * ch); for (size_t i = 0; i < C.size(); i++) C[i] = s.d[n + 2 * i + c]; calm(C, l, cw, ch, 2, 2.4f * k); calm(C, l, cw, ch, 5, 2.f * k); for (size_t i = 0; i < C.size(); i++) s.d[n + 2 * i + c] = u8(C[i]); }
        // Between two whole numbers, a pattern instead of a step: a wall that became smooth must not show stairs.
        parallel(h, [&](int p, int q) { static const float D[4] = {-.375f, .125f, .375f, -.125f}; for (int y = p; y < q; y++) for (int x = 0; x < w; x++) s.y(y)[x] = u8(Y[(size_t)y * w + x] + D[(y & 1) * 2 + (x & 1)]); });
    }
    if (black > 0) { uint8_t t[256]; for (int i = 0; i < 256; i++) t[i] = i < 72 ? u8(i * (1 - black * (1 - i / 72.f))) : (uint8_t)i; for (size_t i = 0; i < n; i++) s.d[i] = t[s.d[i]]; }
}

// How much brighter than paper each part may shine on a screen that can: the map that goes with the photo. One byte a point, four times smaller.
inline std::vector<uint8_t> shine(const Nv21& s) {
    const int w = s.w / 4, h = s.h / 4; const size_t n = (size_t)w * h; std::vector<float> g(n), m(n);
    parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < w; x++) { float t = 0; for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) t += s.y(y * 4 + j)[x * 4 + i]; g[(size_t)y * w + x] = t / (16 * 255.f); } });
    for (size_t i = 0; i < n; i++) { float t = std::clamp((g[i] - .52f) / .46f, 0.f, 1.f); m[i] = t * t * (3 - 2 * t); }
    guided(g, m, w, h, std::max(4, w / 60), .003f); std::vector<uint8_t> o(n); for (size_t i = 0; i < n; i++) o[i] = u8(std::clamp(m[i], 0.f, 1.f) * 255); return o;
}

} // namespace lab
