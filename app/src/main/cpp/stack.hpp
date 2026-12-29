// SPDX-License-Identifier: GPL-3.0-or-later
// Several frames into one better photo: aligned square by square, averaged where they agree, then toned.
#pragma once
#include "base.hpp"

namespace lab {

enum class Mix { MERGE = 0, MEAN = 1, LIGHTEN = 2 };

struct Tone {
    float gain = 1.f;      // light added everywhere, 2 = one stop
    float shadows = 0.f;   // 0..1, opens the dark parts, by area
    float highlights = 0.f;// 0..1, calms the bright parts
    float sharpen = 0.f;   // 0..1
    float colour = 1.f;    // 1 = as it was
    float chroma = 0;      // cleaning of colour noise, 1 usual
    float clean = 0;       // cleaning of the grain, 1 usual
    float contrast = 0;    // 0..1
    float relief = 0;      // 0..1, contrast inside each area
};

constexpr int TILE = 64;
inline uint32_t sad(const uint8_t* a, int as, const uint8_t* b, int bs, int w, int h, int skip) {
        uint32_t s = 0;
        for (int y = 0; y < h; y += skip) { const uint8_t *p = a + (size_t)y * as, *q = b + (size_t)y * bs; uint32_t t = 0; for (int x = 0; x < w; x++) t += (uint32_t)std::abs((int)p[x] - q[x]); s += t; }
        return s;
    }

struct Shift { float x, y; };

    // Where each square of the reference went in the other frame.
inline std::vector<Shift> field(const uint8_t* ref, const Gray& r2, const Gray& r4, const uint8_t* f, const Gray& f2, const Gray& f4, int w, int h, int& gw, int& gh) {
        // The whole picture first, very small.
        int R = std::min({14, r4.w / 4, r4.h / 4}); int bx = 0, by = 0; double best = 1e30;
        for (int dy = -R; dy <= R; dy++) for (int dx = -R; dx <= R; dx++) {
            int x0 = std::max(0, -dx), x1 = std::min(r4.w, r4.w - dx), y0 = std::max(0, -dy), y1 = std::min(r4.h, r4.h - dy);
            uint32_t s = sad(r4.row(y0) + x0, r4.w, f4.row(y0 + dy) + x0 + dx, f4.w, x1 - x0, y1 - y0, 1);
            double v = (double)s / ((x1 - x0) * (y1 - y0)) + 0.01 * std::hypot(dx, dy);
            if (v < best) { best = v; bx = dx; by = dy; }
        }
        gw = w / TILE; gh = h / TILE;
        std::vector<Shift> out((size_t)gw * gh);
        parallel(gh, [&](int a, int b) {
            for (int ty = a; ty < b; ty++) for (int tx = 0; tx < gw; tx++) {
                // Quarter size, a window twice as large as the square.
                const int S = 32; int cx = std::clamp(tx * 16 + 8 - S / 2, 0, r2.w - S), cy = std::clamp(ty * 16 + 8 - S / 2, 0, r2.h - S);
                int mx = bx * 4, my = by * 4; double bv = 1e30; int gx = mx, gy = my;
                for (int dy = my - 6; dy <= my + 6; dy++) for (int dx = mx - 6; dx <= mx + 6; dx++) {
                    if (cx + dx < 0 || cy + dy < 0 || cx + dx + S > f2.w || cy + dy + S > f2.h) continue;
                    // Going far from the rest must be worth it: a plain wall matches anything.
                    double v = sad(r2.row(cy) + cx, r2.w, f2.row(cy + dy) + cx + dx, f2.w, S, S, 2) + 60.0 * std::hypot(dx - mx, dy - my);
                    if (v < bv) { bv = v; gx = dx; gy = dy; }
                }
                // Full size, to the pixel.
                int px = std::clamp(tx * TILE, 0, w - TILE), py = std::clamp(ty * TILE, 0, h - TILE); int fx = gx * 4, fy = gy * 4; bv = 1e30; int ox = fx, oy = fy;
                for (int dy = fy - 3; dy <= fy + 3; dy++) for (int dx = fx - 3; dx <= fx + 3; dx++) {
                    if (px + dx < 0 || py + dy < 0 || px + dx + TILE > w || py + dy + TILE > h) continue;
                    double v = sad(ref + (size_t)py * w + px, w, f + (size_t)(py + dy) * w + px + dx, w, TILE, TILE, 2) + 24.0 * std::hypot(dx - fx, dy - fy);
                    if (v < bv) { bv = v; ox = dx; oy = dy; }
                }
                out[(size_t)ty * gw + tx] = {(float)ox, (float)oy};
            }
        }, 1);
        return out;
    }


// To a fraction of a point: where the light changes, how much must the square still move? (Lucas and Kanade)
inline void subpixel(const uint8_t* ref, const uint8_t* f, int w, int h, std::vector<Shift>& fld, int gw, int gh) {
    parallel(gh, [&](int a, int b) { for (int ty = a; ty < b; ty++) for (int tx = 0; tx < gw; tx++) {
        Shift& s = fld[(size_t)ty * gw + tx]; const Shift was = s; int px = std::clamp(tx * TILE - 8, 1, w - TILE - 18), py = std::clamp(ty * TILE - 8, 1, h - TILE - 18); if (px < 1 || py < 1) continue;
        for (int turn = 0; turn < 3; turn++) {
            double xx = 0, xy = 0, yy = 0, ex = 0, ey = 0; int ix = (int)std::floor(s.x), iy = (int)std::floor(s.y); float fx = s.x - ix, fy = s.y - iy;
            if (px + ix < 0 || py + iy < 0 || px + ix + TILE + 18 > w || py + iy + TILE + 18 > h) break;
            for (int y = 0; y < TILE + 16; y += 2) { const uint8_t *r = ref + (size_t)(py + y) * w + px, *u = f + (size_t)(py + y + iy) * w + px + ix, *v = u + w; for (int x = 0; x < TILE + 16; x++) { float gx = (r[x + 1] - r[x - 1]) * .5f, gy = (r[x + w] - r[x - w]) * .5f, e = (u[x] * (1 - fx) + u[x + 1] * fx) * (1 - fy) + (v[x] * (1 - fx) + v[x + 1] * fx) * fy - r[x]; if (std::abs(e) > 40) continue; xx += gx * gx; xy += gx * gy; yy += gy * gy; ex += gx * e; ey += gy * e; } }
            double n = (TILE + 16) * (TILE + 16) / 2, k = 4 * n; xx += k; yy += k; double d = xx * yy - xy * xy; if (d < 1) break; // k: a plain wall does not move
            float mx = (float)(-(yy * ex - xy * ey) / d), my = (float)(-(xx * ey - xy * ex) / d); s.x += std::clamp(mx, -1.f, 1.f); s.y += std::clamp(my, -1.f, 1.f); if (std::abs(mx) + std::abs(my) < .02f) break;
        }
        if (std::abs(s.x - was.x) > 1.6f || std::abs(s.y - was.y) > 1.6f) s = was;
    } }, 1);
}

// Wavelets "with holes": splits the picture in details of growing size, forgets those too weak to be anything but noise.
// The noise is measured on the picture itself, and apart for the dark and for the light, since a sensor is noisier in one than in the other.
inline void calm(std::vector<float>& p, int w, int h, float amount, int levels, const std::vector<float>* light = nullptr) {
    if (amount <= 0) return;
    const int BINS = 12; size_t n = p.size(); std::vector<float> cur(p), next(n), tmp(n), out(n, 0.f);
    for (int l = 0; l < levels; l++) {
        int d = 1 << l; auto X = [&](int x) { return x < 0 ? -x : x >= w ? 2 * w - 2 - x : x; }; auto Yy = [&](int y) { return y < 0 ? -y : y >= h ? 2 * h - 2 - y : y; };
        if (2 * d >= w || 2 * d >= h) break;
        parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) { const float* s = &cur[(size_t)y * w]; float* t = &tmp[(size_t)y * w]; int x = 0; for (; x < 2 * d; x++) t[x] = .375f * s[x] + .25f * (s[X(x - d)] + s[X(x + d)]) + .0625f * (s[X(x - 2 * d)] + s[X(x + 2 * d)]); for (; x < w - 2 * d; x++) t[x] = .375f * s[x] + .25f * (s[x - d] + s[x + d]) + .0625f * (s[x - 2 * d] + s[x + 2 * d]); for (; x < w; x++) t[x] = .375f * s[x] + .25f * (s[X(x - d)] + s[X(x + d)]) + .0625f * (s[X(x - 2 * d)] + s[X(x + 2 * d)]); } });
        parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) { const float *c = &tmp[(size_t)y * w], *u = &tmp[(size_t)Yy(y - d) * w], *v = &tmp[(size_t)Yy(y + d) * w], *uu = &tmp[(size_t)Yy(y - 2 * d) * w], *vv = &tmp[(size_t)Yy(y + 2 * d) * w]; float* t = &next[(size_t)y * w]; for (int x = 0; x < w; x++) t[x] = .375f * c[x] + .25f * (u[x] + v[x]) + .0625f * (uu[x] + vv[x]); } });
        const std::vector<float>& by = light ? *light : next; auto bin = [&](size_t i) { return std::clamp(by[i] * (BINS / 256.f) - .5f, 0.f, BINS - 1.001f); };
        // Most of a picture is plain: the lower half of its details is the noise.
        std::vector<std::vector<float>> m(BINS); size_t step = std::max<size_t>(1, n / 150000) | 1; for (size_t i = 0; i < n; i += step) m[(int)(bin(i) + .5f)].push_back(std::abs(cur[i] - next[i]));
        float t[BINS]; float all = 0; double some = 0, total = 0; for (auto& q : m) total += q.size(); for (int k = 0; k < BINS; k++) { if (m[k].size() < 200) { t[k] = -1; continue; } auto q = m[k].begin() + m[k].size() * 2 / 5; std::nth_element(m[k].begin(), q, m[k].end()); t[k] = *q / .524f; all += t[k] * m[k].size(); some += m[k].size(); }
        all = some ? (float)(all / some) : 0;
        // A level of light found only on edges tells about the edges, not about the noise.
        for (int k = 0; k < BINS; k++) if (t[k] > all) t[k] = all + (t[k] - all) * std::clamp((float)(m[k].size() / total) * 14 - .6f, 0.f, 1.f);
        for (int k = 0; k < BINS; k++) if (t[k] < 0) { int lo = k, hi = k; while (lo >= 0 && t[lo] < 0) lo--; while (hi < BINS && t[hi] < 0) hi++; t[k] = -2 - (lo >= 0 ? t[lo] : hi < BINS ? t[hi] : all); } for (float& v : t) if (v < 0) v = -2 - v;
        for (float& v : t) v *= amount * (l == 0 ? 2.9f : l == 1 ? 1.9f : 1.2f);
        // A detail is judged with its neighbours: a line survives, a lone speck does not.
        parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < w; x++) {
            size_t i = (size_t)y * w + x; float e = cur[i] - next[i], q = 0; for (int j = -1; j <= 1; j++) { size_t r = (size_t)Yy(y + j * d) * w; for (int k = -1; k <= 1; k++) { size_t z = r + X(x + k * d); float g = cur[z] - next[z]; q += g * g; } }
            float bb = bin(i); int k = (int)bb; float T = t[k] + (t[k + 1] - t[k]) * (bb - k); T *= T * .62f; q /= 9; out[i] += e * (q <= T ? .10f * q / (T + 1e-9f) : std::max(.10f, (q - T) / (q + 1e-9f)));
        } });
        std::swap(cur, next);
    }
    for (size_t i = 0; i < n; i++) p[i] = out[i] + cur[i];
}

// A point brighter or darker than everything around it is an accident of the sensor.
inline void lone(std::vector<float>& p, int w, int h) {
    std::vector<float> o(p); parallel(h - 2, [&](int a, int b) { for (int y = a + 1; y < b + 1; y++) for (int x = 1; x < w - 1; x++) { const float* c = &p[(size_t)y * w + x]; float n[8] = {c[-w - 1], c[-w], c[-w + 1], c[-1], c[1], c[w - 1], c[w], c[w + 1]}, lo = 1e9f, lo2 = 1e9f, hi = -1e9f, hi2 = -1e9f; for (float v : n) { if (v < lo) { lo2 = lo; lo = v; } else if (v < lo2) lo2 = v; if (v > hi) { hi2 = hi; hi = v; } else if (v > hi2) hi2 = v; } float m = (hi2 - lo2) * .5f + 2; o[(size_t)y * w + x] = std::clamp(*c, lo2 - m, hi2 + m); } }); p.swap(o);
}

// Light, contrast and sharpness, by area. Y is 0..255 and may go beyond; C holds V and U around zero, at half size.
inline Nv21 render(std::vector<float>& Y, std::vector<float>& C, int w, int h, const Tone& t) {
    Nv21 o(w, h); size_t py = (size_t)w * h;
        calm(Y, w, h, t.clean, 3);
        if (t.chroma > 0) { std::vector<float> p(py / 4), half(py / 4); parallel(h / 2, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < w / 2; x++) half[(size_t)y * (w / 2) + x] = (Y[(size_t)(2 * y) * w + 2 * x] + Y[(size_t)(2 * y + 1) * w + 2 * x + 1]) * .5f; }); for (int k = 0; k < 2; k++) { for (size_t i = 0; i < p.size(); i++) p[i] = C[2 * i + k]; calm(p, w / 2, h / 2, t.chroma * 1.25f, 5, &half); for (size_t i = 0; i < p.size(); i++) C[2 * i + k] = p[i]; } }
        // The light of each area, following its edges so that no halo shows.
        const int K = 16; int lw = std::max(1, w / K), lh = std::max(1, h / K); std::vector<float> base((size_t)lw * lh);
        parallel(lh, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < lw; x++) { float s = 0; for (int j = 0; j < K; j += 2) for (int i = 0; i < K; i += 2) s += Y[(size_t)(y * K + j) * w + x * K + i]; base[(size_t)y * lw + x] = s / (K * K / 4) / 255.f; } });
        float g = std::pow(std::max(.01f, t.gain), 1 / 2.2f);
        // Fast guided filter: solved small, applied to every point, so that a window frame stays a clean line.
        std::vector<float> fa, fb; guidedLine(base, base, lw, lh, std::max(2, lw / 24), 0.004f, fa, fb);
        float lut[1025];
        for (int i = 0; i <= 1024; i++) {
            float v = i / 1024.f, x = std::clamp(v * g, 0.004f, 1.6f), e = 1.f - 0.62f * t.shadows * (1 - std::min(x, 1.f)) * (1 - std::min(x, 1.f)), m = std::pow(x, e);
            m = std::min(m, x + 0.30f);                                     // black stays dark
            if (m > .6f) m = .6f + (m - .6f) * (1 - .55f * t.highlights);
            if (t.contrast > 0 && m < 1) m = std::max(0.f, m - t.contrast * .16f * std::sin(6.2832f * m) * (m < .5f ? 1.f : .8f));
            lut[i] = g * m / x;
        }
        auto lift = [&](float luma, float x, float y) { float v = sample(fa, lw, lh, x / K - .5f, y / K - .5f) * luma / 255.f + sample(fb, lw, lh, x / K - .5f, y / K - .5f); return lut[(int)(std::clamp(v, 0.f, 1.f) * 1024)]; };
        parallel(h, [&](int a, int b) {
            for (int y = a; y < b; y++) for (int x = 0; x < w; x++) {
                size_t i = (size_t)y * w + x; float v = Y[i];
                if (t.sharpen > 0 && x > 0 && y > 0 && x < w - 1 && y < h - 1) { float m = (Y[i - 1] + Y[i + 1] + Y[i - w] + Y[i + w]) * .25f, d = v - m; v += std::clamp(d * t.sharpen * 2.2f / (1 + std::abs(d) / 7), -11.f, 11.f); /* fine textures more than edges that are already sharp */ }
                { float X = (x + .5f) / K - .5f, Q = (y + .5f) / K - .5f, under = sample(fa, lw, lh, X, Q) * Y[i] + sample(fb, lw, lh, X, Q) * 255.f, k = lut[(int)(std::clamp(under / 255.f, 0.f, 1.f) * 1024)]; v = v * k + (Y[i] - under) * k * t.relief; }
                if (v > 218) v = 255 - 37 * std::exp(-(v - 218) / 37);       // a soft shoulder instead of a burnt edge
                static const float D[16] = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};
                v += (D[(y & 3) * 4 + (x & 3)] / 16.f - .47f);              // hides the steps of eight bits
                o.d[i] = u8(v);
            }
        });
        parallel(h / 2, [&](int a, int b) {
            for (int y = a; y < b; y++) for (int x = 0; x < w / 2; x++) {
                float k = t.colour * std::pow(lift(Y[(size_t)(2 * y) * w + 2 * x], 2 * x + 1.f, 2 * y + 1.f), .85f);
                size_t i = (size_t)y * w + 2 * x; o.d[py + i] = u8(128 + C[i] * k); o.d[py + i + 1] = u8(128 + C[i + 1] * k);
            }
        });
        return o;
}

class Stack {
    const int w, h; const Mix mix;
    std::vector<uint32_t> ay, ac;      // sums, luma and chroma
    std::vector<uint16_t> wy, wc;      // weights
    std::vector<uint8_t> top;          // LIGHTEN
    Nv21 ref; Gray r2, r4; int n = 0;
    float kept_ = 0;
    static constexpr int B = 8, FULL = 16;

public:
    Stack(int w_, int h_, Mix m) : w(w_), h(h_), mix(m) {}
    int count() const { return n; }
    // Share of the frames after the first that could be used, 0..1.
    float kept() const { return n > 1 ? kept_ / (n - 1) : 1.f; }

    void add(const Nv21& f) {
        size_t py = (size_t)w * h, pc = py / 2;
        if (mix == Mix::LIGHTEN) {
            if (!n) { top = f.d; n = 1; return; }
            // The brightest light wins, and brings its colour with it.
            parallel(h / 2, [&](int a, int b) { for (int r = a; r < b; r++) for (int c = 0; c < w; c += 2) {
                uint8_t* t[2] = {&top[(size_t)(2 * r) * w + c], &top[(size_t)(2 * r + 1) * w + c]}; const uint8_t* s[2] = {f.y(2 * r) + c, f.y(2 * r + 1) + c};
                int st = t[0][0] + t[0][1] + t[1][0] + t[1][1], ss = s[0][0] + s[0][1] + s[1][0] + s[1][1];
                if (ss > st) { uint8_t* tc = &top[py + (size_t)r * w + c]; tc[0] = f.vu(r)[c]; tc[1] = f.vu(r)[c + 1]; }
                for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) t[j][i] = std::max(t[j][i], s[j][i]);
            } });
            n++; return;
        }
        if (!n) {
            ay.resize(py); ac.resize(pc); wy.assign(py, FULL); wc.assign(pc / 2, FULL);
            for (size_t i = 0; i < py; i++) ay[i] = f.d[i] * FULL;
            for (size_t i = 0; i < pc; i++) ac[i] = f.d[py + i] * FULL;
            if (mix == Mix::MERGE) { ref = f; r2 = shrink(ref.d.data(), w, h, w, 4); r4 = shrink(r2.d.data(), r2.w, r2.h, r2.w, 4); }
            n = 1; return;
        }
        if (mix == Mix::MEAN) {
            if (n >= 4000) return; // the weights would overflow
            parallel(h, [&](int a, int b) { for (size_t i = (size_t)a * w; i < (size_t)b * w; i++) { ay[i] += f.d[i] * FULL; wy[i] += FULL; } }, 64);
            parallel(h / 2, [&](int a, int b) { for (size_t i = (size_t)a * w; i < (size_t)b * w; i++) ac[i] += f.d[py + i] * FULL; for (size_t i = (size_t)a * w / 2; i < (size_t)b * w / 2; i++) wc[i] += FULL; }, 64);
            n++; return;
        }
        Gray f2 = shrink(f.d.data(), w, h, w, 4), f4 = shrink(f2.d.data(), f2.w, f2.h, f2.w, 4);
        int gw, gh; auto fld = field(ref.d.data(), r2, r4, f.d.data(), f2, f4, w, h, gw, gh);
        int bw = w / B, bh = h / B;
        struct Cell { int16_t dx, dy; float mean, bias; };
        std::vector<Cell> cell((size_t)bw * bh);
        parallel(bh, [&](int a, int b) {
            for (int y = a; y < b; y++) for (int x = 0; x < bw; x++) {
                float gx = (x * B + B / 2) / (float)TILE - .5f, gy = (y * B + B / 2) / (float)TILE - .5f;
                gx = std::clamp(gx, 0.f, gw - 1.f); gy = std::clamp(gy, 0.f, gh - 1.f);
                int x0 = std::min((int)gx, gw - 1), y0 = std::min((int)gy, gh - 1), x1 = std::min(x0 + 1, gw - 1), y1 = std::min(y0 + 1, gh - 1); float fx = gx - x0, fy = gy - y0;
                const Shift &p = fld[(size_t)y0 * gw + x0], &q = fld[(size_t)y0 * gw + x1], &r = fld[(size_t)y1 * gw + x0], &s = fld[(size_t)y1 * gw + x1];
                int dx = (int)std::lround((p.x * (1 - fx) + q.x * fx) * (1 - fy) + (r.x * (1 - fx) + s.x * fx) * fy);
                int dy = (int)std::lround((p.y * (1 - fx) + q.y * fx) * (1 - fy) + (r.y * (1 - fx) + s.y * fx) * fy);
                Cell& c = cell[(size_t)y * bw + x]; c.dx = (int16_t)dx; c.dy = (int16_t)dy;
                int X = x * B, Y = y * B;
                if (X + dx < 0 || Y + dy < 0 || X + dx + B > w || Y + dy + B > h) { c.mean = c.bias = 1e6f; continue; }
                int s1 = 0, s2 = 0;
                for (int j = 0; j < B; j++) { const uint8_t *u = ref.y(Y + j) + X, *v = f.y(Y + j + dy) + X + dx; for (int i = 0; i < B; i++) { int e = v[i] - u[i]; s1 += e; s2 += std::abs(e); } }
                c.mean = s2 / float(B * B); c.bias = std::abs(s1) / float(B * B);
            }
        });
        // What most of the picture differs by is noise; what differs by much more has moved.
        auto median = [&](float Cell::*m) { std::vector<float> v; v.reserve(cell.size() / 4); for (size_t i = 0; i < cell.size(); i += 4) if (cell[i].*m < 1e5f) v.push_back(cell[i].*m); if (v.empty()) return 1.f; std::nth_element(v.begin(), v.begin() + v.size() / 2, v.end()); return v[v.size() / 2]; };
        float nm = std::max(0.8f, median(&Cell::mean)), nb = std::max(0.5f, median(&Cell::bias));
        std::vector<float> wt(cell.size());
        for (size_t i = 0; i < cell.size(); i++) wt[i] = std::min(std::clamp(1.f - (cell[i].mean - 1.8f * nm) / (1.6f * nm), 0.f, 1.f), std::clamp(1.f - (cell[i].bias - 4.f * nb) / (4.f * nb), 0.f, 1.f));
        // A square beside a moving one is suspect too.
        std::vector<float> wm(wt); for (int y = 0; y < bh; y++) for (int x = 0; x < bw; x++) { float m = wt[(size_t)y * bw + x]; for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) { int X = x + i, Y = y + j; if (X >= 0 && Y >= 0 && X < bw && Y < bh) m = std::min(m, wt[(size_t)Y * bw + X] + .35f); } wm[(size_t)y * bw + x] = m; }
        double k = 0; for (float v : wm) k += v; kept_ += (float)(k / wm.size());
        parallel(bh, [&](int a, int b) {
            for (int y = a; y < b; y++) for (int x = 0; x < bw; x++) {
                const Cell& c = cell[(size_t)y * bw + x]; if (c.mean > 1e5f) continue;
                int X = x * B, Y = y * B; bool some = false; int W[B][B];
                for (int j = 0; j < B; j++) for (int i = 0; i < B; i++) { W[j][i] = (int)(FULL * sample(wm, bw, bh, x + (i - 3.5f) / B, y + (j - 3.5f) / B) + .5f); some |= W[j][i] > 0; }
                if (!some) continue;
                for (int j = 0; j < B; j++) { const uint8_t* s = f.y(Y + j + c.dy) + X + c.dx; uint32_t* t = &ay[(size_t)(Y + j) * w + X]; uint16_t* q = &wy[(size_t)(Y + j) * w + X]; for (int i = 0; i < B; i++) { t[i] += s[i] * W[j][i]; q[i] += W[j][i]; } }
                int cdx = (c.dx >= 0 ? c.dx + 1 : c.dx - 1) / 2, cdy = (c.dy >= 0 ? c.dy + 1 : c.dy - 1) / 2;
                int CX = X / 2 + cdx, CY = Y / 2 + cdy; if (CX < 0 || CY < 0 || CX + B / 2 > w / 2 || CY + B / 2 > h / 2) continue;
                for (int j = 0; j < B / 2; j++) { const uint8_t* s = f.vu(CY + j) + CX * 2; uint32_t* t = &ac[(size_t)(Y / 2 + j) * w + X]; uint16_t* q = &wc[(size_t)(Y / 2 + j) * (w / 2) + X / 2]; for (int i = 0; i < B / 2; i++) { int g = W[2 * j][2 * i]; t[2 * i] += s[2 * i] * g; t[2 * i + 1] += s[2 * i + 1] * g; q[i] += g; } }
            }
        }, 4);
        n++;
    }

    Nv21 finish(const Tone& t) const {
        size_t py = (size_t)w * h;
        std::vector<float> Y(py); std::vector<float> C(py / 2);
        if (mix == Mix::LIGHTEN) { for (size_t i = 0; i < py; i++) Y[i] = top[i]; for (size_t i = 0; i < py / 2; i++) C[i] = top[py + i] - 128.f; }
        else {
            parallel(h, [&](int a, int b) { for (size_t i = (size_t)a * w; i < (size_t)b * w; i++) Y[i] = (float)ay[i] / wy[i]; }, 64);
            parallel(h / 2, [&](int a, int b) { for (size_t i = (size_t)a * w; i < (size_t)b * w; i++) C[i] = (float)ac[i] / wc[i / 2] - 128.f; }, 64);
        }
        return render(Y, C, w, h, t);
    }
};

// How sharp a frame is: compares frames of the same scene, nothing else.
inline float sharpness(const uint8_t* y, int w, int h, int stride) {
    Gray g = shrink(y, w, h, stride, w > 2000 ? 4 : 2); double s = 0; long n = 0;
    for (int r = g.h / 6 + 1; r < g.h * 5 / 6 - 1; r += 2) { const uint8_t *p = g.row(r), *u = g.row(r - 1), *d = g.row(r + 1); for (int x = g.w / 6 + 1; x < g.w * 5 / 6 - 1; x += 2) { int l = 4 * p[x] - p[x - 1] - p[x + 1] - u[x] - d[x]; s += l * l; n++; } }
    return n ? (float)(s / n) : 0.f;
}

} // namespace lab
