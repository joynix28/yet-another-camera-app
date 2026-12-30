// SPDX-License-Identifier: GPL-3.0-or-later
// Blurs what is behind somebody the way a large lens does: discs of light, and nothing of the person in the blur.
#pragma once
#include "base.hpp"

namespace lab {

// The mask, four times smaller than the picture, its edges brought to those of the picture.
inline std::vector<uint8_t> refined(const Nv21& s, const float* mask, int mw, int mh) {
    const int K = 4, lw = s.w / K, lh = s.h / K; std::vector<float> guide((size_t)lw * lh), m(guide.size()), mk(mask, mask + (size_t)mw * mh);
    parallel(lh, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < lw; x++) { float t = 0; for (int j = 0; j < K; j++) for (int k = 0; k < K; k++) t += s.y(y * K + j)[x * K + k]; size_t i = (size_t)y * lw + x; guide[i] = t / (K * K * 255.f); m[i] = sample(mk, mw, mh, (x + .5f) * mw / lw - .5f, (y + .5f) * mh / lh - .5f); } });
    guided(guide, m, lw, lh, std::max(2, (int)std::lround(1.6f * lw / mw)), 0.0002f); std::vector<uint8_t> o(m.size()); for (size_t i = 0; i < m.size(); i++) o[i] = u8(std::clamp((m[i] - .04f) / .92f, 0.f, 1.f) * 255); return o;
}

// mask: mw by mh, 1 on the person and less where hair lets the light through, laid out like the picture (not turned). strength 0..1. shape of the lights: 0 round, 1 hexagon, 2 oval standing in the picture as it is stored, 3 oval lying, 4 swirl.
inline void portrait(Nv21& s, const float* mask, int mw, int mh, float strength, int shape = 0) {
    const int K = 4; int lw = s.w / K, lh = s.h / K; size_t n = (size_t)lw * lh;
    std::vector<float> guide(n), m(n), V(n), U(n);
    std::vector<float> mk(mask, mask + (size_t)mw * mh);
    parallel(lh, [&](int a, int b) {
        for (int y = a; y < b; y++) for (int x = 0; x < lw; x++) {
            size_t i = (size_t)y * lw + x; float t = 0; for (int j = 0; j < K; j++) for (int k = 0; k < K; k++) t += s.y(y * K + j)[x * K + k];
            guide[i] = t / (K * K * 255.f); const uint8_t *c = s.vu(y * 2) + x * 4, *d = s.vu(y * 2 + 1) + x * 4;
            V[i] = (c[0] + c[2] + d[0] + d[2]) * .25f - 128; U[i] = (c[1] + c[3] + d[1] + d[3]) * .25f - 128;
            m[i] = sample(mk, mw, mh, (x + .5f) * mw / lw - .5f, (y + .5f) * mh / lh - .5f);
        }
    });
    // The edges of the picture sharpen those of the mask, no further than it is coarse: its hair is already the right one.
    guided(guide, m, lw, lh, std::max(2, (int)std::lround(1.6f * lw / mw)), 0.0002f);
    for (float& v : m) v = std::clamp((v - .04f) / .92f, 0.f, 1.f);
    int R = std::max(1, (int)(strength * lw * .032f + .5f));
    // Weight of each point of the background. Lights count more: that is what draws discs.
    std::vector<float> wt(n), py((size_t)(lw + 1) * lh), pv(py.size()), pu(py.size()), pw(py.size());
    for (size_t i = 0; i < n; i++) { float g = guide[i], b = 1 - m[i]; float g8 = g * g; g8 *= g8; g8 *= g8; wt[i] = (b * b + 1e-4f) * (1 + 7 * g8); }
    for (int y = 0; y < lh; y++) { size_t q = (size_t)y * (lw + 1); py[q] = pv[q] = pu[q] = pw[q] = 0; for (int x = 0; x < lw; x++) { size_t i = (size_t)y * lw + x; py[q + x + 1] = py[q + x] + guide[i] * wt[i]; pv[q + x + 1] = pv[q + x] + V[i] * wt[i]; pu[q + x + 1] = pu[q + x] + U[i] * wt[i]; pw[q + x + 1] = pw[q + x] + wt[i]; } }
    std::vector<int> half(2 * R + 1); for (int j = -R; j <= R; j++) { float a = std::abs((float)j), f = shape == 1 ? std::min(R * .9f, (R - a) * 1.75f) : shape == 2 ? .52f * std::sqrt(R * R - a * a) : shape == 3 ? (a <= .52f * R ? std::sqrt(R * R - a * a * 3.7f) : -1.f) : std::sqrt(R * R - a * a + .3f * R); half[j + R] = f < 0 || std::isnan(f) ? -1 : (int)f; }
    std::vector<float> bY(n), bV(n), bU(n);
    if (shape == 4) { // The swirl of old lenses: away from the middle, each light becomes a stroke that turns around it.
        float ca[56], sa[56], rd[56]; for (int i = 0; i < 56; i++) { ca[i] = std::cos((i + .5f) * 2.39996f); sa[i] = std::sin((i + .5f) * 2.39996f); rd[i] = std::sqrt((i + .5f) / 56) * R; } const float far = 2.f / std::max(lw, lh);
        parallel(lh, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < lw; x++) {
            float ex = x - lw * .5f, ey = y - lh * .5f, e = std::hypot(ex, ey), z = std::min(1.2f, e * far); if (e > 1e-3f) { ex /= e; ey /= e; } else { ex = 1; ey = 0; } float along = 1 + 1.3f * z, across = 1 / (1 + 1.6f * z), Y = 0, v = 0, u = 0, w = 1e-6f;
            for (int i = 0; i < 56; i++) { float r = ca[i] * rd[i] * across, t = sa[i] * rd[i] * along; int X = std::clamp((int)(x + ex * r - ey * t + .5f), 0, lw - 1), Q = std::clamp((int)(y + ey * r + ex * t + .5f), 0, lh - 1); size_t k = (size_t)Q * lw + X; Y += guide[k] * wt[k]; v += V[k] * wt[k]; u += U[k] * wt[k]; w += wt[k]; }
            size_t i = (size_t)y * lw + x; bY[i] = Y / w * 255; bV[i] = v / w; bU[i] = u / w; } }, 4);
    } else parallel(lh, [&](int a, int b) {
        for (int y = a; y < b; y++) for (int x = 0; x < lw; x++) {
            float Y = 0, v = 0, u = 0, w = 0;
            for (int j = -R; j <= R; j++) { int yy = y + j; if (yy < 0 || yy >= lh || half[j + R] < 0) continue; int c = half[j + R], x0 = std::max(0, x - c), x1 = std::min(lw, x + c + 1); size_t q = (size_t)yy * (lw + 1); Y += py[q + x1] - py[q + x0]; v += pv[q + x1] - pv[q + x0]; u += pu[q + x1] - pu[q + x0]; w += pw[q + x1] - pw[q + x0]; }
            size_t i = (size_t)y * lw + x; w = std::max(w, 1e-6f); bY[i] = Y / w * 255; bV[i] = v / w; bU[i] = u / w;
        }
    }, 4);
    parallel(s.h / 2, [&](int a, int b) {
        for (int r2 = a; r2 < b; r2++) {
            for (int j = 0; j < 2; j++) { int y = r2 * 2 + j; uint8_t* p = s.y(y); for (int x = 0; x < s.w; x++) { float X = (x + .5f) / K - .5f, Yy = (y + .5f) / K - .5f, k = sample(m, lw, lh, X, Yy); if (k > .995f) continue; p[x] = u8(p[x] * k + sample(bY, lw, lh, X, Yy) * (1 - k)); } }
            uint8_t* c = s.vu(r2); for (int x = 0; x < s.w / 2; x++) { float X = (2 * x + 1.f) / K - .5f, Yy = (2 * r2 + 1.f) / K - .5f, k = sample(m, lw, lh, X, Yy); if (k > .995f) continue; c[2 * x] = u8(c[2 * x] * k + (128 + sample(bV, lw, lh, X, Yy)) * (1 - k)); c[2 * x + 1] = u8(c[2 * x + 1] * k + (128 + sample(bU, lw, lh, X, Yy)) * (1 - k)); }
        }
    });
}

} // namespace lab
