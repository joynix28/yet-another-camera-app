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
    int chroma = 0;        // radius of the cleaning of colour noise
};

class Stack {
    const int w, h; const Mix mix;
    std::vector<uint32_t> ay, ac;      // sums, luma and chroma
    std::vector<uint16_t> wy, wc;      // weights
    std::vector<uint8_t> top;          // LIGHTEN
    Nv21 ref; Gray r2, r4; int n = 0;
    float kept_ = 0;
    static constexpr int TILE = 64, B = 8, FULL = 16;

    static uint32_t sad(const uint8_t* a, int as, const uint8_t* b, int bs, int w, int h, int skip) {
        uint32_t s = 0;
        for (int y = 0; y < h; y += skip) { const uint8_t *p = a + (size_t)y * as, *q = b + (size_t)y * bs; uint32_t t = 0; for (int x = 0; x < w; x++) t += (uint32_t)std::abs((int)p[x] - q[x]); s += t; }
        return s;
    }

    struct Shift { float x, y; };

    // Where each square of the reference went in the other frame.
    std::vector<Shift> field(const Nv21& f, const Gray& f2, const Gray& f4, int& gw, int& gh) const {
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
                    double v = sad(ref.y(py) + px, w, f.y(py + dy) + px + dx, w, TILE, TILE, 2) + 24.0 * std::hypot(dx - fx, dy - fy);
                    if (v < bv) { bv = v; ox = dx; oy = dy; }
                }
                out[(size_t)ty * gw + tx] = {(float)ox, (float)oy};
            }
        }, 1);
        return out;
    }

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
        int gw, gh; auto fld = field(f, f2, f4, gw, gh);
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
        Nv21 o(w, h); size_t py = (size_t)w * h;
        std::vector<float> Y(py); std::vector<float> C(py / 2);
        if (mix == Mix::LIGHTEN) { for (size_t i = 0; i < py; i++) Y[i] = top[i]; for (size_t i = 0; i < py / 2; i++) C[i] = top[py + i] - 128.f; }
        else {
            parallel(h, [&](int a, int b) { for (size_t i = (size_t)a * w; i < (size_t)b * w; i++) Y[i] = (float)ay[i] / wy[i]; }, 64);
            parallel(h / 2, [&](int a, int b) { for (size_t i = (size_t)a * w; i < (size_t)b * w; i++) C[i] = (float)ac[i] / wc[i / 2] - 128.f; }, 64);
        }
        if (t.chroma > 0) {
            std::vector<float> p(py / 4), q; for (int k = 0; k < 2; k++) { for (size_t i = 0; i < p.size(); i++) p[i] = C[2 * i + k]; box(p, q, w / 2, h / 2, t.chroma); for (size_t i = 0; i < p.size(); i++) C[2 * i + k] = q[i]; }
        }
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
            lut[i] = g * m / x;
        }
        auto lift = [&](float luma, float x, float y) { float v = sample(fa, lw, lh, x / K - .5f, y / K - .5f) * luma / 255.f + sample(fb, lw, lh, x / K - .5f, y / K - .5f); return lut[(int)(std::clamp(v, 0.f, 1.f) * 1024)]; };
        parallel(h, [&](int a, int b) {
            for (int y = a; y < b; y++) for (int x = 0; x < w; x++) {
                size_t i = (size_t)y * w + x; float v = Y[i];
                if (t.sharpen > 0 && x > 0 && y > 0 && x < w - 1 && y < h - 1) { float m = (Y[i - 1] + Y[i + 1] + Y[i - w] + Y[i + w]) * .25f, d = v - m; v += std::clamp(d * t.sharpen * 1.6f, -14.f, 14.f); }
                v *= lift(Y[i], x + .5f, y + .5f);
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
};

// How sharp a frame is: compares frames of the same scene, nothing else.
inline float sharpness(const uint8_t* y, int w, int h, int stride) {
    Gray g = shrink(y, w, h, stride, w > 2000 ? 4 : 2); double s = 0; long n = 0;
    for (int r = g.h / 6 + 1; r < g.h * 5 / 6 - 1; r += 2) { const uint8_t *p = g.row(r), *u = g.row(r - 1), *d = g.row(r + 1); for (int x = g.w / 6 + 1; x < g.w * 5 / 6 - 1; x += 2) { int l = 4 * p[x] - p[x - 1] - p[x + 1] - u[x] - d[x]; s += l * l; n++; } }
    return n ? (float)(s / n) : 0.f;
}

} // namespace lab
