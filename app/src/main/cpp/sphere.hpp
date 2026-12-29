// SPDX-License-Identifier: GPL-3.0-or-later
// Photos taken all around, each with the direction the phone looked in, joined into one equirectangular picture.
#pragma once
#include <array>
#include <cfloat>
#include "base.hpp"

namespace lab {

using Mat = std::array<float, 9>; // row major, phone to world: x right, y up, z towards the user; world z is up

inline Mat mul(const Mat& a, const Mat& b) { Mat o{}; for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) for (int k = 0; k < 3; k++) o[r * 3 + c] += a[r * 3 + k] * b[k * 3 + c]; return o; }
inline Mat turn(float x, float y, float z) { // small rotation about the phone's own axes, radians
    float a = std::sqrt(x * x + y * y + z * z); if (a < 1e-9f) return {1, 0, 0, 0, 1, 0, 0, 0, 1};
    x /= a; y /= a; z /= a; float c = std::cos(a), s = std::sin(a), t = 1 - c;
    return {t * x * x + c, t * x * y - s * z, t * x * z + s * y, t * x * y + s * z, t * y * y + c, t * y * z - s * x, t * x * z - s * y, t * y * z + s * x, t * z * z + c};
}

class Sphere {
    struct Shot {
        int w, h; float fx, fy; Mat r;
        std::vector<uint8_t> rgb;
        int lw, lh; std::vector<float> low; // small and soft, 3 channels
        int gw, gh; std::vector<float> gray;
        float cosReach; // no point of the picture is further from its centre than this
        // World direction to place in the picture. False when it is outside.
        bool see(const float* d, float& u, float& v) const { return see(r, d, u, v); }
        bool see(const Mat& m, const float* d, float& u, float& v) const {
            float z = -(m[2] * d[0] + m[5] * d[1] + m[8] * d[2]); if (z < .05f) return false;
            float x = m[0] * d[0] + m[3] * d[1] + m[6] * d[2], y = m[1] * d[0] + m[4] * d[1] + m[7] * d[2];
            u = .5f + fx * x / z; v = .5f - fy * y / z;           // 0..1
            return u >= 0 && u < 1 && v >= 0 && v < 1;
        }
        void look(const Mat& m, float u, float v, float* d) const {
            float x = (u - .5f) / fx, y = -(v - .5f) / fy, z = -1, n = 1 / std::sqrt(x * x + y * y + 1); x *= n; y *= n; z *= n;
            for (int k = 0; k < 3; k++) d[k] = m[k * 3] * x + m[k * 3 + 1] * y + m[k * 3 + 2] * z;
        }
        void ahead(float* d) const { for (int k = 0; k < 3; k++) d[k] = -r[k * 3 + 2]; }
    };
    std::vector<Shot> shots;

    // How unlike its neighbours a picture is when it looks along m. 0 = the same, 2 = the opposite.
    float unlike(const Shot& s, const Mat& m, const std::vector<int>& near) const {
        double worst = 0; int used = 0;
        for (int j : near) {
            const Shot& o = shots[j]; double sa = 0, sb = 0, saa = 0, sbb = 0, sab = 0; int n = 0;
            for (int y = 2; y < s.gh - 2; y += 2) for (int x = 2; x < s.gw - 2; x += 2) {
                float d[3], u, v; s.look(m, (x + .5f) / s.gw, (y + .5f) / s.gh, d);
                if (!o.see(d, u, v)) continue;
                double a = s.gray[(size_t)y * s.gw + x], b = sample(o.gray, o.gw, o.gh, u * o.gw - .5f, v * o.gh - .5f);
                sa += a; sb += b; saa += a * a; sbb += b * b; sab += a * b; n++;
            }
            if (n < 60) continue;
            double va = saa - sa * sa / n, vb = sbb - sb * sb / n; if (va < n * 6. || vb < n * 6.) continue; // plain sky says nothing
            worst += n * (1 - (sab - sa * sb / n) / std::sqrt(va * vb)); used += n;
        }
        return used ? (float)(worst / used) : -1.f;
    }

public:
    int count() const { return (int)shots.size(); }

    // rgb: upright, w by h. fovx, fovy in radians.
    void add(std::vector<uint8_t>&& rgb, int w, int h, float fovx, float fovy, const Mat& r) {
        Shot s; s.w = w; s.h = h; s.fx = .5f / std::tan(fovx / 2); s.fy = .5f / std::tan(fovy / 2); s.r = r; s.rgb = std::move(rgb);
        auto small = [&](int k, int& W, int& H, std::vector<float>& o, bool gray) {
            W = std::max(4, w / k); H = std::max(4, h / k); int c = gray ? 1 : 3; o.assign((size_t)W * H * c, 0);
            parallel(H, [&](int a, int b) { for (int y = a; y < b; y++) for (int x = 0; x < W; x++) { float t[3] = {0, 0, 0}; int n = 0; for (int j = 0; j < k; j += 2) for (int i = 0; i < k; i += 2) { size_t q = ((size_t)std::min(h - 1, y * k + j) * w + std::min(w - 1, x * k + i)) * 3; for (int e = 0; e < 3; e++) t[e] += s.rgb[q + e]; n++; } if (gray) o[(size_t)y * W + x] = (t[0] * .3f + t[1] * .59f + t[2] * .11f) / n; else for (int e = 0; e < 3; e++) o[((size_t)y * W + x) * 3 + e] = t[e] / n; } });
        };
        small(std::max(1, w / 48), s.lw, s.lh, s.low, false);
        small(std::max(1, w / 120), s.gw, s.gh, s.gray, true);
        float tx = .5f / s.fx, ty = .5f / s.fy; s.cosReach = 1 / std::sqrt(1 + tx * tx + ty * ty);
        shots.push_back(std::move(s));
    }

    // The phone knows where it looked to about a degree. The pictures know better.
    // @return how far the pictures were moved, on average, in degrees
    float settle() {
        const float D = 3.14159265f / 180; double moved = 0; int n = 0;
        for (int pass = 0; pass < 2; pass++) for (size_t i = pass ? 0 : 1; i < shots.size(); i++) {
            Shot& s = shots[i]; std::vector<int> near; float a[3], b[3]; s.ahead(a);
            for (size_t j = 0; j < (pass ? shots.size() : i); j++) { if (j == i) continue; shots[j].ahead(b); if (a[0] * b[0] + a[1] * b[1] + a[2] * b[2] > std::cos(2 * std::acos(std::min(s.cosReach, shots[j].cosReach)) * .92f)) near.push_back((int)j); }
            if (near.empty()) continue;
            float off[3] = {0, 0, 0}; Mat start = s.r;
            auto cost = [&](const float* o) { float c = unlike(s, mul(start, turn(o[0] * D, o[1] * D, o[2] * D)), near); return c < 0 ? 9.f : c + .0045f * (o[0] * o[0] + o[1] * o[1] + o[2] * o[2]); };
            float first = cost(off), best = first; if (first >= 9) continue;
            for (float step = pass ? .3f : 1.6f; step > .02f; step *= .55f) for (int again = 0, better = 1; better && again < 8; again++) {
                better = 0; float t[6][3], c[6]; std::vector<std::thread> pool;
                for (int k = 0; k < 6; k++) { std::copy(off, off + 3, t[k]); t[k][k / 2] += k % 2 ? step : -step; pool.emplace_back([&, k] { c[k] = cost(t[k]); }); }
                for (auto& p : pool) p.join();
                int k = (int)(std::min_element(c, c + 6) - c); if (c[k] < best - 1e-5f) { best = c[k]; std::copy(t[k], t[k] + 3, off); better = 1; }
            }
            if (best < first - .002f) { s.r = mul(start, turn(off[0] * D, off[1] * D, off[2] * D)); if (!pass) { moved += std::sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2]); n++; } }
        }
        return n ? (float)(moved / n) : 0.f;
    }

    // out: W by H, four bytes a point (R G B A), stride in bytes. Longitude 0, north, in the middle; the sky on top.
    // @return part of the sphere that was photographed, 0..1
    float render(uint8_t* out, int W, int H, int stride) const {
        const float PI = 3.14159265f; std::vector<float> sy(W), cy(W);
        for (int x = 0; x < W; x++) { float a = ((x + .5f) / W - .5f) * 2 * PI; sy[x] = std::sin(a); cy[x] = std::cos(a); }
        std::atomic<long long> seen{0};
        const int T = 64;
        parallel((H + T - 1) / T, [&](int a, int b) {
            for (int ty = a; ty < b; ty++) for (int tx = 0; tx < W; tx += T) {
                int y0 = ty * T, y1 = std::min(H, y0 + T), x1 = std::min(W, tx + T); std::vector<const Shot*> use;
                { float p = (.5f - (y0 + y1) * .5f / H) * PI, l = ((tx + x1) * .5f / W - .5f) * 2 * PI, d[3] = {std::sin(l) * std::cos(p), std::cos(l) * std::cos(p), std::sin(p)}, f[3]; float slack = 1.2f * T * PI / H;
                  for (auto& s : shots) { s.ahead(f); if (std::acos(std::clamp(d[0] * f[0] + d[1] * f[1] + d[2] * f[2], -1.f, 1.f)) < std::acos(s.cosReach) + slack) use.push_back(&s); } }
                for (int y = y0; y < y1; y++) {
                    float p = (.5f - (y + .5f) / H) * PI, cp = std::cos(p), sp = std::sin(p); uint8_t* o = out + (size_t)y * stride + (size_t)tx * 4; long long hit = 0;
                    for (int x = tx; x < x1; x++, o += 4) {
                        float d[3] = {sy[x] * cp, cy[x] * cp, sp}, lo[3] = {0, 0, 0}, hi[3] = {0, 0, 0}, wl = 0, wh = 0;
                        for (const Shot* s : use) {
                            float u, v; if (!s->see(d, u, v)) continue;
                            float e = std::min(std::min(u, 1 - u), std::min(v, 1 - v)) * 2, q = (1 - std::abs(2 * u - 1)) * (1 - std::abs(2 * v - 1));
                            float w1 = q * std::min(1.f, e * 6) + 1e-4f, w2 = w1 * w1; w2 *= w2; w2 *= w2; // wide for the light, narrow for the detail
                            float px = std::clamp(u * s->w - .5f, 0.f, s->w - 1.001f), py = std::clamp(v * s->h - .5f, 0.f, s->h - 1.001f); int ix = (int)px, iy = (int)py; float fx = px - ix, fy = py - iy;
                            const uint8_t* c = &s->rgb[((size_t)iy * s->w + ix) * 3]; int dn = s->w * 3;
                            float lx = std::clamp(u * s->lw - .5f, 0.f, s->lw - 1.001f), ly = std::clamp(v * s->lh - .5f, 0.f, s->lh - 1.001f); int jx = (int)lx, jy = (int)ly; float gx = lx - jx, gy = ly - jy; const float* l = &s->low[((size_t)jy * s->lw + jx) * 3]; int ln = s->lw * 3;
                            for (int k = 0; k < 3; k++) {
                                float full = (c[k] * (1 - fx) + c[k + 3] * fx) * (1 - fy) + (c[k + dn] * (1 - fx) + c[k + dn + 3] * fx) * fy;
                                float soft = (l[k] * (1 - gx) + l[k + 3] * gx) * (1 - gy) + (l[k + ln] * (1 - gx) + l[k + ln + 3] * gx) * gy;
                                lo[k] += soft * w1; hi[k] += (full - soft) * w2;
                            }
                            wl += w1; wh += w2;
                        }
                        if (wl > 0) { for (int k = 0; k < 3; k++) o[k] = u8(lo[k] / wl + hi[k] / std::max(wh, 1e-30f)); o[3] = 255; hit++; } else { o[0] = o[1] = o[2] = o[3] = 0; }
                    }
                    seen += (long long)(hit * 1000 * cp);
                }
            }
        }, 1);
        return (float)(seen / 1000.0 / (W * (double)H * 2 / PI));
    }

    // Paints what nobody photographed with the soft colour of what is around it.
    static void fill(uint8_t* out, int W, int H, int stride) {
        struct L { int w, h; std::vector<float> c; }; std::vector<L> pyr; const int K = 8;
        L a{W / K, H / K, {}}; a.c.assign((size_t)a.w * a.h * 4, 0);
        for (int y = 0; y < a.h; y++) for (int x = 0; x < a.w; x++) { float* t = &a.c[((size_t)y * a.w + x) * 4]; for (int j = 1; j < K; j += 3) for (int i = 1; i < K; i += 3) { const uint8_t* s = out + (size_t)(y * K + j) * stride + (x * K + i) * 4; if (s[3]) { for (int k = 0; k < 3; k++) t[k] += s[k]; t[3] += 1; } } if (t[3] > 0) { for (int k = 0; k < 3; k++) t[k] /= t[3]; t[3] = 1; } }
        pyr.push_back(std::move(a));
        while (pyr.back().w > 1 || pyr.back().h > 1) { const L& p = pyr.back(); L q{std::max(1, p.w / 2), std::max(1, p.h / 2), {}}; q.c.assign((size_t)q.w * q.h * 4, 0);
            for (int y = 0; y < q.h; y++) for (int x = 0; x < q.w; x++) { float* t = &q.c[((size_t)y * q.w + x) * 4]; for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) { const float* s = &p.c[((size_t)std::min(p.h - 1, 2 * y + j) * p.w + std::min(p.w - 1, 2 * x + i)) * 4]; if (s[3] > 0) { for (int k = 0; k < 3; k++) t[k] += s[k]; t[3] += 1; } } if (t[3] > 0) { for (int k = 0; k < 3; k++) t[k] /= t[3]; t[3] = 1; } }
            pyr.push_back(std::move(q)); }
        auto at = [](const L& l, float x, float y, float* o) { // the sides of the picture touch
            y = std::clamp(y, 0.f, l.h - 1.f); int x0 = (int)std::floor(x), y0 = (int)y, y1 = std::min(l.h - 1, y0 + 1); float fx = x - x0, fy = y - y0; int xa = ((x0 % l.w) + l.w) % l.w, xb = (xa + 1) % l.w;
            for (int k = 0; k < 3; k++) o[k] = (l.c[((size_t)y0 * l.w + xa) * 4 + k] * (1 - fx) + l.c[((size_t)y0 * l.w + xb) * 4 + k] * fx) * (1 - fy) + (l.c[((size_t)y1 * l.w + xa) * 4 + k] * (1 - fx) + l.c[((size_t)y1 * l.w + xb) * 4 + k] * fx) * fy; };
        for (int i = (int)pyr.size() - 2; i >= 0; i--) { L& p = pyr[i]; const L& q = pyr[i + 1]; for (int y = 0; y < p.h; y++) for (int x = 0; x < p.w; x++) { float* t = &p.c[((size_t)y * p.w + x) * 4]; if (t[3] == 0) { at(q, (x + .5f) * q.w / p.w - .5f, (y + .5f) * q.h / p.h - .5f, t); } } }
        parallel(H, [&](int a0, int b0) { float c[3]; for (int y = a0; y < b0; y++) { uint8_t* o = out + (size_t)y * stride; for (int x = 0; x < W; x++, o += 4) if (!o[3]) { at(pyr[0], (x + .5f) / K - .5f, (y + .5f) / K - .5f, c); for (int k = 0; k < 3; k++) o[k] = u8(c[k]); o[3] = 255; } } });
    }

    // For a panorama: the largest band photographed without a hole. Call before fill. box = left, top, right, bottom; left may be beyond right when it crosses the edge.
    static void band(const uint8_t* out, int W, int H, int stride, int* box4) {
        const int K = 4; int w = W / K, h = H / K; std::vector<int> top(w, -1), bot(w, -1);
        for (int x = 0; x < w; x++) { int mid = -1; for (int o = 0; o < h / 2 && mid < 0; o++) for (int s : {1, -1}) { int y = h / 2 + s * o; if (y >= 0 && y < h && out[(size_t)y * K * stride + x * K * 4 + 3]) { mid = y; break; } } if (mid < 0) continue; int a = mid, b = mid; while (a > 0 && out[(size_t)(a - 1) * K * stride + x * K * 4 + 3]) a--; while (b < h - 1 && out[(size_t)(b + 1) * K * stride + x * K * 4 + 3]) b++; top[x] = a; bot[x] = b; }
        int start = 0; bool whole = true; for (int x = 0; x < w; x++) if (top[x] < 0) { whole = false; start = x; break; } // begin in a hole
        int bl = 0, bn = 0; if (whole) bn = w; else for (int i = 0; i < w;) { int x = (start + i) % w; if (top[x] < 0) { i++; continue; } int n = 0; while (i + n < w && top[(start + i + n) % w] >= 0) n++; if (n > bn) { bn = n; bl = x; } i += n; }
        // Its ragged ends cost height: leave out the columns that see much less than the others.
        std::vector<int> hs; for (int i = 0; i < bn; i++) { int x = (bl + i) % w; hs.push_back(bot[x] - top[x]); } if (hs.empty()) { box4[0] = box4[1] = 0; box4[2] = W; box4[3] = H; return; }
        std::vector<int> so = hs; std::nth_element(so.begin(), so.begin() + so.size() / 2, so.end()); int ok = so[so.size() / 2] * 4 / 5, l = 0, r = bn; while (l < r - 1 && hs[l] < ok) l++; while (r > l + 1 && hs[r - 1] < ok) r--; if (whole) { l = 0; r = bn; }
        int t = 0, b = h - 1; for (int i = l; i < r; i++) { int x = (bl + i) % w; t = std::max(t, top[x]); b = std::min(b, bot[x]); } if (b <= t) { t = 0; b = h - 1; }
        box4[0] = ((bl + l) % w) * K; box4[1] = (t + 1) * K; box4[2] = (r - l >= w ? box4[0] + w * K : box4[0] + (r - l) * K); box4[3] = std::max(t + 2, b) * K;
        if (r - l >= w) { box4[0] = 0; box4[2] = W; }
    }
};

} // namespace lab
