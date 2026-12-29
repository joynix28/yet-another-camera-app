// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include "base.hpp"
namespace lab {
// A page under a lamp: the paper becomes white everywhere, shadows of the phone included, the ink stays.
inline void scan(Nv21& s) {
    const int K = 16; int w = s.w / K, h = s.h / K; std::vector<float> bg((size_t)w * h), t;
    parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < w; x++) { int hist[64] = {0}; for (int j = 0; j < K; j++) for (int i = 0; i < K; i++) hist[s.y(y * K + j)[x * K + i] >> 2]++; int left = K * K / 5, v = 63; while (v > 0 && (left -= hist[v]) > 0) v--; bg[(size_t)y * w + x] = v * 4 + 2.f; } });
    // The paper is the brightest thing around: takes the brightest of the neighbourhood, then smooths it.
    for (int pass = 0; pass < 3; pass++) { t = bg; for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float m = 0; for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) m = std::max(m, t[(size_t)std::clamp(y + j, 0, h - 1) * w + std::clamp(x + i, 0, w - 1)]); bg[(size_t)y * w + x] = m; } }
    box(bg, t, w, h, 3); bg = t;
    parallel(s.h, [&](int a, int b) { for (int y = a; y < b; y++) { uint8_t* p = s.y(y); for (int x = 0; x < s.w; x++) { float v = p[x] / std::max(24.f, sample(bg, w, h, (x + .5f) / K - .5f, (y + .5f) / K - .5f)); v = (v - .32f) / .56f; p[x] = u8(255 * std::clamp(v, 0.f, 1.f)); } } });
    size_t n = (size_t)s.w * s.h / 2; uint8_t* c = s.vu(0); for (size_t i = 0; i < n; i++) { float d = c[i] - 128.f, k = std::clamp((std::abs(d) - 6) / 12, 0.f, 1.1f); c[i] = u8(128 + d * k); }
}
} // namespace lab
