// SPDX-License-Identifier: GPL-3.0-or-later
// Tries the photo lab on scenes made up here, where the right answer is known.
//   g++ -O2 -std=c++17 -pthread -Iapp/src/main/cpp tools/native/test.cpp -o /tmp/labtest && /tmp/labtest /tmp
#include <chrono>
#include <cstdio>
#include <random>
#include <string>
#include "portrait.hpp"
#include "sphere.hpp"
#include "stack.hpp"
using namespace lab;
static int bad = 0;
static void check(bool ok, const char* what, double a, double b) { printf("%s %-52s %.3f / %.3f\n", ok ? "ok  " : "BAD ", what, a, b); if (!ok) bad++; }
static double now() { return std::chrono::duration<double>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
static float hash(int x, int y) { uint32_t h = x * 374761393u + y * 668265263u; h = (h ^ (h >> 13)) * 1274126177u; return ((h ^ (h >> 16)) & 0xffff) / 65535.f; }
static float smooth(float x, float y) { int X = (int)std::floor(x), Y = (int)std::floor(y); float a = x - X, b = y - Y; a = a * a * (3 - 2 * a); b = b * b * (3 - 2 * b); return (hash(X, Y) * (1 - a) + hash(X + 1, Y) * a) * (1 - b) + (hash(X, Y + 1) * (1 - a) + hash(X + 1, Y + 1) * a) * b; }
static float scene(float x, float y) { return 40 + 150 * (smooth(x / 90, y / 90) * .5f + smooth(x / 17, y / 17) * .3f + smooth(x / 5, y / 5) * .2f); }
static void ppm(const std::string& f, const uint8_t* d, int w, int h, int n, int stride) { FILE* o = fopen(f.c_str(), "wb"); fprintf(o, "P6 %d %d 255\n", w, h); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) fwrite(d + (size_t)y * stride + x * n, 1, 3, o); fclose(o); }
static void save(const std::string& f, const Nv21& s) { std::vector<uint8_t> t((size_t)s.w * s.h * 3); thumb(s, 0, s.w, s.h, t.data()); ppm(f, t.data(), s.w, s.h, 3, s.w * 3); }

int main(int argc, char** argv) {
    std::string dir = argc > 1 ? argv[1] : "/tmp";
    { // A shaken burst of a noisy scene, with somebody walking through.
        const int w = 1600, h = 1200; std::mt19937 rng(5); std::normal_distribution<float> noise(0, 11);
        Nv21 truth(w, h); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) truth.y(y)[x] = u8(scene(x, y)); std::fill(truth.vu(0), truth.vu(0) + w * h / 2, 128);
        Stack st(w, h, Mix::MERGE), plain(w, h, Mix::MEAN); Nv21 first; double t0 = 0;
        for (int k = 0; k < 8; k++) {
            float dx = k * 5.0f, dy = -k * 3.0f, rot = k * .0012f; Nv21 f(w, h); std::vector<float> row(w);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float X = x - w / 2, Y = y - h / 2, sx = X * std::cos(rot) - Y * std::sin(rot) + w / 2 - dx, sy = X * std::sin(rot) + Y * std::cos(rot) + h / 2 - dy, v = scene(sx, sy); float ox = 200 + k * 120; if (std::abs(x - ox) < 60 && y > 500 && y < 1000) v = 235; f.y(y)[x] = u8(v + noise(rng)); }
            for (int i = 0; i < w * h / 2; i++) f.vu(0)[i] = u8(128 + noise(rng)); if (!k) first = f; double t = now(); st.add(f); t0 += now() - t; plain.add(f);
        }
        auto err = [&](const Nv21& a, int x0, int x1, int y0, int y1) { double s = 0; int n = 0; for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) { double e = a.y(y)[x] - (double)truth.y(y)[x]; s += e * e; n++; } return std::sqrt(s / n); };
        Nv21 o = st.finish({}), p = plain.finish({}); double e0 = err(first, 900, 1500, 60, 450), e1 = err(o, 900, 1500, 60, 450), e2 = err(p, 900, 1500, 60, 450);
        check(e1 < e0 * .55, "burst: noise after / before", e1, e0); check(e1 < e2 * .7, "burst: aligned / not aligned", e1, e2);
        double g = err(o, 500, 760, 550, 950), g0 = err(first, 500, 760, 550, 950); check(g < g0 * 1.05, "burst: no ghost of the walker", g, g0);
        check(st.kept() > .5, "burst: share of the frames kept", st.kept(), .5); printf("     8 frames of 2 MP: %.2f s, finish ", t0); double t = now(); Tone tn; tn.gain = 1.4f; tn.shadows = .8f; tn.highlights = .5f; tn.sharpen = .4f; tn.chroma = 2; Nv21 q = st.finish(tn); printf("%.2f s\n", now() - t);
        save(dir + "/burst_first.ppm", first); save(dir + "/burst_out.ppm", o); save(dir + "/burst_tone.ppm", q);
        Nv21 soft(w, h); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float v = 0; for (int i = 0; i < 9; i++) v += truth.y(y)[std::min(w - 1, x + i)]; soft.y(y)[x] = u8(v / 9 + noise(rng)); }
        check(sharpness(first.y(0), w, h, w) > 1.02 * sharpness(soft.y(0), w, h, w), "sharpness tells still from shaken", sharpness(first.y(0), w, h, w), sharpness(soft.y(0), w, h, w));
    }
    { // A dark room with a window: the room opens, the window does not burn.
        const int w = 1024, h = 768; Nv21 s(w, h); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) s.y(y)[x] = x > 640 && y < 420 ? u8(205 + 25 * smooth(x / 9.f, y / 9.f)) : u8(14 + 26 * smooth(x / 11.f, y / 11.f)); std::fill(s.vu(0), s.vu(0) + w * h / 2, 128);
        Stack st(w, h, Mix::MERGE); st.add(s); Tone t; t.shadows = 1; t.highlights = .6f; Nv21 o = st.finish(t); auto mean = [&](const Nv21& a, int x0, int x1) { double v = 0; int n = 0; for (int y = 100; y < 350; y++) for (int x = x0; x < x1; x++) { v += a.y(y)[x]; n++; } return v / n; };
        check(mean(o, 50, 500) > 1.5 * mean(s, 50, 500), "tone: the dark room opens", mean(o, 50, 500), mean(s, 50, 500)); check(mean(o, 750, 1000) < 246, "tone: the window does not burn", mean(o, 750, 1000), mean(s, 750, 1000));
        Stack id(w, h, Mix::MERGE); id.add(s); Nv21 same = id.finish({}); check(std::abs(mean(same, 50, 500) - mean(s, 50, 500)) < 1, "tone: nothing asked, nothing changed", mean(same, 50, 500), mean(s, 50, 500)); save(dir + "/tone_in.ppm", s); save(dir + "/tone_out.ppm", o);
    }
    { // Light trails.
        const int w = 640, h = 480; Stack st(w, h, Mix::LIGHTEN); for (int k = 0; k < 20; k++) { Nv21 f(w, h); std::fill(f.d.begin(), f.d.begin() + w * h, 12); std::fill(f.vu(0), f.vu(0) + w * h / 2, 128); for (int y = 200; y < 210; y++) for (int x = k * 30; x < k * 30 + 32; x++) { f.y(y)[x] = 240; f.vu(y / 2)[x & ~1] = 200; } st.add(f); }
        Nv21 o = st.finish({}); int lit = 0; for (int x = 0; x < 600; x++) lit += o.y(205)[x] > 180; check(lit == 600, "trails: one line without holes", lit, 600); check(o.vu(102)[300] > 180, "trails: keep their colour", o.vu(102)[300], 200);
    }
    { // Somebody in front of small lights.
        const int w = 1536, h = 2048; Nv21 s(w, h); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float bg = 30 + 50 * smooth(x / 6.f, y / 6.f); if ((x % 170) < 10 && (y % 190) < 10) bg = 250; bool in = std::hypot((x - 768) / 380.f, (y - 1100) / 700.f) < 1; s.y(y)[x] = u8(in ? 140 + 60 * smooth(x / 4.f, y / 4.f) : bg); uint8_t* c = s.vu(y / 2) + (x & ~1); c[0] = in ? 150 : 120; c[1] = in ? 110 : 140; }
        std::vector<float> m(256 * 256); for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) { float X = (x + .5f) * w / 256, Y = (y + .5f) * h / 256; m[y * 256 + x] = std::clamp((1.02f - std::hypot((X - 768) / 380.f, (Y - 1100) / 700.f)) * 12 + .5f, 0.f, 1.f); }
        Nv21 o = s; double t = now(); portrait(o, m.data(), 256, 256, .7f); printf("     portrait of 3 MP: %.2f s\n", now() - t);
        double in = 0; for (int y = 900; y < 1300; y++) for (int x = 600; x < 900; x++) in += std::abs(o.y(y)[x] - s.y(y)[x]); in /= 400 * 300; auto dev = [&](const Nv21& a) { double e = 0; for (int y = 20; y < 180; y++) for (int x = 180; x < 330; x++) e += std::abs(a.y(y)[x] - a.y(y)[x - 1]); return e / (160 * 150); };
        check(in < .5, "portrait: the person is untouched", in, .5); check(dev(o) < dev(s) * .2, "portrait: the background is soft", dev(o), dev(s)); save(dir + "/portrait_in.ppm", s); save(dir + "/portrait_out.ppm", o);
    }
    { // A made-up world photographed all around with a phone that is wrong by a degree or so.
        const float PI = 3.14159265f; auto world = [&](const float* d, float* c) { float l = std::atan2(d[0], d[1]), p = std::asin(std::clamp(d[2], -1.f, 1.f)), x = d[0] * 9 + 50, y = d[1] * 9 + 50, z = d[2] * 9 + 50; float n = smooth(x + z * 1.3f, y - z * .7f) * .55f + smooth(x * 3.1f + z * 2, y * 3.1f + z * 3) * .3f + smooth(x * 9 - z * 8, y * 9 + z * 7) * .15f; c[0] = 60 + 170 * n + 20 * p; c[1] = 70 + 130 * n + 30 * std::sin(l); c[2] = 90 + 110 * n + 30 * p; if (std::abs(std::remainder(l, PI / 6)) < .008f || std::abs(std::remainder(p, PI / 6)) < .008f) c[0] = c[1] = c[2] = 235; };
        const int w = 480, h = 640; float fx = 57 * PI / 180, fy = 2 * std::atan(std::tan(fx / 2) * h / w); std::mt19937 rng(3); std::normal_distribution<float> slip(0, .9f * PI / 180), gain(1, .04f); Sphere sp; double t = now();
        auto shoot = [&](float yaw, float pitch, bool exact) { float cy = std::cos(yaw), sy = std::sin(yaw), cp = std::cos(pitch), s = std::sin(pitch); Mat r = {cy, -sy * s, -sy * cp, -sy, -cy * s, -cy * cp, 0, cp, -s}; // looks at yaw, pitch
            std::vector<uint8_t> px((size_t)w * h * 3); float ax = .5f / std::tan(fx / 2), ay = .5f / std::tan(fy / 2), g = exact ? 1 : gain(rng); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float X = ((x + .5f) / w - .5f) / ax, Y = -((y + .5f) / h - .5f) / ay, n = 1 / std::sqrt(X * X + Y * Y + 1), d[3], c[3]; for (int k = 0; k < 3; k++) d[k] = (r[k * 3] * X + r[k * 3 + 1] * Y - r[k * 3 + 2]) * n; world(d, c); for (int k = 0; k < 3; k++) px[(y * w + x) * 3 + k] = u8(c[k] * g); }
            sp.add(std::move(px), w, h, fx, fy, exact ? r : mul(r, turn(slip(rng), slip(rng), slip(rng)))); };
        bool one = true; for (int i = 0; i < 9; i++) { shoot(i * 2 * PI / 9, 0, one); one = false; } for (int s : {1, -1}) for (int i = 0; i < 7; i++) shoot((i + .5f) * 2 * PI / 7, s * 50 * PI / 180, false); shoot(0, 89 * PI / 180, false); shoot(0, -89 * PI / 180, false); printf("     %d pictures drawn in %.1f s\n", sp.count(), now() - t);
        const int W = 2048, H = 1024; std::vector<uint8_t> a((size_t)W * H * 4), b(a.size()), q(a.size()); for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) { float l = ((x + .5f) / W - .5f) * 2 * PI, p = (.5f - (y + .5f) / H) * PI, d[3] = {std::sin(l) * std::cos(p), std::cos(l) * std::cos(p), std::sin(p)}, c[3]; world(d, c); for (int k = 0; k < 3; k++) q[((size_t)y * W + x) * 4 + k] = u8(c[k]); }
        auto err = [&](const std::vector<uint8_t>& v) { double s = 0, n = 0; for (int y = 60; y < H - 60; y++) for (int x = 0; x < W; x++) { double e = (double)v[((size_t)y * W + x) * 4 + 1] - q[((size_t)y * W + x) * 4 + 1], c = std::cos((.5 - (y + .5) / H) * PI); s += e * e * c; n += c; } return std::sqrt(s / n); };
        float cover = sp.render(a.data(), W, H, W * 4); double e0 = err(a); t = now(); float moved = sp.settle(); double ts = now() - t; t = now(); sp.render(b.data(), W, H, W * 4); double e1 = err(b);
        check(cover > .99f, "sphere: everything is covered", cover, 1); check(e1 < e0 * .7, "sphere: error once settled / before", e1, e0); printf("     moved %.2f degrees, settle %.2f s, render %.2f s\n", moved, ts, now() - t); ppm(dir + "/sphere_raw.ppm", a.data(), W, H, 4, W * 4); ppm(dir + "/sphere_out.ppm", b.data(), W, H, 4, W * 4); ppm(dir + "/sphere_true.ppm", q.data(), W, H, 4, W * 4);
        Sphere part; std::swap(part, sp); Sphere row; { std::swap(row, sp); for (int i = 0; i < 4; i++) shoot((i - 1.5f) * 40 * PI / 180, 0, true); } float c2 = sp.render(a.data(), W, H, W * 4); int bx[4]; Sphere::band(a.data(), W, H, W * 4, bx); check(c2 < .4f && bx[2] - bx[0] > 900 && bx[2] - bx[0] < 1100 && bx[3] - bx[1] > 250, "panorama: the band without holes", bx[2] - bx[0], bx[3] - bx[1]);
        Sphere::fill(a.data(), W, H, W * 4); bool all = true; for (size_t i = 3; i < a.size(); i += 4) all &= a[i] == 255; check(all, "fill: nothing left empty", all, 1); ppm(dir + "/fill.ppm", a.data(), W, H, 4, W * 4);
    }
    printf(bad ? "%d BAD\n" : "all good\n", bad); return bad;
}
