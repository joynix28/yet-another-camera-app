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

class RawStack {
    const int w, h; Sensor s; int n = 0; float boost = 1, kept_ = 0;
    std::vector<float> acc, wt;        // sums, and one weight per square of four
    std::vector<uint8_t> ref; Gray r2, r4;
    static constexpr int B = 8;
    int hw() const { return w / 2; } int hh() const { return h / 2; }

    // Half size, square root: the noise is then nearly the same in the dark and in the light.
    std::vector<uint8_t> eye(const uint16_t* p, int stride) const {
        std::vector<uint8_t> o((size_t)hw() * hh()); float bl = (s.black[0] + s.black[1] + s.black[2] + s.black[3]) / 4, k = boost / (s.white - bl);
        parallel(hh(), [&](int a, int b) { for (int y = a; y < b; y++) { const uint16_t *u = p + (size_t)2 * y * stride, *v = u + stride; uint8_t* t = &o[(size_t)y * hw()]; for (int x = 0; x < hw(); x++) { float m = ((u[2 * x] + u[2 * x + 1] + v[2 * x] + v[2 * x + 1]) * .25f - bl) * k; t[x] = u8(255 * std::sqrt(std::clamp(m, 0.f, 1.f))); } } });
        return o;
    }

public:
    RawStack(int w_, int h_, const Sensor& s_) : w(w_ & ~3), h(h_ & ~3), s(s_) {}
    int count() const { return n; }
    float kept() const { return n > 1 ? kept_ / (n - 1) : 1.f; }
    void sensor(const Sensor& x) { s = x; }

    void add(const uint16_t* p, int stride) { // stride in points
        int W = hw(), H = hh();
        if (!n) {
            double m = 0; long c = 0; float bl = (s.black[0] + s.black[3]) / 2; for (int y = 0; y < h; y += 16) for (int x = 0; x < w; x += 16) { m += p[(size_t)y * stride + x] - bl; c++; }
            boost = (float)std::clamp(.22 * (s.white - bl) / std::max(1.0, m / c), 1.0, 40.0);
            acc.resize((size_t)w * h); wt.assign((size_t)W * H, 1.f);
            parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < w; x++) acc[(size_t)y * w + x] = p[(size_t)y * stride + x]; });
            ref = eye(p, stride); r2 = shrink(ref.data(), W, H, W, 4); r4 = shrink(r2.d.data(), r2.w, r2.h, r2.w, 4); n = 1; return;
        }
        auto f = eye(p, stride); Gray f2 = shrink(f.data(), W, H, W, 4), f4 = shrink(f2.d.data(), f2.w, f2.h, f2.w, 4); int gw, gh; auto fld = field(ref.data(), r2, r4, f.data(), f2, f4, W, H, gw, gh);
        int bw = W / B, bh = H / B; struct Cell { int16_t dx, dy; float mean, bias; }; std::vector<Cell> cell((size_t)bw * bh);
        parallel(bh, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < bw; x++) {
            float gx = std::clamp((x * B + B / 2) / (float)TILE - .5f, 0.f, gw - 1.f), gy = std::clamp((y * B + B / 2) / (float)TILE - .5f, 0.f, gh - 1.f); int x0 = std::min((int)gx, gw - 1), y0 = std::min((int)gy, gh - 1), x1 = std::min(x0 + 1, gw - 1), y1 = std::min(y0 + 1, gh - 1); float fx = gx - x0, fy = gy - y0;
            const Shift &p0 = fld[(size_t)y0 * gw + x0], &q = fld[(size_t)y0 * gw + x1], &r = fld[(size_t)y1 * gw + x0], &t = fld[(size_t)y1 * gw + x1];
            int dx = (int)std::lround((p0.x * (1 - fx) + q.x * fx) * (1 - fy) + (r.x * (1 - fx) + t.x * fx) * fy), dy = (int)std::lround((p0.y * (1 - fx) + q.y * fx) * (1 - fy) + (r.y * (1 - fx) + t.y * fx) * fy);
            Cell& c = cell[(size_t)y * bw + x]; c.dx = (int16_t)dx; c.dy = (int16_t)dy; int X = x * B, Y = y * B; if (X + dx < 0 || Y + dy < 0 || X + dx + B > W || Y + dy + B > H) { c.mean = c.bias = 1e6f; continue; }
            int s1 = 0, s2 = 0; for (int j = 0; j < B; j++) { const uint8_t *u = &ref[(size_t)(Y + j) * W + X], *v = &f[(size_t)(Y + j + dy) * W + X + dx]; for (int i = 0; i < B; i++) { int e = v[i] - u[i]; s1 += e; s2 += std::abs(e); } } c.mean = s2 / float(B * B); c.bias = std::abs(s1) / float(B * B);
        } });
        auto median = [&](float Cell::*m) { std::vector<float> v; for (size_t i = 0; i < cell.size(); i += 4) if (cell[i].*m < 1e5f) v.push_back(cell[i].*m); if (v.empty()) return 1.f; std::nth_element(v.begin(), v.begin() + v.size() / 2, v.end()); return v[v.size() / 2]; };
        float nm = std::max(.8f, median(&Cell::mean)), nb = std::max(.5f, median(&Cell::bias)); std::vector<float> g(cell.size());
        for (size_t i = 0; i < cell.size(); i++) g[i] = std::min(std::clamp(1.f - (cell[i].mean - 1.8f * nm) / (1.6f * nm), 0.f, 1.f), std::clamp(1.f - (cell[i].bias - 4.f * nb) / (4.f * nb), 0.f, 1.f));
        std::vector<float> m(g); for (int y = 0; y < bh; y++) for (int x = 0; x < bw; x++) { float k = g[(size_t)y * bw + x]; for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) { int X = x + i, Y = y + j; if (X >= 0 && Y >= 0 && X < bw && Y < bh) k = std::min(k, g[(size_t)Y * bw + X] + .35f); } m[(size_t)y * bw + x] = k; }
        double k = 0; for (float v : m) k += v; kept_ += (float)(k / m.size());
        parallel(bh, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < bw; x++) {
            const Cell& c = cell[(size_t)y * bw + x]; if (c.mean > 1e5f) continue;
            for (int j = 0; j < B; j++) for (int i = 0; i < B; i++) { float q = sample(m, bw, bh, x + (i - 3.5f) / B, y + (j - 3.5f) / B); if (q <= .01f) continue; int X = x * B + i, Y = y * B + j; wt[(size_t)Y * W + X] += q; for (int e = 0; e < 2; e++) { const uint16_t* v = p + (size_t)(2 * (Y + c.dy) + e) * stride + 2 * (X + c.dx); float* t = &acc[(size_t)(2 * Y + e) * w + 2 * X]; t[0] += v[0] * q; t[1] += v[1] * q; } }
        } }, 4);
        n++;
    }

    // What multiplies the picture so that it is as bright as what was seen in the viewfinder. goal: 0..1, mean of the finished picture.
    float lightFor(float goal) const {
        static const int P[4][4] = {{0, 1, 1, 2}, {1, 0, 2, 1}, {1, 2, 0, 1}, {2, 1, 1, 0}}; const int* cfa = P[s.cfa & 3]; std::vector<float> l;
        for (int y = 0; y + 1 < h; y += 24) for (int x = 0; x + 1 < w; x += 24) { float c[3] = {0, 0, 0}, k = wt[(size_t)(y / 2) * hw() + x / 2]; for (int q = 0; q < 4; q++) { float v = std::clamp((acc[(size_t)(y + q / 2) * w + x + q % 2] / k - s.black[q]) / (s.white - s.black[q]) * s.gain[cfa[q]], 0.f, 1.f); c[cfa[q]] += cfa[q] == 1 ? v / 2 : v; } l.push_back(std::max(0.f, .2126f * (s.ccm[0] * c[0] + s.ccm[1] * c[1] + s.ccm[2] * c[2]) + .7152f * (s.ccm[3] * c[0] + s.ccm[4] * c[1] + s.ccm[5] * c[2]) + .0722f * (s.ccm[6] * c[0] + s.ccm[7] * c[1] + s.ccm[8] * c[2]))); }
        float lo = .5f, hi = 48; for (int i = 0; i < 18; i++) { float m = std::sqrt(lo * hi); double t = 0; for (float v : l) t += std::pow(std::min(1.f, v * m), 1 / 2.2f); (t / l.size() < goal ? lo : hi) = m; } return std::sqrt(lo * hi);
    }

    // light: what multiplies the picture, 1 = as measured
    Nv21 finish(float light, const Tone& tone) {
        // Which colour stands where: 0 red, 1 green, 2 blue
        static const int P[4][4] = {{0, 1, 1, 2}, {1, 0, 2, 1}, {1, 2, 0, 1}, {2, 1, 1, 0}}; const int* cfa = P[s.cfa & 3]; int W = hw();
        std::vector<float> shade; if (s.shade && s.sw > 1) shade.assign(s.shade, s.shade + (size_t)s.sw * s.sh * 4);
        std::vector<float>& v = acc; // turned into light, in place
        parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < w; x++) {
            int q = (y & 1) * 2 + (x & 1), c = cfa[q]; float l = (v[(size_t)y * w + x] / wt[(size_t)(y / 2) * W + x / 2] - s.black[q]) / (s.white - s.black[q]);
            if (!shade.empty()) { float X = (float)x / w * (s.sw - 1), Y = (float)y / h * (s.sh - 1); int x0 = std::min((int)X, s.sw - 2), y0 = std::min((int)Y, s.sh - 2); float fx = X - x0, fy = Y - y0; int k = c == 0 ? 0 : c == 2 ? 3 : (y & 1) ? 2 : 1; auto at = [&](int i, int j) { return shade[((size_t)j * s.sw + i) * 4 + k]; }; l *= (at(x0, y0) * (1 - fx) + at(x0 + 1, y0) * fx) * (1 - fy) + (at(x0, y0 + 1) * (1 - fx) + at(x0 + 1, y0 + 1) * fx) * fy; }
            v[(size_t)y * w + x] = std::clamp(l * s.gain[c], 0.f, 1.f); // burnt stays white, not pink
        } });
        // Green everywhere, along the edges and not across them (Hamilton and Adams).
        std::vector<float> G((size_t)w * h); auto mx = [&](int x) { return x < 0 ? -x : x >= w ? 2 * w - 2 - x : x; }; auto my = [&](int y) { return y < 0 ? -y : y >= h ? 2 * h - 2 - y : y; };
        parallel(h, [&](int a, int b) { for (int y = a; y < b; y++) { const float *c = &v[(size_t)y * w], *u1 = &v[(size_t)my(y - 1) * w], *d1 = &v[(size_t)my(y + 1) * w], *u2 = &v[(size_t)my(y - 2) * w], *d2 = &v[(size_t)my(y + 2) * w]; for (int x = 0; x < w; x++) {
            if (cfa[(y & 1) * 2 + (x & 1)] == 1) { G[(size_t)y * w + x] = c[x]; continue; }
            float l1 = c[mx(x - 1)], r1 = c[mx(x + 1)], l2 = c[mx(x - 2)], r2_ = c[mx(x + 2)], lx = 2 * c[x] - l2 - r2_, ly = 2 * c[x] - u2[x] - d2[x], dx = std::abs(l1 - r1) + std::abs(lx), dy = std::abs(u1[x] - d1[x]) + std::abs(ly);
            float gx = (l1 + r1) * .5f + lx * .25f, gy = (u1[x] + d1[x]) * .5f + ly * .25f, wx = 1 / (dx * dx + 1e-6f), wy = 1 / (dy * dy + 1e-6f), g = (gx * wx + gy * wy) / (wx + wy);
            float lo = std::min({l1, r1, u1[x], d1[x]}), hi = std::max({l1, r1, u1[x], d1[x]}); G[(size_t)y * w + x] = std::clamp(g, lo - (hi - lo) * .25f, hi + (hi - lo) * .25f);
        } } });
        // Red and blue by their difference with green, which changes slowly. Then straight to luma and chroma.
        std::vector<float> Y((size_t)w * h), C((size_t)w * h / 2); const float* M = s.ccm;
        static const auto curve = [] { std::vector<float> t(4097); for (int i = 0; i <= 4096; i++) { float x = i / 1024.f; t[i] = x <= .0031308f ? 12.92f * x : 1.055f * std::pow(x, 1 / 2.4f) - .055f; } return t; }(); // up to four times white
        auto gamma = [&](float x) { x = std::clamp(x, 0.f, 3.99f); if (x < .02f) return x <= .0031308f ? 12.92f * x : 1.055f * std::pow(x, 1 / 2.4f) - .055f; float q = x * 1024; int i = (int)q; return curve[i] + (curve[i + 1] - curve[i]) * (q - i); };
        parallel(h / 2, [&](int a, int b) { for (int yy = a; yy < b; yy++) for (int xx = 0; xx < W; xx++) {
            float cv = 0, cu = 0;
            for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) {
                int x = 2 * xx + i, y = 2 * yy + j, me = cfa[j * 2 + i]; size_t at = (size_t)y * w + x; float g = G[at], rgb[3]; rgb[1] = g;
                auto diff = [&](int X, int Yq) { size_t q = (size_t)my(Yq) * w + mx(X); return v[q] - G[q]; };
                for (int c : {0, 2}) {
                    if (me == c) { rgb[c] = v[at]; continue; }
                    float d; if (me == 1) { bool row = cfa[j * 2 + (i ^ 1)] == c; d = row ? (diff(x - 1, y) + diff(x + 1, y)) * .5f : (diff(x, y - 1) + diff(x, y + 1)) * .5f; }
                    else { float a1 = diff(x - 1, y - 1), a2 = diff(x + 1, y + 1), b1 = diff(x + 1, y - 1), b2 = diff(x - 1, y + 1), ga = std::abs(a1 - a2) + 1e-4f, gb = std::abs(b1 - b2) + 1e-4f; d = ((a1 + a2) * gb + (b1 + b2) * ga) / (2 * (ga + gb)); }
                    rgb[c] = std::max(0.f, g + d);
                }
                float top = std::max({rgb[0], rgb[1], rgb[2]}), burnt = std::clamp((top - .92f) / .08f, 0.f, 1.f); // near the limit the colours are not to be trusted
                float o[3]; for (int c = 0; c < 3; c++) o[c] = M[c * 3] * rgb[0] + M[c * 3 + 1] * rgb[1] + M[c * 3 + 2] * rgb[2]; float lum = std::max(0.f, .2126f * o[0] + .7152f * o[1] + .0722f * o[2]);
                for (float& c : o) c = gamma((c + (lum - c) * burnt * .8f) * light) * 255; float l = .299f * o[0] + .587f * o[1] + .114f * o[2]; Y[at] = l; cv += (o[0] - l) * .713f; cu += (o[2] - l) * .564f;
            }
            size_t q = ((size_t)yy * W + xx) * 2; C[q] = cv * .25f; C[q + 1] = cu * .25f;
        } });
        std::vector<float>().swap(G); return render(Y, C, w, h, tone);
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

// A colour style: a matrix of three rows and four columns, on 0..255, as Android draws it in the viewfinder.
inline void style(Nv21& s, const float* m) {
    parallel(s.h / 2, [&](int a, int b) { for (int r = a; r < b; r++) for (int x = 0; x < s.w; x += 2) {
        uint8_t* c = s.vu(r) + x; float v = c[0] - 128.f, u = c[1] - 128.f, cv = 0, cu = 0;
        for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) { uint8_t& Y = s.y(2 * r + j)[x + i]; float q[3] = {Y + 1.402f * v, Y - .344136f * u - .714136f * v, Y + 1.772f * u}, o[3]; for (int k = 0; k < 3; k++) o[k] = std::clamp(m[k * 4] * q[0] + m[k * 4 + 1] * q[1] + m[k * 4 + 2] * q[2] + m[k * 4 + 3], 0.f, 255.f); float l = .299f * o[0] + .587f * o[1] + .114f * o[2]; Y = u8(l); cv += (o[0] - l) * .713f; cu += (o[2] - l) * .564f; }
        c[0] = u8(128 + cv / 4); c[1] = u8(128 + cu / 4);
    } });
}

} // namespace lab
