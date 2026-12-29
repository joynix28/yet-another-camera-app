// SPDX-License-Identifier: GPL-3.0-or-later
// From what the sensor measured to a photo: several raw frames aligned and averaged before anything else is done to them,
// then colours, light and detail. Nothing of the phone's own processing goes through here.
#pragma once
#include "stack.hpp"

namespace lab {

struct Sensor {
    int cfa = 0;                       // 0 RGGB, 1 GRBG, 2 GBRG, 3 BGGR, as Android numbers them
    float black[4] = {64, 64, 64, 64}; // in the order of the square
    float white = 1023;
    float gain[3] = {2, 1, 2};         // white balance
    float ccm[9] = {1, 0, 0, 0, 1, 0, 0, 0, 1}; // sensor colours, balanced, to linear sRGB
    const float* shade = nullptr; int sw = 0, sh = 0; // light lost in the corners: R, G even, G odd, B
};

// Which colour stands where: 0 red, 1 green, 2 blue
#ifndef KW // the last ones are what measures on made-up and real scenes gave
#define KW .32f // width of the brush on a plain wall, in points of the sensor, when there is no grain
#define KN .30f // and across a fine line
#define KG .90f // on a plain wall when there is a lot of grain
#define G0 2.8f // difference between two frames where that begins, and where it is all there
#define G1 9.f
#define KC .85f // for the colours, which the eye sees less finely
#endif
inline const int* mosaic(int cfa) { static const int P[4][4] = {{0, 1, 1, 2}, {1, 0, 2, 1}, {1, 2, 0, 1}, {2, 1, 1, 0}}; return P[cfa & 3]; }

/**
 * The hand never holds perfectly still: from one frame to the next each colour of the sensor falls on another point of the scene.
 * Every point of the photo takes the samples that fell nearest to it, whatever the frame, along the edges rather than across
 * (Wronski et al., Handheld Multi-Frame Super-Resolution, 2019). What moved by itself is left out.
 */
class RawStack {
    const int w, h; Sensor s; float boost = 1, kept_ = 0, grit = 99; /* what differs between two frames of the same place: the grain, and it alone */
    struct Shot { std::vector<uint16_t> d; std::vector<Shift> f; std::vector<float> m; };
    std::vector<Shot> shots; std::vector<uint8_t> ref; Gray r2, r4; int gw = 0, gh = 0;
    static constexpr int B = 8;
    int hw() const { return w / 2; } int hh() const { return h / 2; }

    // Half size, square root: the noise is then nearly the same in the dark and in the light.
    std::vector<uint8_t> eye(const uint16_t* p, int stride) const {
        std::vector<uint8_t> o((size_t)hw() * hh()); float bl = (s.black[0] + s.black[1] + s.black[2] + s.black[3]) / 4, k = boost / (s.white - bl);
        parallel(hh(), [&](int a, int b) { for (int y = a; y < b; y++) { const uint16_t *u = p + (size_t)2 * y * stride, *v = u + stride; uint8_t* t = &o[(size_t)y * hw()]; for (int x = 0; x < hw(); x++) { float m = ((u[2 * x] + u[2 * x + 1] + v[2 * x] + v[2 * x + 1]) * .25f - bl) * k; t[x] = u8(255 * std::sqrt(std::clamp(m, 0.f, 1.f))); } } });
        return o;
    }
    static Shift at(const std::vector<Shift>& f, int gw, int gh, float x, float y) { // x, y in points of the half size
        float gx = std::clamp(x / TILE - .5f, 0.f, gw - 1.f), gy = std::clamp(y / TILE - .5f, 0.f, gh - 1.f); int x0 = std::min((int)gx, gw - 1), y0 = std::min((int)gy, gh - 1), x1 = std::min(x0 + 1, gw - 1), y1 = std::min(y0 + 1, gh - 1); float fx = gx - x0, fy = gy - y0;
        const Shift &p = f[(size_t)y0 * gw + x0], &q = f[(size_t)y0 * gw + x1], &r = f[(size_t)y1 * gw + x0], &t = f[(size_t)y1 * gw + x1]; return {(p.x * (1 - fx) + q.x * fx) * (1 - fy) + (r.x * (1 - fx) + t.x * fx) * fy, (p.y * (1 - fx) + q.y * fx) * (1 - fy) + (r.y * (1 - fx) + t.y * fx) * fy};
    }

public:
    RawStack(int w_, int h_, const Sensor& s_) : w(w_ & ~3), h(h_ & ~3), s(s_) {}
    float roughness() const { return grit; }
    int count() const { return (int)shots.size(); }
    float kept() const { return shots.size() > 1 ? kept_ / (shots.size() - 1) : 1.f; }
    void sensor(const Sensor& x) { s = x; }

    void add(const uint16_t* p, int stride) { // stride in points
        int W = hw(), H = hh(); Shot o; o.d.resize((size_t)w * h); parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) std::memcpy(&o.d[(size_t)y * w], p + (size_t)y * stride, w * 2); }, 64);
        if (shots.empty()) {
            double m = 0; long c = 0; float bl = (s.black[0] + s.black[3]) / 2; for (int y = 0; y < h; y += 16) for (int x = 0; x < w; x += 16) { m += o.d[(size_t)y * w + x] - bl; c++; }
            boost = (float)std::clamp(.22 * (s.white - bl) / std::max(1.0, m / c), 1.0, 40.0);
            ref = eye(o.d.data(), w); r2 = shrink(ref.data(), W, H, W, 4); r4 = shrink(r2.d.data(), r2.w, r2.h, r2.w, 4); shots.push_back(std::move(o)); return;
        }
        auto f = eye(o.d.data(), w); Gray f2 = shrink(f.data(), W, H, W, 4), f4 = shrink(f2.d.data(), f2.w, f2.h, f2.w, 4); o.f = field(ref.data(), r2, r4, f.data(), f2, f4, W, H, gw, gh); subpixel(ref.data(), f.data(), W, H, o.f, gw, gh);
        int bw = W / B, bh = H / B; struct Cell { float mean, bias; }; std::vector<Cell> cell((size_t)bw * bh);
        parallel(bh, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < bw; x++) {
            Shift d = at(o.f, gw, gh, x * B + B / 2, y * B + B / 2); int X = x * B, Y = y * B, ix = (int)std::floor(d.x), iy = (int)std::floor(d.y); float fx = d.x - ix, fy = d.y - iy; Cell& c = cell[(size_t)y * bw + x]; if (X + ix < 0 || Y + iy < 0 || X + ix + B + 1 > W || Y + iy + B + 1 > H) { c.mean = c.bias = 1e6f; continue; }
            float s1 = 0, s2 = 0; for (int j = 0; j < B; j++) { const uint8_t *u = &ref[(size_t)(Y + j) * W + X], *v = &f[(size_t)(Y + j + iy) * W + X + ix], *q = v + W; for (int i = 0; i < B; i++) { float e = (v[i] * (1 - fx) + v[i + 1] * fx) * (1 - fy) + (q[i] * (1 - fx) + q[i + 1] * fx) * fy - u[i]; s1 += e; s2 += std::abs(e); } } c.mean = s2 / (B * B); c.bias = std::abs(s1) / (B * B);
        } });
        auto median = [&](float Cell::*m) { std::vector<float> v; for (size_t i = 0; i < cell.size(); i += 4) if (cell[i].*m < 1e5f) v.push_back(cell[i].*m); if (v.empty()) return 1.f; std::nth_element(v.begin(), v.begin() + v.size() / 2, v.end()); return v[v.size() / 2]; };
        float still = median(&Cell::mean); grit = std::min(grit, still); float nm = std::max(1.2f, still), nb = std::max(.6f, median(&Cell::bias)); std::vector<float> g(cell.size());
        for (size_t i = 0; i < cell.size(); i++) g[i] = std::min(std::clamp(1.f - (cell[i].mean - 2.0f * nm) / (1.8f * nm), 0.f, 1.f), std::clamp(1.f - (cell[i].bias - 4.f * nb) / (4.f * nb), 0.f, 1.f));
        o.m = g; for (int y = 0; y < bh; y++) for (int x = 0; x < bw; x++) { float k = g[(size_t)y * bw + x]; for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) { int X = x + i, Y = y + j; if (X >= 0 && Y >= 0 && X < bw && Y < bh) k = std::min(k, g[(size_t)Y * bw + X] + .35f); } o.m[(size_t)y * bw + x] = k; }
        double k = 0; for (float v : o.m) k += v; kept_ += (float)(k / o.m.size()); shots.push_back(std::move(o));
    }

    // What multiplies the picture so that it is as bright as what was seen in the viewfinder. goal: 0..1, mean of the finished picture.
    float lightFor(float goal) const {
        const int* cfa = mosaic(s.cfa); std::vector<float> l; const auto& d = shots[0].d;
        for (int y = 0; y + 3 < h; y += 24) for (int x = 0; x + 3 < w; x += 24) { float c[3] = {0, 0, 0}; for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) { int q = (j & 1) * 2 + (i & 1); float v = (d[(size_t)(y + j) * w + x + i] - s.black[q]) / (s.white - s.black[q]) * s.gain[cfa[q]]; c[cfa[q]] += cfa[q] == 1 ? v / 8 : v / 4; } for (float& v : c) v = std::clamp(v, 0.f, 1.f); l.push_back(std::max(0.f, .2126f * (s.ccm[0] * c[0] + s.ccm[1] * c[1] + s.ccm[2] * c[2]) + .7152f * (s.ccm[3] * c[0] + s.ccm[4] * c[1] + s.ccm[5] * c[2]) + .0722f * (s.ccm[6] * c[0] + s.ccm[7] * c[1] + s.ccm[8] * c[2]))); }
        float lo = .5f, hi = 48; for (int i = 0; i < 18; i++) { float m = std::sqrt(lo * hi); double t = 0; for (float v : l) t += std::pow(std::min(1.f, v * m), 1 / 2.2f); (t / l.size() < goal ? lo : hi) = m; } return std::sqrt(lo * hi);
    }

    // light: what multiplies the picture, 1 = as measured.
    // zoom: only the middle is developed, and on a finer grid than the sensor's: each frame of a hand that shakes measured other places,
    // so there is more to draw than one frame holds. Up to twice as fine; beyond that nothing more is known.
    // want: points asked along the width, 0 for as many as the sensor has.
    Nv21 finish(float light, const Tone& tone, float zoom = 1, int want = 0) {
        zoom = std::max(1.f, zoom); const float ask = zoom * std::max(1.f, (float)want / w); const bool near = ask > 1.15f; const float fine = near ? std::min(ask, shots.size() > 3 ? 2.f : shots.size() > 1 ? 1.5f : 1.f) : 1; const int ow = near ? (int)(w / zoom * fine) & ~3 : w, oh = near ? (int)(h / zoom * fine) & ~3 : h; const float left = (w - ow / fine) * .5f, up = (h - oh / fine) * .5f;
        const int* cfa = mosaic(s.cfa); int W = hw(), H = hh(), bw = W / B, bh = H / B; auto mx = [&](int x) { return x < 0 ? -x : x >= w ? 2 * w - 2 - x : x; }; auto my = [&](int y) { return y < 0 ? -y : y >= h ? 2 * h - 2 - y : y; };
        std::vector<float> shade; if (s.shade && s.sw > 1 && s.sh > 1) shade.assign(s.shade, s.shade + (size_t)s.sw * s.sh * 4);
        float norm[4]; for (int q = 0; q < 4; q++) norm[q] = 1 / (s.white - s.black[q]);
        const int n = (int)shots.size();
        // Light and balance; may be a little below zero: cutting it there would tint the dark. Then green everywhere, along the edges and not across them (Hamilton and Adams).
        auto green = [&](const std::vector<uint16_t>& d, std::vector<float>& v, std::vector<float>& G) {
            v.resize((size_t)w * h); G.resize((size_t)w * h); parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < w; x++) { int q = (y & 1) * 2 + (x & 1); v[(size_t)y * w + x] = (d[(size_t)y * w + x] - s.black[q]) * norm[q] * s.gain[cfa[q]]; } });
            parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) { const float *c = &v[(size_t)y * w], *u1 = &v[(size_t)my(y - 1) * w], *d1 = &v[(size_t)my(y + 1) * w], *u2 = &v[(size_t)my(y - 2) * w], *d2 = &v[(size_t)my(y + 2) * w]; for (int x = 0; x < w; x++) {
                if (cfa[(y & 1) * 2 + (x & 1)] == 1) { G[(size_t)y * w + x] = c[x]; continue; }
                float l1 = c[mx(x - 1)], r1 = c[mx(x + 1)], l2 = c[mx(x - 2)], rr = c[mx(x + 2)], lx = 2 * c[x] - l2 - rr, ly = 2 * c[x] - u2[x] - d2[x], dx = std::abs(l1 - r1) + std::abs(lx), dy = std::abs(u1[x] - d1[x]) + std::abs(ly);
                float gx = (l1 + r1) * .5f + lx * .25f, gy = (u1[x] + d1[x]) * .5f + ly * .25f, wx = 1 / (dx * dx + 1e-6f), wy = 1 / (dy * dy + 1e-6f), g = (gx * wx + gy * wy) / (wx + wy);
                float lo = std::min({l1, r1, u1[x], d1[x]}), hi = std::max({l1, r1, u1[x], d1[x]}); G[(size_t)y * w + x] = std::clamp(g, lo - (hi - lo) * .25f, hi + (hi - lo) * .25f);
            } } });
        };
        // The same for every frame, kept small: a green for each point, so that the light is drawn with all the samples and not with half of them.
        const float ZERO = 2000, UNIT = 24000; auto pack = [&](const std::vector<float>& G) { std::vector<uint16_t> o(G.size()); parallel(h, [&](int a, int b) { for (size_t i = (size_t)a * w; i < (size_t)b * w; i++) o[i] = (uint16_t)std::clamp(G[i] * UNIT + ZERO, 0.f, 65535.f); }, 64); return o; };
        std::vector<float> v, G; std::vector<std::vector<uint16_t>> greens(n); if (n > 1) { for (int k = n - 1; k >= 0; k--) { green(shots[k].d, v, G); greens[k] = pack(G); } } else green(shots[0].d, v, G);
        // The shape of the brush at each place: long along an edge, small on fine detail, round and wide where all is plain.
        struct Brush { float a, b, c; }; std::vector<Brush> br((size_t)W * H);
        if (n > 1) {
            std::vector<float> q(ref.begin(), ref.end()), xx((size_t)W * H), xy(xx.size()), yy(xx.size()), t; box(q, t, W, H, 1); q.swap(t);
            for (int y = 1; y < H - 1; y++) for (int x = 1; x < W - 1; x++) { size_t i = (size_t)y * W + x; float gx = (q[i + 1] - q[i - 1]) * .5f, gy = (q[i + W] - q[i - W]) * .5f; xx[i] = gx * gx; xy[i] = gx * gy; yy[i] = gy * gy; }
            box(xx, t, W, H, 2); xx.swap(t); box(xy, t, W, H, 2); xy.swap(t); box(yy, t, W, H, 2); yy.swap(t); std::vector<float> e; for (size_t i = 0; i < xx.size(); i += 53) e.push_back(xx[i] + yy[i]); std::nth_element(e.begin(), e.begin() + e.size() * 3 / 10, e.end()); float noise = std::max(.4f, e[e.size() * 3 / 10]) * 1.6f; const float grain = std::clamp((grit - G0) / (G1 - G0), 0.f, 1.f), kw = KW + (KG - KW) * grain, kn = KN; /* the more grain, the wider the brush on plain places */
            parallel(H, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < W; x++) { size_t i = (size_t)y * W + x; float tr = xx[i] + yy[i], df = std::sqrt((xx[i] - yy[i]) * (xx[i] - yy[i]) + 4 * xy[i] * xy[i]), l1 = (tr + df) / 2, l2 = std::max(0.f, (tr - df) / 2); float k1 = l1 / (l1 + noise), k2 = l2 / (l2 + noise); // how sure there is something across, along
                float s1 = kw + (kn - kw) * k1, s2 = kw + (kn - kw) * k2, a1 = 1 / (s1 * s1), a2 = 1 / (s2 * s2); float cx = 1, cy = 0; if (df > 1e-6f) { cx = std::sqrt(std::max(0.f, (1 + (xx[i] - yy[i]) / df) / 2)); cy = std::sqrt(std::max(0.f, 1 - cx * cx)) * (xy[i] < 0 ? -1.f : 1.f); } br[i] = {a1 * cx * cx + a2 * cy * cy, (a1 - a2) * cx * cy, a1 * cy * cy + a2 * cx * cx}; } });
        }
        static const auto bell = [] { std::vector<float> t(1026); for (int i = 0; i < 1026; i++) t[i] = std::exp(-.5f * i / 64.f); return t; }();
        std::vector<float> Y((size_t)ow * oh), C((size_t)ow * oh / 2); const float* M = s.ccm;
        static const auto curve = [] { std::vector<float> t(4097); for (int i = 0; i <= 4096; i++) { float x = i / 1024.f; t[i] = x <= .0031308f ? 12.92f * x : 1.055f * std::pow(x, 1 / 2.4f) - .055f; } return t; }(); // up to four times white
        auto gamma = [&](float x) { if (x < .0031308f) return 12.92f * x; if (x < .02f) return 1.055f * std::pow(x, 1 / 2.4f) - .055f; x = std::min(x, 3.99f); float q = x * 1024; int i = (int)q; return curve[i] + (curve[i + 1] - curve[i]) * (q - i); };
        // All the frames at any place: the light with a fine brush, then what red and blue add to it with a wide one.
        const float wide = 1 / (KC * KC); auto merged = [&](float x, float y, const Shift* sh, const float* ro, const Brush& e, float fine, float* rgb) {
            float num = 0, den = 1e-9f, dn[3] = {0, 0, 0}, dd[3] = {1e-9f, 1e-9f, 1e-9f};
            for (int k = 0; k < n; k++) { float r = 1, px = x, py = y; if (k) { r = ro[k]; if (r <= .02f) continue; px += 2 * sh[k].x; py += 2 * sh[k].y; } int cx = (int)std::floor(px + .5f), cy = (int)std::floor(py + .5f); if (cx < 1 || cy < 1 || cx > w - 2 || cy > h - 2) { if (k) continue; cx = std::clamp(cx, 1, w - 2); cy = std::clamp(cy, 1, h - 2); }
                const uint16_t *q = &shots[k].d[(size_t)(cy - 1) * w], *p = &greens[k][(size_t)(cy - 1) * w]; float dy = cy - 1 - py;
                for (int J = -1; J <= 1; J++, dy += 1, q += w, p += w) { int row = ((cy + J) & 1) * 2; float dx = cx - 1 - px; for (int I = -1; I <= 1; I++, dx += 1) {
                    float z = (e.a * dx * dx + 2 * e.b * dx * dy + e.c * dy * dy) * fine, g = p[cx + I]; if (z < 15.9f) { float t = bell[(int)(z * 64)] * r; num += t * g; den += t; }
                    int at = row + ((cx + I) & 1), c = cfa[at]; if (c != 1) { float t = bell[std::min(1025, (int)((dx * dx + dy * dy) * wide * 64))] * r; dn[c] += t * ((q[cx + I] - s.black[at]) * norm[at] * s.gain[c] - (g - ZERO) / UNIT); dd[c] += t; } } } }
            rgb[1] = (num / den - ZERO) / UNIT; rgb[0] = rgb[1] + dn[0] / dd[0]; rgb[2] = rgb[1] + dn[2] / dd[2]; };
        // One frame alone, at a point of the sensor.
        auto alone = [&](int x, int y, float* rgb) { x = std::clamp(x, 0, w - 1); y = std::clamp(y, 0, h - 1); int i = x & 1, j = y & 1, me = cfa[j * 2 + i]; size_t ix = (size_t)y * w + x; float g = G[ix]; rgb[1] = g; auto diff = [&](int X, int Q) { size_t q = (size_t)my(Q) * w + mx(X); return v[q] - G[q]; };
            for (int c : {0, 2}) { if (me == c) { rgb[c] = v[ix]; continue; } float d; if (me == 1) { bool row = cfa[j * 2 + (i ^ 1)] == c; d = row ? (diff(x - 1, y) + diff(x + 1, y)) * .5f : (diff(x, y - 1) + diff(x, y + 1)) * .5f; }
                else { float a1 = diff(x - 1, y - 1), a2 = diff(x + 1, y + 1), b1 = diff(x + 1, y - 1), b2 = diff(x - 1, y + 1), ga = std::abs(a1 - a2) + 1e-4f, gb = std::abs(b1 - b2) + 1e-4f; d = ((a1 + a2) * gb + (b1 + b2) * ga) / (2 * (ga + gb)); } rgb[c] = g + d; } };
        if (near) parallel(oh / 2, [&](int a, int b) { std::vector<Shift> sh(n); std::vector<float> ro(n); for (int yy = a; yy < b; yy++) for (int xx = 0; xx < ow / 2; xx++) {
            float cx0 = left + (2 * xx + 1) / fine - .5f, cy0 = up + (2 * yy + 1) / fine - .5f, hx = cx0 * .5f - .25f, hy = cy0 * .5f - .25f; // middle of the four points, on the sensor and at half size
            float cv = 0, cu = 0, others = 0; const Brush e = n > 1 ? br[(size_t)std::clamp((int)(hy + .5f), 0, H - 1) * W + std::clamp((int)(hx + .5f), 0, W - 1)] : Brush{1, 0, 1};
            for (int k = 1; k < n; k++) { ro[k] = sample(shots[k].m, bw, bh, (hx + .5f) / B - .5f, (hy + .5f) / B - .5f); if (ro[k] > .02f) { sh[k] = at(shots[k].f, gw, gh, hx + .5f, hy + .5f); others += ro[k]; } }
            float sure = std::clamp((others - .6f) / 2.4f, 0.f, 1.f), lens[4] = {1, 1, 1, 1};
            if (!shade.empty()) { float X = std::clamp(hx / W, 0.f, 1.f) * (s.sw - 1), Q = std::clamp(hy / H, 0.f, 1.f) * (s.sh - 1); int x0 = std::min((int)X, s.sw - 2), y0 = std::min((int)Q, s.sh - 2); float fx = X - x0, fy = Q - y0; for (int k = 0; k < 4; k++) { auto z = [&](int i, int j) { return shade[((size_t)j * s.sw + i) * 4 + k]; }; lens[k] = (z(x0, y0) * (1 - fx) + z(x0 + 1, y0) * fx) * (1 - fy) + (z(x0, y0 + 1) * (1 - fx) + z(x0 + 1, y0 + 1) * fx) * fy; } }
            for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) {
                float x = left + (2 * xx + i + .5f) / fine - .5f, y = up + (2 * yy + j + .5f) / fine - .5f, rgb[3] = {0, 0, 0};
                if (sure < 1) { int X = (int)std::floor(x), Q = (int)std::floor(y); float fx = x - X, fy = y - Q, p[3]; for (int J = 0; J < 2; J++) for (int I = 0; I < 2; I++) { alone(X + I, Q + J, p); float g = (I ? fx : 1 - fx) * (J ? fy : 1 - fy); for (int c = 0; c < 3; c++) rgb[c] += p[c] * g; } }
                if (sure > 0) { float m[3]; merged(x, y, sh.data(), ro.data(), e, 1.15f, m); for (int c = 0; c < 3; c++) rgb[c] = sure >= 1 ? m[c] : rgb[c] + (m[c] - rgb[c]) * sure; }
                rgb[0] *= lens[0]; rgb[1] *= (lens[1] + lens[2]) * .5f; rgb[2] *= lens[3]; for (float& c : rgb) c = std::min(c, 1.f);
                float top = std::max({rgb[0], rgb[1], rgb[2]}), burnt = std::clamp((top - .92f) / .08f, 0.f, 1.f), o[3]; for (int c = 0; c < 3; c++) o[c] = M[c * 3] * rgb[0] + M[c * 3 + 1] * rgb[1] + M[c * 3 + 2] * rgb[2]; float lum = .2126f * o[0] + .7152f * o[1] + .0722f * o[2];
                for (float& c : o) { c = (c + (lum - c) * burnt * .8f) * light; if (c < 0) c = -.004f * (1 - std::exp(c / .004f)); c = gamma(c) * 255; } float l = .299f * o[0] + .587f * o[1] + .114f * o[2]; Y[(size_t)(2 * yy + j) * ow + 2 * xx + i] = l; cv += (o[0] - l) * .713f; cu += (o[2] - l) * .564f;
            }
            size_t q = ((size_t)yy * (ow / 2) + xx) * 2; C[q] = cv * .25f; C[q + 1] = cu * .25f;
        } }, 8);
        else parallel(h / 2, [&](int a, int b) { std::vector<Shift> sh(n); std::vector<float> ro(n); for (int yy = a; yy < b; yy++) for (int xx = 0; xx < W; xx++) {
            float cv = 0, cu = 0, others = 0; const Brush& e = br[(size_t)yy * W + xx];
            for (int k = 1; k < n; k++) { ro[k] = sample(shots[k].m, bw, bh, (xx + .5f) / B - .5f, (yy + .5f) / B - .5f); if (ro[k] > .02f) { sh[k] = at(shots[k].f, gw, gh, xx + .5f, yy + .5f); others += ro[k]; } }
            float sure = std::clamp((others - .6f) / 2.4f, 0.f, 1.f), lens[4] = {1, 1, 1, 1};
            if (!shade.empty()) { float X = (float)xx / W * (s.sw - 1), Yq = (float)yy / H * (s.sh - 1); int x0 = std::min((int)X, s.sw - 2), y0 = std::min((int)Yq, s.sh - 2); float fx = X - x0, fy = Yq - y0; for (int k = 0; k < 4; k++) { auto z = [&](int i, int j) { return shade[((size_t)j * s.sw + i) * 4 + k]; }; lens[k] = (z(x0, y0) * (1 - fx) + z(x0 + 1, y0) * fx) * (1 - fy) + (z(x0, y0 + 1) * (1 - fx) + z(x0 + 1, y0 + 1) * fx) * fy; } }
            for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) {
                int x = 2 * xx + i, y = 2 * yy + j, me = cfa[j * 2 + i]; size_t ix = (size_t)y * w + x; float rgb[3] = {0, 0, 0};
                if (sure < 1) { float g = G[ix]; rgb[1] = g; auto diff = [&](int X, int Yq) { size_t q = (size_t)my(Yq) * w + mx(X); return v[q] - G[q]; };
                    for (int c : {0, 2}) { if (me == c) { rgb[c] = v[ix]; continue; } float d; if (me == 1) { bool row = cfa[j * 2 + (i ^ 1)] == c; d = row ? (diff(x - 1, y) + diff(x + 1, y)) * .5f : (diff(x, y - 1) + diff(x, y + 1)) * .5f; }
                        else { float a1 = diff(x - 1, y - 1), a2 = diff(x + 1, y + 1), b1 = diff(x + 1, y - 1), b2 = diff(x - 1, y + 1), ga = std::abs(a1 - a2) + 1e-4f, gb = std::abs(b1 - b2) + 1e-4f; d = ((a1 + a2) * gb + (b1 + b2) * ga) / (2 * (ga + gb)); } rgb[c] = g + d; } }
                if (sure > 0) { float m[3]; merged(x, y, sh.data(), ro.data(), e, 1.f, m); for (int c = 0; c < 3; c++) rgb[c] = sure >= 1 ? m[c] : rgb[c] + (m[c] - rgb[c]) * sure; }
                rgb[0] *= lens[0]; rgb[1] *= (lens[1] + lens[2]) * .5f; rgb[2] *= lens[3]; for (float& c : rgb) c = std::min(c, 1.f); // burnt stays white, not pink
                float top = std::max({rgb[0], rgb[1], rgb[2]}), burnt = std::clamp((top - .92f) / .08f, 0.f, 1.f); // near the limit the colours are not to be trusted
                float o[3]; for (int c = 0; c < 3; c++) o[c] = M[c * 3] * rgb[0] + M[c * 3 + 1] * rgb[1] + M[c * 3 + 2] * rgb[2]; float lum = .2126f * o[0] + .7152f * o[1] + .0722f * o[2];
                for (float& c : o) { c = (c + (lum - c) * burnt * .8f) * light; if (c < 0) c = -.004f * (1 - std::exp(c / .004f)); c = gamma(c) * 255; } /* below zero there is only grain, or a colour no screen can show */ float l = .299f * o[0] + .587f * o[1] + .114f * o[2]; Y[ix] = l; cv += (o[0] - l) * .713f; cu += (o[2] - l) * .564f;
            }
            size_t q = ((size_t)yy * W + xx) * 2; C[q] = cv * .25f; C[q + 1] = cu * .25f;
        } }, 8);
        std::vector<float>().swap(G); std::vector<float>().swap(v); lone(Y, ow, oh); shots.clear(); shots.shrink_to_fit(); return render(Y, C, ow, oh, tone);
    }
};

// Cuts the middle of a picture, in the shape asked, and gives it the size asked: larger or smaller.
// Cubic, a little firmer than linear. ratio: long side over short side, 0 = as it is. side: length of the long side, 0 = as it is.
inline Nv21 crop(const Nv21& src, float zoom, float ratio, int side) {
    Nv21 half; const Nv21* in = &src; float cw = src.w, ch = src.h;
    if (ratio > 0) { if (cw > ch * ratio) cw = ch * ratio; else ch = cw / ratio; }
    cw /= zoom; ch /= zoom; float k = side > 0 ? side / std::max(cw, ch) : 1;
    // Much smaller: halved first, or the finest lines would sparkle.
    while (k < .6f) { half = [](const Nv21& a) { Nv21 o((a.w / 4) * 2, (a.h / 4) * 2); parallel(o.h, [&](int p, int q) { for (int y = p; y < q; y++) { const uint8_t *u = a.y(2 * y), *v = a.y(2 * y + 1); uint8_t* t = o.y(y); for (int x = 0; x < o.w; x++) t[x] = (u[2 * x] + u[2 * x + 1] + v[2 * x] + v[2 * x + 1] + 2) / 4; } }); parallel(o.h / 2, [&](int p, int q) { for (int y = p; y < q; y++) { const uint8_t *u = a.vu(2 * y), *v = a.vu(std::min(a.h / 2 - 1, 2 * y + 1)); uint8_t* t = o.vu(y); for (int x = 0; x < o.w / 2; x++) for (int c = 0; c < 2; c++) t[2 * x + c] = (u[4 * x + c] + u[4 * x + 2 + c] + v[4 * x + c] + v[4 * x + 2 + c] + 2) / 4; } }); return o; }(*in); in = &half; cw /= 2; ch /= 2; k *= 2; }
    const Nv21& s = *in; int ow = std::max(16, (int)(cw * k) / 4 * 4), oh = std::max(16, (int)(ch * k) / 4 * 4); Nv21 o(ow, oh); float x0 = (s.w - cw) / 2, y0 = (s.h - ch) / 2;
    auto cub = [](float t, float* c) { c[0] = t * (-.5f + t * (1 - .5f * t)); c[1] = 1 + t * t * (-2.5f + 1.5f * t); c[2] = t * (.5f + t * (2 - 1.5f * t)); c[3] = t * t * (-.5f + .5f * t); };
    auto plane = [&](const uint8_t* p, int pw, int ph, int stride, int step, uint8_t* q, int qw, int qh, int qs, float ox, float oy, float r) {
        parallel(qh, [&](int a, int b) { for (int y = a; y < b; y++) { float Y = oy + (y + .5f) * r - .5f; int iy = (int)std::floor(Y); float cy[4]; cub(Y - iy, cy); for (int x = 0; x < qw; x++) { float X = ox + (x + .5f) * r - .5f; int ix = (int)std::floor(X); float cx[4]; cub(X - ix, cx); float v = 0; for (int j = 0; j < 4; j++) { const uint8_t* l = p + (size_t)std::clamp(iy - 1 + j, 0, ph - 1) * stride; float u = 0; for (int i = 0; i < 4; i++) u += cx[i] * l[std::clamp(ix - 1 + i, 0, pw - 1) * step]; v += cy[j] * u; } q[(size_t)y * qs + x * step] = u8(v); } } });
    };
    float r = cw / ow; plane(s.y(0), s.w, s.h, s.w, 1, o.y(0), ow, oh, ow, x0, y0, r); for (int c = 0; c < 2; c++) plane(s.vu(0) + c, s.w / 2, s.h / 2, s.w, 2, o.vu(0) + c, ow / 2, oh / 2, ow, x0 / 2, y0 / 2, r); return o;
}

/**
 * Gives a developed photo the light and the colours the phone's own circuits gave to the same scene in the viewfinder.
 * seen: a small picture of it, same field. tone, colour: 0 keeps the photo as it is, 1 follows entirely.
 */
inline void follow(Nv21& o, const Nv21& seen, float tone, float colour) {
    // Light: the same share of dark, middle and bright points.
    auto levels = [](const Nv21& s, float* c) { std::vector<long> h(256, 0); int k = std::max(1, s.h / 400); for (int y = 0; y < s.h; y += k) for (int x = 0; x < s.w; x += k) h[s.y(y)[x]]++; double t = 0, n = 0; for (long v : h) n += v; for (int i = 0; i < 256; i++) { t += h[i]; c[i] = (float)((t - h[i] * .5) / n); } };
    float a[256], b[256], T[256]; levels(o, a); levels(seen, b); for (int i = 0, j = 0; i < 256; i++) { while (j < 255 && b[j] < a[i]) j++; float lo = j ? b[j - 1] : 0, f = j && b[j] > lo ? (a[i] - lo) / (b[j] - lo) : 1; T[i] = j ? j - 1 + std::clamp(f, 0.f, 1.f) : 0; }
    int lo = 0, hi = 255; while (lo < 200 && a[lo] < .006f) lo++; while (hi > lo + 8 && a[hi] > .994f) hi--; for (int i = 0; i < lo; i++) T[i] = T[lo] * i / lo; for (int i = hi + 1; i < 256; i++) T[i] = T[hi] + (255 - T[hi]) * (i - hi) / (256.f - hi);
    // A gentle curve, never a jump: steps in it would show in a sky.
    float u[256]; for (int i = 0; i < 256; i++) { float m = 0, n = 0; for (int k = -14; k <= 14; k++) { int z = i + k; float w = 15 - std::abs(k), v = z < 0 ? T[0] + z : z > 255 ? T[255] + (z - 255) : T[z]; m += v * w; n += w; } u[i] = m / n; }
    float lut[256]; float last = 0; for (int i = 0; i < 256; i++) { float v = i + (u[i] - i) * tone; v = std::clamp(v, i * .55f, std::min(255.f, i * 1.9f + 10)); if (i) v = std::clamp(v, last + .25f, last + 2.4f); last = i ? v : std::max(0.f, v); lut[i] = std::min(255.f, last); }
    // Colour: the turn and the stretch that bring one to the other, over squares large enough for a hand that moved.
    const int GX = 32, GY = 24; double N[3][3] = {}, R[2][3] = {}; int n = 0;
    auto cell = [&](const Nv21& s, int gx, int gy, float* c) { int x0 = gx * s.w / GX, x1 = (gx + 1) * s.w / GX, y0 = gy * s.h / GY, y1 = (gy + 1) * s.h / GY, k = std::max(2, (x1 - x0) / 16) & ~1; float v = 0, w = 0, l = 0; int m = 0; for (int y = y0; y < y1; y += k) for (int x = x0 & ~1; x < x1; x += k) { const uint8_t* q = s.vu(std::min(y / 2, s.h / 2 - 1)) + (x & ~1); v += q[0]; w += q[1]; l += s.y(y)[x]; m++; } c[0] = v / m - 128; c[1] = w / m - 128; c[2] = l / m; };
    for (int gy = 0; gy < GY; gy++) for (int gx = 0; gx < GX; gx++) { float p[3], q[3]; cell(o, gx, gy, p); cell(seen, gx, gy, q); if (p[2] < 16 || q[2] < 16 || p[2] > 236 || q[2] > 236 || std::abs(lut[(int)p[2]] - q[2]) > 40) continue; double z[3] = {p[0], p[1], p[2] * .25}; for (int i = 0; i < 3; i++) { for (int j = 0; j < 3; j++) N[i][j] += z[i] * z[j]; R[0][i] += (q[0] - p[0]) * z[i]; R[1][i] += (q[1] - p[1]) * z[i]; } n++; }
    float A[2][3] = {};  // what to add, for so much V, U and light: the last one is a white that differs
    if (n > 60) for (int c = 0; c < 2; c++) { double m[3][4]; for (int i = 0; i < 3; i++) { for (int j = 0; j < 3; j++) m[i][j] = N[i][j] + (i == j ? n * 6. : 0); m[i][3] = R[c][i]; } for (int i = 0; i < 3; i++) { double d = m[i][i]; for (int j = i; j < 4; j++) m[i][j] /= d; for (int k = 0; k < 3; k++) if (k != i) { double f = m[k][i]; for (int j = i; j < 4; j++) m[k][j] -= f * m[i][j]; } } for (int i = 0; i < 3; i++) A[c][i] = std::clamp((float)m[i][3] * colour, i == 2 ? -.5f : -.55f, i == 2 ? .5f : .8f); }
    parallel(o.h, [&](int p, int q) { for (int y = p; y < q; y++) { uint8_t* t = o.y(y); static const float D[4] = {.1f, .6f, .85f, .35f}; for (int x = 0; x < o.w; x++) { float v = lut[t[x]] + D[(y & 1) * 2 + (x & 1)] - .475f; t[x] = u8(v); } } }, 64);
    parallel(o.h / 2, [&](int p, int q) { for (int y = p; y < q; y++) { uint8_t* t = o.vu(y); for (int x = 0; x < o.w; x += 2) { float v = t[x] - 128.f, w = t[x + 1] - 128.f, l = (o.y(2 * y)[x] + o.y(2 * y + 1)[x + 1]) * .125f, k = std::min(1.f, (255 - l * 4) / 40); t[x] = u8(128 + v + (A[0][0] * v + A[0][1] * w + A[0][2] * l) * k); t[x + 1] = u8(128 + w + (A[1][0] * v + A[1][1] * w + A[1][2] * l) * k); } } }, 64);
}

} // namespace lab
