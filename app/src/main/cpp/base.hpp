// SPDX-License-Identifier: GPL-3.0-or-later
// Small tools shared by the photo lab. No Android here: everything in these headers is tested on a computer.
#pragma once
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <thread>
#include <vector>

namespace lab {

inline int cores() { unsigned n = std::thread::hardware_concurrency(); return (int)std::clamp(n ? n : 4u, 1u, 8u); }

// Runs f(from, to) over [0, n), cut in slices, on every core.
template <class F> void parallel(int n, F&& f, int grain = 16) {
    if (n <= 0) return;
    int t = std::min(cores(), (n + grain - 1) / grain);
    if (t <= 1) { f(0, n); return; }
    std::atomic<int> next{0};
    auto run = [&] { for (;;) { int a = next.fetch_add(grain); if (a >= n) return; f(a, std::min(n, a + grain)); } };
    std::vector<std::thread> pool;
    for (int i = 1; i < t; i++) pool.emplace_back(run);
    run();
    for (auto& p : pool) p.join();
}

// A picture as Android wants it for JPEG: a plane of luma, then V and U interleaved at half size.
struct Nv21 {
    int w = 0, h = 0;
    std::vector<uint8_t> d;
    Nv21() = default;
    Nv21(int w_, int h_) : w(w_), h(h_), d((size_t)w_ * h_ * 3 / 2) {}
    uint8_t* y(int r) { return d.data() + (size_t)r * w; }
    const uint8_t* y(int r) const { return d.data() + (size_t)r * w; }
    uint8_t* vu(int r) { return d.data() + (size_t)w * h + (size_t)r * w; }
    const uint8_t* vu(int r) const { return d.data() + (size_t)w * h + (size_t)r * w; }
};

// The three planes of a camera frame, whatever their strides.
struct Planes { const uint8_t *y, *u, *v; int ys, us, vs, up, vp; };

inline void pack(const Planes& p, Nv21& o) {
    parallel(o.h, [&](int a, int b) { for (int r = a; r < b; r++) std::memcpy(o.y(r), p.y + (size_t)r * p.ys, o.w); }, 64);
    parallel(o.h / 2, [&](int a, int b) {
        for (int r = a; r < b; r++) {
            uint8_t* t = o.vu(r);
            const uint8_t *u = p.u + (size_t)r * p.us, *v = p.v + (size_t)r * p.vs;
            for (int x = 0; x < o.w / 2; x++) { t[2 * x] = v[x * p.vp]; t[2 * x + 1] = u[x * p.up]; }
        }
    }, 64);
}

struct Gray {
    int w = 0, h = 0;
    std::vector<uint8_t> d;
    const uint8_t* row(int r) const { return d.data() + (size_t)r * w; }
};

// Mean of k by k squares.
inline Gray shrink(const uint8_t* s, int w, int h, int stride, int k) {
    Gray g; g.w = w / k; g.h = h / k; g.d.resize((size_t)g.w * g.h);
    parallel(g.h, [&](int a, int b) {
        std::vector<uint32_t> sum(g.w);
        for (int r = a; r < b; r++) {
            std::fill(sum.begin(), sum.end(), 0);
            for (int j = 0; j < k; j++) { const uint8_t* q = s + (size_t)(r * k + j) * stride; for (int x = 0; x < g.w; x++) for (int i = 0; i < k; i++) sum[x] += q[x * k + i]; }
            for (int x = 0; x < g.w; x++) g.d[(size_t)r * g.w + x] = (uint8_t)((sum[x] + k * k / 2) / (k * k));
        }
    });
    return g;
}

inline uint8_t u8(float v) { return (uint8_t)(v < 0 ? 0 : v > 255 ? 255 : v + 0.5f); }

// Mean over a square of side 2r+1, whatever r costs the same.
inline void box(const std::vector<float>& in, std::vector<float>& out, int w, int h, int r) {
    std::vector<float> t(in.size());
    parallel(h, [&](int a, int b) {
        for (int y = a; y < b; y++) {
            const float* s = &in[(size_t)y * w]; float* d = &t[(size_t)y * w];
            float sum = 0; int n = 0;
            for (int x = 0; x <= std::min(r, w - 1); x++) { sum += s[x]; n++; }
            for (int x = 0; x < w; x++) {
                d[x] = sum / n;
                if (x + r + 1 < w) { sum += s[x + r + 1]; n++; }
                if (x - r >= 0) { sum -= s[x - r]; n--; }
            }
        }
    });
    out.resize(in.size());
    parallel(w, [&](int a, int b) {
        std::vector<float> sum(b - a, 0.f); int n = 0;
        for (int y = 0; y <= std::min(r, h - 1); y++) { for (int x = a; x < b; x++) sum[x - a] += t[(size_t)y * w + x]; n++; }
        for (int y = 0; y < h; y++) {
            for (int x = a; x < b; x++) out[(size_t)y * w + x] = sum[x - a] / n;
            if (y + r + 1 < h) { for (int x = a; x < b; x++) sum[x - a] += t[(size_t)(y + r + 1) * w + x]; n++; }
            if (y - r >= 0) { for (int x = a; x < b; x++) sum[x - a] -= t[(size_t)(y - r) * w + x]; n--; }
        }
    }, 64);
}

// Finds, for each area, the line p = a g + b that follows the picture g (He et al., guided filter).
inline void guidedLine(const std::vector<float>& g, const std::vector<float>& p, int w, int h, int r, float eps, std::vector<float>& oa, std::vector<float>& ob) {
    size_t n = g.size();
    std::vector<float> gg(n), gp(n), mg, mp, mgg, mgp, a(n), b(n);
    for (size_t i = 0; i < n; i++) { gg[i] = g[i] * g[i]; gp[i] = g[i] * p[i]; }
    box(g, mg, w, h, r); box(p, mp, w, h, r); box(gg, mgg, w, h, r); box(gp, mgp, w, h, r);
    for (size_t i = 0; i < n; i++) { a[i] = (mgp[i] - mg[i] * mp[i]) / (mgg[i] - mg[i] * mg[i] + eps); b[i] = mp[i] - a[i] * mg[i]; }
    box(a, oa, w, h, r); box(b, ob, w, h, r);
}
inline void guided(const std::vector<float>& g, std::vector<float>& p, int w, int h, int r, float eps) {
    std::vector<float> a, b; guidedLine(g, p, w, h, r, eps, a, b); for (size_t i = 0; i < g.size(); i++) p[i] = a[i] * g[i] + b[i];
}

inline float sample(const std::vector<float>& s, int w, int h, float x, float y) {
    x = std::clamp(x, 0.f, w - 1.001f); y = std::clamp(y, 0.f, h - 1.001f);
    int x0 = (int)x, y0 = (int)y; float fx = x - x0, fy = y - y0;
    const float* p = &s[(size_t)y0 * w + x0];
    int dx = x0 + 1 < w ? 1 : 0; int dy = y0 + 1 < h ? w : 0;
    return (p[0] * (1 - fx) + p[dx] * fx) * (1 - fy) + (p[dy] * (1 - fx) + p[dy + dx] * fx) * fy;
}

// Reads a colour at a point, 0..255.
inline void rgbAt(const Nv21& s, int x, int y, float* o) {
    float Y = s.y(y)[x]; const uint8_t* c = s.vu(std::min(y / 2, s.h / 2 - 1)) + (x / 2) * 2;
    float v = c[0] - 128.f, u = c[1] - 128.f;
    o[0] = Y + 1.402f * v; o[1] = Y - 0.344136f * u - 0.714136f * v; o[2] = Y + 1.772f * u;
}

// A reduced copy in colour, turned clockwise by turn degrees. out holds ow * oh * 3 bytes.
inline void thumb(const Nv21& s, int turn, int ow, int oh, uint8_t* out) {
    bool side = turn % 180 != 0;
    int W = side ? s.h : s.w, H = side ? s.w : s.h;            // size once upright
    float kx = (float)W / ow, ky = (float)H / oh;
    int nx = std::max(1, (int)(kx + .5f)), ny = std::max(1, (int)(ky + .5f));
    int stepx = std::max(1, nx / 4), stepy = std::max(1, ny / 4);
    parallel(oh, [&](int a, int b) {
        for (int r = a; r < b; r++) for (int c = 0; c < ow; c++) {
            float acc[3] = {0, 0, 0}, q[3]; int n = 0;
            for (int j = 0; j < ny; j += stepy) for (int i = 0; i < nx; i += stepx) {
                int ux = std::min(W - 1, (int)(c * kx) + i), uy = std::min(H - 1, (int)(r * ky) + j), x, y;
                switch (turn) { case 90: x = uy; y = s.h - 1 - ux; break; case 180: x = s.w - 1 - ux; y = s.h - 1 - uy; break; case 270: x = s.w - 1 - uy; y = ux; break; default: x = ux; y = uy; }
                rgbAt(s, x, y, q); acc[0] += q[0]; acc[1] += q[1]; acc[2] += q[2]; n++;
            }
            uint8_t* o = out + ((size_t)r * ow + c) * 3;
            for (int k = 0; k < 3; k++) o[k] = u8(acc[k] / n);
        }
    });
}

} // namespace lab
