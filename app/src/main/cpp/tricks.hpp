// SPDX-License-Identifier: GPL-3.0-or-later
// Pictures bent or redrawn, for fun, and lights that spread. The same rules as in Painter.kt.
#pragma once
#include "base.hpp"

namespace lab {

// Lights spread softly over their surroundings, colours included. k: 0..1.
inline void bloom(Nv21& s, float k) {
    if (k <= 0) return; const int K = 8, w = s.w / K, h = s.h / K; const size_t n = (size_t)w * h; std::vector<float> Y(n), V(n), U(n);
    parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < w; x++) { float t = 0, v = 0, u = 0; for (int j = 0; j < K; j += 2) for (int i = 0; i < K; i += 2) t += s.y(y * K + j)[x * K + i]; for (int j = 0; j < K / 2; j++) for (int i = 0; i < K / 2; i++) { const uint8_t* c = s.vu(y * K / 2 + j) + x * K + i * 2; v += c[0]; u += c[1]; } size_t i = (size_t)y * w + x; t /= 16 * 255.f; Y[i] = t * t; V[i] = (v / 16 - 128) * t; U[i] = (u / 16 - 128) * t; } });
    const int r = std::max(2, w / 45); for (auto* p : {&Y, &V, &U}) for (int q = 0; q < 2; q++) { std::vector<float> o(n); box(*p, o, w, h, r); p->swap(o); }
    parallel(s.h / 2, [&](int a, int b) { for (int q = a; q < b; q++) {
        for (int j = 0; j < 2; j++) { uint8_t* p = s.y(2 * q + j); for (int x = 0; x < s.w; x++) p[x] = u8(255 - (255 - p[x]) * (1 - std::min(1.f, sample(Y, w, h, (x + .5f) / K - .5f, (2 * q + j + .5f) / K - .5f)) * k * .6f)); }
        uint8_t* c = s.vu(q); for (int x = 0; x < s.w; x += 2) { float X = (x + 1.f) / K - .5f, Q = (2 * q + 1.f) / K - .5f; c[x] = u8(c[x] + sample(V, w, h, X, Q) * k * .45f); c[x + 1] = u8(c[x + 1] + sample(U, w, h, X, Q) * k * .45f); }
    } });
}

// kind: 1 mirror, 2 four, 3 kaleidoscope, 4 fisheye, 5 mosaic, 6 glitch, 7 sketch. turn: how the picture must be turned to stand head up.
inline void trick(Nv21& s, int kind, int turn) {
    if (kind <= 0) return; const Nv21 in = s; const bool side = turn % 180 != 0; const float W = side ? s.h : s.w, H = side ? s.w : s.h, asp = H / W;
    auto toUp = [&](float x, float y, float& u, float& v) { switch (turn) { case 90: u = 1 - y; v = x; break; case 180: u = 1 - x; v = 1 - y; break; case 270: u = y; v = 1 - x; break; default: u = x; v = y; } };
    auto back = [&](float u, float v, float& x, float& y) { switch (turn) { case 90: x = v; y = 1 - u; break; case 180: x = 1 - u; y = 1 - v; break; case 270: x = 1 - v; y = u; break; default: x = u; y = v; } };
    auto noise = [](float a) { float v = std::sin(a * 12.9898f) * 43758.547f; return v - std::floor(v); }; auto fold = [](float a) { a = a - 2 * std::floor(a / 2); return 1 - std::abs(1 - a); };
    auto warp = [&](float& u, float& v) {
        if (kind == 1) u = .5f - std::abs(u - .5f); else if (kind == 2) { u = .5f + std::abs(u - .5f); v = .5f + std::abs(v - .5f); u = 1.5f - u; v = 1.5f - v; }
        else if (kind == 3) { float x = u - .5f, y = (v - .5f) * asp, r = std::hypot(x, y), a = std::atan2(y, x), q = 1.0471976f; a = a - q * std::floor(a / q); a = std::abs(a - q / 2); u = fold(r * std::cos(a) + .5f); v = fold(r * std::sin(a) / asp + .5f); }
        else if (kind == 4) { float x = u - .5f, y = v - .5f, r = std::min(1.f, std::hypot(x, y * asp) * 2), k = .42f + .58f * r * r; u = .5f + x * k; v = .5f + y * k; }
        else if (kind == 5) { float n = 44, m = std::floor(n * asp); u = (std::floor(u * n) + .5f) / n; v = (std::floor(v * m) + .5f) / m; }
        else if (kind == 6) { float row = std::floor(v * 46), z = noise(row); if (z > .72f) u = std::clamp(u + (noise(row + 7) - .5f) * .09f, 0.f, 1.f); }
    };
    auto Y = [&](float x, float y) { x = std::clamp(x * s.w - .5f, 0.f, s.w - 1.001f); y = std::clamp(y * s.h - .5f, 0.f, s.h - 1.001f); int i = (int)x, j = (int)y; float a = x - i, b = y - j; const uint8_t *p = in.y(j), *q = in.y(std::min(j + 1, s.h - 1)); int k = std::min(i + 1, s.w - 1); return (p[i] * (1 - a) + p[k] * a) * (1 - b) + (q[i] * (1 - a) + q[k] * a) * b; };
    auto C = [&](float x, float y, float& v, float& u) { int i = std::clamp((int)(x * s.w / 2), 0, s.w / 2 - 1), j = std::clamp((int)(y * s.h / 2), 0, s.h / 2 - 1); const uint8_t* p = in.vu(j) + 2 * i; v = p[0]; u = p[1]; };
    if (kind == 7) { // a pencil: dark where the light changes
        const float d = std::max(s.w, s.h) / 1100.f; parallel(s.h, [&](int a, int b) { for (int y = a; y < b; y++) { uint8_t* p = s.y(y); for (int x = 0; x < s.w; x++) { float X = (x + .5f) / s.w, Q = (y + .5f) / s.h, dx = d / s.w, dy = d / s.h, g = std::hypot(Y(X + dx, Q) - Y(X - dx, Q), Y(X, Q + dy) - Y(X, Q - dy)), l = Y(X, Q); p[x] = u8(250 - std::min(230.f, g * 3.4f) - std::max(0.f, 70 - l) * .9f); } } }); std::fill(s.vu(0), s.vu(0) + (size_t)s.w * (s.h / 2), 128); return; }
    parallel(s.h, [&](int a, int b) { for (int y = a; y < b; y++) { uint8_t* p = s.y(y); for (int x = 0; x < s.w; x++) { float u, v, X, Q; toUp((x + .5f) / s.w, (y + .5f) / s.h, u, v); float row = v; warp(u, v); back(u, v, X, Q); float l = Y(X, Q); if (kind == 6) l *= std::fmod(row * 260, 1.f) < .5f ? .9f : 1.03f; p[x] = u8(l); } } });
    parallel(s.h / 2, [&](int a, int b) { for (int y = a; y < b; y++) { uint8_t* p = s.vu(y); for (int x = 0; x < s.w / 2; x++) { float u, v, X, Q, cv, cu; toUp((x + .5f) * 2 / s.w, (y + .5f) * 2 / s.h, u, v); warp(u, v); if (kind == 6) { float t; back(std::min(1.f, u + .012f), v, X, Q); C(X, Q, cv, t); back(std::max(0.f, u - .012f), v, X, Q); C(X, Q, t, cu); } else { back(u, v, X, Q); C(X, Q, cv, cu); } p[2 * x] = (uint8_t)cv; p[2 * x + 1] = (uint8_t)cu; } } });
}

} // namespace lab
