// SPDX-License-Identifier: GPL-3.0-or-later
// Tries the photo lab on scenes made up here, where the right answer is known.
//   g++ -O2 -std=c++17 -pthread -Iapp/src/main/cpp tools/native/test.cpp -o /tmp/labtest && /tmp/labtest /tmp
#include <chrono>
#include <cstdio>
#include <random>
#include <string>
#include "effects.hpp"
#include "portrait.hpp"
#include "raw.hpp"
#include "sphere.hpp"
#include "stack.hpp"
#include "tricks.hpp"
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
    { // A sensor made up here: a known scene, coloured light, grain, a hand that shakes. Then the photo is developed.
        const int w = 1536, h = 1152; std::mt19937 rng(9); std::normal_distribution<float> N(0, 1); Sensor s; s.gain[0] = 1.9f; s.gain[2] = 1.6f; float ccm[9] = {1.5f, -.4f, -.1f, -.2f, 1.4f, -.2f, 0, -.5f, 1.5f}; std::copy(ccm, ccm + 9, s.ccm);
        float inv[9]; { const float* m = ccm; float d = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6]); float c[9] = {m[4] * m[8] - m[5] * m[7], m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4], m[5] * m[6] - m[3] * m[8], m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5], m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3]}; for (int i = 0; i < 9; i++) inv[i] = c[i] / d; }
        auto truth = [&](float x, float y, float* c) { float a = smooth(x / 70, y / 70), b = smooth(x / 11 + 40, y / 11), e = smooth(x / 4, y / 4 + 9); c[0] = .04f + .30f * a * a + .10f * b + .05f * e; c[1] = .05f + .22f * a + .12f * b + .05f * e; c[2] = .04f + .26f * (1 - a) + .10f * b + .05f * e; };
        float g[4] = {s.gain[0], 1, 1, s.gain[2]}; int col[4] = {0, 1, 1, 2}; std::vector<uint16_t> f((size_t)w * h); RawStack one(w, h, s), many(w, h, s); double t = 0;
        for (int k = 0; k < 8; k++) { float dx = k * 6.f, dy = k * 4.f; for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float c[3]; truth(x - dx, y - dy, c); int q = (y & 1) * 2 + (x & 1), i = col[q]; float l = std::max(0.f, inv[i * 3] * c[0] + inv[i * 3 + 1] * c[1] + inv[i * 3 + 2] * c[2]) / g[q] * .5f; l += N(rng) * std::sqrt(.0009f * l + 4e-6f); f[(size_t)y * w + x] = (uint16_t)std::clamp(64 + l * 959, 0.f, 1023.f); } if (!k) one.add(f.data(), w); double u = now(); many.add(f.data(), w); t += now() - u; }
        auto err = [&](const Nv21& o) { double e = 0; long n = 0; for (int y = 60; y < h - 60; y += 3) for (int x = 60; x < w - 60; x += 3) { float c[3], q[3]; truth(x, y, c); rgbAt(o, x, y, q); for (int i = 0; i < 3; i++) { float r = 255 * (1.055f * std::pow(c[i], 1 / 2.4f) - .055f) - q[i]; e += r * r; n++; } } return std::sqrt(e / n); };
        double u = now(); Nv21 a = one.finish(2, {}), b = many.finish(2, {}); double tf = now() - u; RawStack again(w, h, s); again.add(f.data(), w); Tone clean; clean.clean = 1; clean.chroma = 1; Nv21 c = again.finish(2, clean); (void)c;
        check(err(b) < err(a) * .5, "raw: error of eight frames / of one", err(b), err(a)); check(err(b) < 7, "raw: colours and light are the right ones", err(b), 7); printf("     raw: 8 frames of 1.8 MP in %.2f s, finish %.2f s\n", t, tf / 2); save(dir + "/raw_one.ppm", a); save(dir + "/raw_many.ppm", b);
        Nv21 z = crop(b, 4, 0, w / 2), sq = crop(b, 1, 1, 0), sm = crop(b, 1, 0, 400), big = crop(b, 1, 0, w * 2); check(sq.w == sq.h && sq.h == h && sm.w == 400 && big.w == 2 * w && std::abs(sm.y(sm.h / 2)[200] - b.y(h / 2)[w / 2]) < 16, "crop: shapes and sizes", sm.w, big.w); RawStack lt(w, h, s); lt.add(f.data(), w); check(std::abs(lt.lightFor(.5f) - 2) < .7, "raw: finds the light by itself", lt.lightFor(.5f), 2); check(z.w == w / 2 && std::abs(z.y(z.h / 2)[z.w / 2] - b.y(h / 2)[w / 2]) < 12, "crop: the middle stays in the middle", z.w, w / 2); { Nv21 want = b; float mm[12] = {1.15f, 0, 0, 12, 0, 1, 0, 8, 0, 0, .85f, 0}; for (int y = 0; y < h; y += 2) for (int x = 0; x < w; x += 2) { float c[3], v = 0, u = 0; for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) { rgbAt(b, x + i, y + j, c); float q[3]; for (int k = 0; k < 3; k++) q[k] = std::clamp(c[k] * mm[k * 5] + mm[k * 4 + 3], 0.f, 255.f); float l = .299f * q[0] + .587f * q[1] + .114f * q[2]; want.y(y + j)[x + i] = u8(l); v += (q[0] - l) * .713f; u += (q[2] - l) * .564f; } want.vu(y / 2)[x] = u8(128 + v / 4); want.vu(y / 2)[x + 1] = u8(128 + u / 4); } for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) want.y(y)[x] = u8(255 * std::pow(want.y(y)[x] / 255.f, .8f)); Nv21 small = crop(want, 1, 0, 640), got = b; follow(got, small, 1, 1); double e0 = 0, e1 = 0; for (int y = 60; y < h - 60; y += 5) for (int x = 60; x < w - 60; x += 5) { float p[3], q[3], z[3]; rgbAt(want, x, y, p); rgbAt(got, x, y, q); rgbAt(b, x, y, z); for (int i = 0; i < 3; i++) { e1 += (p[i] - q[i]) * (p[i] - q[i]); e0 += (p[i] - z[i]) * (p[i] - z[i]); } } check(e1 < e0 * .12, "follow: takes the light and colours of the viewfinder", std::sqrt(e1 / e0), .35); }
        std::vector<uint8_t> id(33 * 33 * 33 * 3); for (int i = 0; i < 33 * 33 * 33; i++) { id[i * 3] = u8(i % 33 * 255 / 32.f); id[i * 3 + 1] = u8(i / 33 % 33 * 255 / 32.f); id[i * 3 + 2] = u8(i / 1089 * 255 / 32.f); } Nv21 y = b; double tp = now(); paint(y, id.data(), 33); printf("     table of colours on %.1f MP: %.2f s\n", y.w * y.h / 1e6, now() - tp); check(std::abs(err(y) - err(b)) < 1, "style: nothing asked, nothing changed", err(y), err(b));
    }
    { // The grain goes, the drawing stays.
        const int w = 1200, h = 900; std::mt19937 rng(2); std::normal_distribution<float> N(0, 7); std::vector<float> a((size_t)w * h), b; for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) a[(size_t)y * w + x] = (x / 60 + y / 60) % 2 ? 170 : 80; b = a; for (float& v : b) v += N(rng); auto rms = [&] { double e = 0; for (size_t i = 0; i < a.size(); i++) e += (a[i] - b[i]) * (a[i] - b[i]); return std::sqrt(e / a.size()); }; double e0 = rms(); double t = now(); calm(b, w, h, .25f, 3); check(rms() < e0 * .8, "grain: after / before", rms(), e0); printf("     grain of 1 MP: %.2f s\n", now() - t);
        double edge = 0; for (int y = 10; y < 50; y++) edge += b[(size_t)y * w + 62] - b[(size_t)y * w + 57]; check(std::abs(edge / 40) > 80, "grain: the edges stay", std::abs(edge / 40), 90);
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
    { // A face: grain and spots on the skin go, an eye and the wall behind stay.
        const int w = 1536, h = 2048; std::mt19937 rng(4); std::normal_distribution<float> N(0, 5); Nv21 s(w, h); auto in = [](float x, float y) { return std::hypot((x - 768) / 420.f, (y - 1000) / 560.f) < 1; }; auto eye = [](float x, float y) { return std::hypot(x - 600, y - 900) < 40; };
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { bool f = in(x, y), e = eye(x, y); s.y(y)[x] = u8(e ? 40 : f ? 165 - 26 * smooth(x / 9.f, y / 9.f) + N(rng) : 60 + 130 * smooth(x / 7.f, y / 7.f)); uint8_t* c = s.vu(y / 2) + (x & ~1); c[0] = e ? 128 : f ? 152 + (int)(6 * smooth(x / 30.f, y / 30.f)) : 122; c[1] = e ? 128 : f ? 108 : 138; }
        std::vector<float> m(256 * 256); for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) m[y * 256 + x] = in((x + .5f) * w / 256, (y + .5f) * h / 256); Nv21 o = s; double t = now(); beauty(o, m.data(), 256, 256, 1, 0, 1); printf("     beauty on 3 MP: %.2f s\n", now() - t);
        auto dev = [&](const Nv21& a) { double mean = 0, e = 0; for (int y = 1100; y < 1300; y++) for (int x = 700; x < 900; x++) mean += a.y(y)[x]; mean /= 40000; for (int y = 1100; y < 1300; y++) for (int x = 700; x < 900; x++) e += std::pow(a.y(y)[x] - mean, 2); return std::sqrt(e / 40000); }; double wall = 0; for (int y = 0; y < 300; y++) for (int x = 0; x < 300; x++) wall += std::abs(o.y(y)[x] - s.y(y)[x]);
        check(dev(o) < dev(s) * .6, "face: smoother skin", dev(o), dev(s)); check(std::abs(o.y(900)[600] - 40) < 6 && std::abs(o.y(900)[575] - 40) < 14, "face: the eye stays dark", o.y(900)[600], 40); check(wall == 0, "face: the wall is untouched", wall, 0);
        Nv21 g = s; std::fill(g.d.begin(), g.d.begin() + w * h, 128); finishing(g, .5f, .5f); double d = 0, me = 0; for (int x = 600; x < 900; x++) { me += g.y(1024)[x]; d += std::abs(g.y(1024)[x] - 128); } check(d / 300 > 2 && std::abs(me / 300 - 128) < 4 && g.y(3)[3] < 90, "film: grain in the middle, dark corners", d / 300, g.y(3)[3]);
        std::fill(g.d.begin(), g.d.begin() + w * h, 60); for (int y = 0; y < 800; y++) std::fill(g.y(y), g.y(y) + w, 250); auto q = shine(g); check(q[(size_t)60 * (w / 4) + 100] > 220 && q[(size_t)400 * (w / 4) + 100] < 8, "hdr map: the sky shines, the ground does not", q[(size_t)60 * (w / 4) + 100], q[(size_t)400 * (w / 4) + 100]);
        for (int k = 1; k < 5; k++) { Nv21 z = s; portrait(z, m.data(), 256, 256, .8f, k); double a = 0, b = 0; for (int x = 20; x < 180; x++) { a += std::abs(z.y(100)[x] - z.y(100)[x - 1]); b += std::abs(s.y(100)[x] - s.y(100)[x - 1]); } check(a < b * .35, "portrait: other shapes of light", a, b); }
    }
    { // What is left of the grain goes from a wall, a cloth keeps its threads.
        const int w = 1200, h = 900; std::mt19937 rng(8); std::normal_distribution<float> N(0, 3); Nv21 s(w, h), t(w, h); auto thread = [](int x, int y) { return ((x / 3 + y / 3) & 1) ? 14.f : -14.f; };
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float v = x < w / 2 ? 60 + 100.f * y / h : 110 + thread(x, y); t.y(y)[x] = u8(v); s.y(y)[x] = u8(v + N(rng)); } for (int i = 0; i < w * h / 2; i++) { t.vu(0)[i] = 128; s.vu(0)[i] = u8(128 + N(rng)); }
        auto dev = [&](const Nv21& a, int x0) { double e = 0; for (int y = 60; y < h - 60; y++) for (int x = x0; x < x0 + 400; x++) e += std::pow((double)a.y(y)[x] - t.y(y)[x], 2); return std::sqrt(e / (400.0 * (h - 120))); }; auto amp = [&](const Nv21& a) { double e = 0; for (int y = 60; y < h - 60; y++) for (int x = 700; x < 1100; x++) e += (a.y(y)[x] - 110) * thread(x, y) / 196; return e / (400.0 * (h - 120)); };
        Nv21 o = s; double q = now(); quiet(o, 1, 0); printf("     quiet on 1 MP: %.2f s\n", now() - q); check(dev(o, 100) < dev(s, 100) * .5, "quiet: the wall", dev(o, 100), dev(s, 100)); check(amp(o) > .93, "quiet: the threads stay", amp(o), 1);
    }
    { // Fun: a mirror really is one, whichever way the picture is stored, and nothing is ever read outside.
        const int w = 800, h = 600; Nv21 s(w, h); for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) s.y(y)[x] = u8(scene(x, y)); for (int y = 0; y < h / 2; y++) for (int x = 0; x < w; x++) s.vu(y)[x] = u8(90 + x / 10);
        for (int turn : {0, 90, 180, 270}) { Nv21 o = s; trick(o, 1, turn); double e = 0; for (int i = 5; i < 290; i += 7) for (int j = 5; j < 290; j += 7) e += turn % 180 == 0 ? std::abs(o.y(i)[j] - o.y(i)[w - 1 - j]) : std::abs(o.y(j)[i] - o.y(h - 1 - j)[i]); check(e / 1681 < 1.5, "trick: a mirror, turned", e / 1681, turn); }
        double t = now(); for (int k = 2; k < 8; k++) for (int turn : {0, 90, 270}) { Nv21 o = s; trick(o, k, turn); save(dir + "/trick_" + std::to_string(k) + "_" + std::to_string(turn) + ".ppm", o); } printf("     18 tricks: %.2f s\n", now() - t);
        Nv21 b(w, h); std::fill(b.d.begin(), b.d.begin() + w * h, 20); std::fill(b.vu(0), b.vu(0) + w * h / 2, 128); for (int y = 280; y < 320; y++) std::fill(b.y(y) + 380, b.y(y) + 420, 250); Nv21 g = b; bloom(g, 1); check(g.y(300)[435] > 24 && g.y(20)[20] <= 21 && g.y(300)[400] >= 250, "bloom: light spreads, and only light", g.y(300)[435], g.y(20)[20]);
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
