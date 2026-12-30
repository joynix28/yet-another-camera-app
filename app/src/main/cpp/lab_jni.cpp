// SPDX-License-Identifier: GPL-3.0-or-later
#include <android/bitmap.h>
#include <jni.h>
#include <memory>
#include "effects.hpp"
#include "face.hpp"
#include "portrait.hpp"
#include "raw.hpp"
#include "scan.hpp"
#include "sphere.hpp"
#include "stack.hpp"
#include "tricks.hpp"

using namespace lab;
#define FN(T, name) extern "C" JNIEXPORT T JNICALL Java_io_github_joynix28_camera_lab_Native_##name
template <class T> static T* at(jlong p) { return reinterpret_cast<T*>(p); }
static const uint8_t* mem(JNIEnv* e, jobject b) { return static_cast<const uint8_t*>(e->GetDirectBufferAddress(b)); }

FN(jlong, frame)(JNIEnv* e, jclass, jint w, jint h, jobject y, jobject u, jobject v, jint ys, jint us, jint vs, jint up, jint vp) {
    Planes p{mem(e, y), mem(e, u), mem(e, v), ys, us, vs, up, vp};
    if (!p.y || !p.u || !p.v) return 0;
    auto* f = new Nv21(w & ~1, h & ~1); pack(p, *f); return reinterpret_cast<jlong>(f);
}
FN(void, frameFree)(JNIEnv*, jclass, jlong f) { delete at<Nv21>(f); }
FN(jintArray, frameSize)(JNIEnv* e, jclass, jlong f) { jint s[2] = {at<Nv21>(f)->w, at<Nv21>(f)->h}; jintArray o = e->NewIntArray(2); e->SetIntArrayRegion(o, 0, 2, s); return o; }
FN(jbyteArray, frameBytes)(JNIEnv* e, jclass, jlong f) { auto& d = at<Nv21>(f)->d; jbyteArray o = e->NewByteArray((jsize)d.size()); if (o) e->SetByteArrayRegion(o, 0, (jsize)d.size(), reinterpret_cast<const jbyte*>(d.data())); return o; }
FN(jfloat, frameSharp)(JNIEnv*, jclass, jlong f) { auto* s = at<Nv21>(f); return sharpness(s->y(0), s->w, s->h, s->w); }
FN(jbyteArray, frameThumb)(JNIEnv* e, jclass, jlong f, jint turn, jint w, jint h) { std::vector<uint8_t> t((size_t)w * h * 3); thumb(*at<Nv21>(f), turn, w, h, t.data()); jbyteArray o = e->NewByteArray((jsize)t.size()); if (o) e->SetByteArrayRegion(o, 0, (jsize)t.size(), reinterpret_cast<const jbyte*>(t.data())); return o; }
FN(void, frameScan)(JNIEnv*, jclass, jlong f) { scan(*at<Nv21>(f)); }
FN(void, framePortrait)(JNIEnv* e, jclass, jlong f, jfloatArray mask, jint mw, jint mh, jfloat strength, jint shape) { jfloat* m = e->GetFloatArrayElements(mask, nullptr); portrait(*at<Nv21>(f), m, mw, mh, strength, shape); e->ReleaseFloatArrayElements(mask, m, JNI_ABORT); }

FN(jlong, stack)(JNIEnv*, jclass, jint w, jint h, jint mix) { return reinterpret_cast<jlong>(new Stack(w, h, (Mix)mix)); }
FN(void, stackAdd)(JNIEnv*, jclass, jlong s, jlong f) { at<Stack>(s)->add(*at<Nv21>(f)); }
FN(jfloat, stackKept)(JNIEnv*, jclass, jlong s) { return at<Stack>(s)->kept(); }
// gain, shadows, highlights, sharpen, colour, chroma, clean, contrast, relief
static Tone tone(JNIEnv* e, jfloatArray a) { float v[9] = {1, 0, 0, 0, 1, 0, 0, 0, 0}; e->GetFloatArrayRegion(a, 0, 9, v); return {v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8]}; }
FN(jlong, stackFinish)(JNIEnv* e, jclass, jlong s, jfloatArray t) { return reinterpret_cast<jlong>(new Nv21(at<Stack>(s)->finish(tone(e, t)))); }
FN(jlong, frameCrop)(JNIEnv*, jclass, jlong f, jfloat zoom, jfloat ratio, jint side) { return reinterpret_cast<jlong>(new Nv21(crop(*at<Nv21>(f), zoom, ratio, side))); }
FN(void, frameFollow)(JNIEnv*, jclass, jlong f, jlong seen, jfloat tone, jfloat colour) { follow(*at<Nv21>(f), *at<Nv21>(seen), tone, colour); }
FN(void, framePaint)(JNIEnv* e, jclass, jlong f, jbyteArray t, jint n) { if (e->GetArrayLength(t) < n * n * n * 3) return; jbyte* p = e->GetByteArrayElements(t, nullptr); paint(*at<Nv21>(f), reinterpret_cast<uint8_t*>(p), n); e->ReleaseByteArrayElements(t, p, JNI_ABORT); }
FN(void, frameFinishing)(JNIEnv*, jclass, jlong f, jfloat vignette, jfloat grain) { finishing(*at<Nv21>(f), vignette, grain); }
FN(void, frameQuiet)(JNIEnv*, jclass, jlong f, jfloat k, jfloat black) { quiet(*at<Nv21>(f), k, black); }
FN(void, frameBloom)(JNIEnv*, jclass, jlong f, jfloat k) { bloom(*at<Nv21>(f), k); }
FN(void, frameTrick)(JNIEnv*, jclass, jlong f, jint kind, jint turn) { trick(*at<Nv21>(f), kind, turn); }
// Light alone, for whoever has no colours to give.
FN(jlong, frameGrey)(JNIEnv* e, jclass, jobject y, jint w, jint h, jint stride) { const uint8_t* s = mem(e, y); if (!s || e->GetDirectBufferCapacity(y) < (jlong)stride * (h - 1) + w) return 0; auto* o = new Nv21(w & ~1, h & ~1); for (int r = 0; r < o->h; r++) std::memcpy(o->y(r), s + (size_t)r * stride, o->w); std::fill(o->vu(0), o->vu(0) + (size_t)o->w * o->h / 2, 128); return reinterpret_cast<jlong>(o); }
// The darkroom reads the photo where it is, and writes it back strip by strip: four bytes a point, the top line first.
FN(jobject, frameMemory)(JNIEnv* e, jclass, jlong f) { auto* s = at<Nv21>(f); return e->NewDirectByteBuffer(s->d.data(), (jlong)s->d.size()); }
FN(void, frameTake)(JNIEnv* e, jclass, jlong f, jobject px, jint y0, jint n) { auto* s = at<Nv21>(f); const uint8_t* q = mem(e, px); if (!q || y0 < 0 || y0 + n > s->h || e->GetDirectBufferCapacity(px) < (jlong)s->w * n * 4) return;
    parallel(n / 2, [&](int a, int b) { for (int r = a; r < b; r++) { uint8_t* c = s->vu((y0 + r * 2) / 2); for (int x = 0; x < s->w; x += 2) { float v = 0, u = 0; for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) { const uint8_t* t = q + ((size_t)(r * 2 + j) * s->w + x + i) * 4; float l = .299f * t[0] + .587f * t[1] + .114f * t[2]; s->y(y0 + r * 2 + j)[x + i] = u8(l); v += (t[0] - l) * .713f; u += (t[2] - l) * .564f; } c[x] = u8(128 + v / 4); c[x + 1] = u8(128 + u / 4); } } }); }
FN(jbyteArray, frameRefine)(JNIEnv* e, jclass, jlong f, jfloatArray mask, jint n) { jfloat* m = e->GetFloatArrayElements(mask, nullptr); auto o = refined(*at<Nv21>(f), m, n, n); e->ReleaseFloatArrayElements(mask, m, JNI_ABORT); jbyteArray r = e->NewByteArray((jsize)o.size()); if (r) e->SetByteArrayRegion(r, 0, (jsize)o.size(), reinterpret_cast<jbyte*>(o.data())); return r; }
// A face: see face.hpp. flat is the file of Flat.kt, as it is.
struct Points { JNIEnv* e; jfloatArray a; jfloat* p; Points(JNIEnv* e_, jfloatArray a_) : e(e_), a(a_), p(a_ ? e_->GetFloatArrayElements(a_, nullptr) : nullptr) {} ~Points() { if (p) e->ReleaseFloatArrayElements(a, p, JNI_ABORT); } int size() const { return p ? e->GetArrayLength(a) : 0; } };
static bool flatOf(JNIEnv* e, jobject b, Flat& f) { return b && f.read(mem(e, b), (size_t)e->GetDirectBufferCapacity(b)); }
struct Sheet { // a picture of Android, held while it is read
    JNIEnv* e; jobject b; AndroidBitmapInfo i{}; void* p = nullptr;
    Sheet(JNIEnv* e_, jobject b_) : e(e_), b(b_) { if (b && AndroidBitmap_getInfo(e, b, &i) == 0 && i.format == ANDROID_BITMAP_FORMAT_RGBA_8888 && i.stride == i.width * 4) AndroidBitmap_lockPixels(e, b, &p); }
    ~Sheet() { if (p) AndroidBitmap_unlockPixels(e, b); }
    const uint8_t* px() const { return static_cast<const uint8_t*>(p); }
};
FN(void, frameBeauty)(JNIEnv* e, jclass, jlong f, jfloatArray mask, jint mw, jint mh, jfloat smooth, jfloat glow, jfloat even, jobject flat, jfloatArray faces) { Points m(e, mask), p(e, faces); Flat l; bool known = p.p && flatOf(e, flat, l); beauty(*at<Nv21>(f), m.p, mw, mh, smooth, glow, even, known ? &l : nullptr, p.p, known ? p.size() / (478 * 3) : 0); }
FN(void, frameCut)(JNIEnv* e, jclass, jlong f, jfloat cx, jfloat cy, jfloat side, jfloat angle, jint n, jobject o) { if (e->GetDirectBufferCapacity(o) >= (jlong)n * n * 3) cut(*at<Nv21>(f), cx, cy, side, angle, n, const_cast<uint8_t*>(mem(e, o))); }
FN(void, pixelsCut)(JNIEnv* e, jclass, jobject px, jint w, jint h, jfloat cx, jfloat cy, jfloat side, jfloat angle, jint n, jobject o) { if (e->GetDirectBufferCapacity(px) >= (jlong)w * h * 4 && e->GetDirectBufferCapacity(o) >= (jlong)n * n * 4) cut(mem(e, px), w, h, cx, cy, side, angle, n, const_cast<uint8_t*>(mem(e, o))); }
FN(void, frameBend)(JNIEnv* e, jclass, jlong f, jfloat x, jfloat y, jfloat w, jfloat h, jint n, jfloatArray d) { Points p(e, d); if (p.size() >= n * n * 2) bend(*at<Nv21>(f), Bend{x, y, w, h, n, n, p.p}); }
FN(void, frameMakeup)(JNIEnv* e, jclass, jlong f, jfloatArray points, jobject flat, jfloatArray kit, jfloat light, jobject paint) { Points p(e, points), k(e, kit); Flat l; Sheet s(e, paint); if (p.size() < 478 * 3 || k.size() * sizeof(float) != sizeof(Kit) || !flatOf(e, flat, l)) return; Kit q; std::memcpy(&q, k.p, sizeof q); makeup(*at<Nv21>(f), p.p, l, q, light, s.p && s.i.width == s.i.height ? s.px() : nullptr, (int)s.i.width); }
FN(void, frameWear)(JNIEnv* e, jclass, jlong f, jobject sheet, jfloatArray corners, jfloat bright) { Points c(e, corners); Sheet s(e, sheet); if (s.p && c.size() >= 8) wear(*at<Nv21>(f), s.px(), (int)s.i.width, (int)s.i.height, c.p, bright); }
FN(jbyteArray, frameShine)(JNIEnv* e, jclass, jlong f) { auto o = shine(*at<Nv21>(f)); jbyteArray a = e->NewByteArray((jsize)o.size()); if (a) e->SetByteArrayRegion(a, 0, (jsize)o.size(), reinterpret_cast<const jbyte*>(o.data())); return a; }
struct RawJob { RawStack s; Sensor k; std::vector<float> shade; };
FN(jlong, raw)(JNIEnv* e, jclass, jint w, jint h, jint cfa, jfloatArray black, jfloat white) { Sensor k; k.cfa = cfa; k.white = white; e->GetFloatArrayRegion(black, 0, 4, k.black); return reinterpret_cast<jlong>(new RawJob{RawStack(w, h, k), k, {}}); }
FN(void, rawAdd)(JNIEnv* e, jclass, jlong r, jobject b, jint stride) { auto* p = reinterpret_cast<const uint16_t*>(mem(e, b)); if (p) at<RawJob>(r)->s.add(p, stride / 2); }
FN(jlong, rawFinish)(JNIEnv* e, jclass, jlong r, jfloatArray gain, jfloatArray ccm, jfloatArray shade, jint sw, jint sh, jfloat goal, jfloatArray t, jfloat zoom, jint want) {
    auto* j = at<RawJob>(r); e->GetFloatArrayRegion(gain, 0, 3, j->k.gain); e->GetFloatArrayRegion(ccm, 0, 9, j->k.ccm);
    if (shade && e->GetArrayLength(shade) >= sw * sh * 4) { j->shade.resize((size_t)sw * sh * 4); e->GetFloatArrayRegion(shade, 0, sw * sh * 4, j->shade.data()); j->k.shade = j->shade.data(); j->k.sw = sw; j->k.sh = sh; }
    j->s.sensor(j->k); return reinterpret_cast<jlong>(new Nv21(j->s.finish(j->s.lightFor(goal), tone(e, t), zoom, want)));
}
FN(void, rawFree)(JNIEnv*, jclass, jlong r) { delete at<RawJob>(r); }
FN(void, stackFree)(JNIEnv*, jclass, jlong s) { delete at<Stack>(s); }

FN(jlong, sphere)(JNIEnv*, jclass) { return reinterpret_cast<jlong>(new Sphere()); }
FN(void, sphereAdd)(JNIEnv* e, jclass, jlong s, jlong f, jint turn, jint w, jint h, jfloat fx, jfloat fy, jfloatArray r) { Mat m; e->GetFloatArrayRegion(r, 0, 9, m.data()); std::vector<uint8_t> t((size_t)w * h * 3); thumb(*at<Nv21>(f), turn, w, h, t.data()); at<Sphere>(s)->add(std::move(t), w, h, fx, fy, m); }
FN(jfloat, sphereSettle)(JNIEnv*, jclass, jlong s) { return at<Sphere>(s)->settle(); }
FN(void, sphereFree)(JNIEnv*, jclass, jlong s) { delete at<Sphere>(s); }
struct Bits { // a bitmap, held while it is written
    JNIEnv* e; jobject b; AndroidBitmapInfo i{}; void* p = nullptr;
    Bits(JNIEnv* e_, jobject b_) : e(e_), b(b_) { if (AndroidBitmap_getInfo(e, b, &i) < 0 || i.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || AndroidBitmap_lockPixels(e, b, &p) < 0) p = nullptr; }
    ~Bits() { if (p) AndroidBitmap_unlockPixels(e, b); }
};
FN(jboolean, frameInto)(JNIEnv* e, jclass, jlong f, jobject bmp) {
    Bits b(e, bmp); auto* s = at<Nv21>(f); if (!b.p || (int)b.i.width != s->w || (int)b.i.height != s->h) return false;
    parallel(s->h, [&](int a, int z) { for (int y = a; y < z; y++) { const uint8_t *p = s->y(y), *c = s->vu(y / 2); uint8_t* o = (uint8_t*)b.p + (size_t)y * b.i.stride; for (int x = 0; x < s->w; x++, o += 4) { float v = c[x & ~1] - 128.f, u = c[x | 1] - 128.f, l = p[x]; o[0] = u8(l + 1.402f * v); o[1] = u8(l - .344f * u - .714f * v); o[2] = u8(l + 1.772f * u); o[3] = 255; } } });
    return true;
}
FN(jlong, frameOf)(JNIEnv* e, jclass, jobject bmp) {
    Bits b(e, bmp); if (!b.p) return 0; auto* o = new Nv21(b.i.width & ~1, b.i.height & ~1);
    parallel(o->h / 2, [&](int a, int z) { for (int r = a; r < z; r++) for (int x = 0; x < o->w; x += 2) { float v = 0, u = 0; for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) { const uint8_t* q = (uint8_t*)b.p + (size_t)(2 * r + j) * b.i.stride + (x + i) * 4; float l = .299f * q[0] + .587f * q[1] + .114f * q[2]; o->y(2 * r + j)[x + i] = u8(l); v += (q[0] - l) * .713f; u += (q[2] - l) * .564f; } o->vu(r)[x] = u8(128 + v / 4); o->vu(r)[x + 1] = u8(128 + u / 4); } });
    return reinterpret_cast<jlong>(o);
}
FN(jfloat, sphereRender)(JNIEnv* e, jclass, jlong s, jobject bmp) { Bits b(e, bmp); return b.p ? at<Sphere>(s)->render((uint8_t*)b.p, b.i.width, b.i.height, b.i.stride) : -1.f; }
FN(jintArray, sphereBand)(JNIEnv* e, jclass, jobject bmp) { Bits b(e, bmp); jint r[4] = {0, 0, 0, 0}; if (b.p) Sphere::band((uint8_t*)b.p, b.i.width, b.i.height, b.i.stride, r); jintArray o = e->NewIntArray(4); e->SetIntArrayRegion(o, 0, 4, r); return o; }
FN(void, bitmapPaint)(JNIEnv* e, jclass, jobject bmp, jbyteArray t, jint n) { Bits b(e, bmp); if (!b.p || e->GetArrayLength(t) < n * n * n * 3) return; jbyte* p = e->GetByteArrayElements(t, nullptr); paint((uint8_t*)b.p, b.i.width, b.i.height, b.i.stride, (const uint8_t*)p, n); e->ReleaseByteArrayElements(t, p, JNI_ABORT); }
FN(void, sphereFill)(JNIEnv* e, jclass, jobject bmp) { Bits b(e, bmp); if (b.p) Sphere::fill((uint8_t*)b.p, b.i.width, b.i.height, b.i.stride); }

// What the viewfinder sees: mean, share of black, share of white, sharpness, then 64 columns of histogram.
// overlay, when given: a quarter of the size, edges in focus and burnt areas painted on it.
FN(jfloatArray, look)(JNIEnv* e, jclass, jobject y, jint w, jint h, jint stride, jobject overlay, jboolean edges, jboolean burnt) {
    const uint8_t* s = mem(e, y); float o[68] = {0}; int hist[256] = {0}; long n = 0; double sum = 0;
    if (s) {
        for (int r = 0; r < h; r += 2) { const uint8_t* p = s + (size_t)r * stride; for (int c = 0; c < w; c += 2) hist[p[c]]++; }
        for (int i = 0; i < 256; i++) { n += hist[i]; sum += (double)i * hist[i]; o[4 + i / 4] += hist[i]; if (i < 12) o[1] += hist[i]; if (i > 249) o[2] += hist[i]; }
        o[0] = (float)(sum / n / 255); o[1] /= n; o[2] /= n; for (int i = 4; i < 68; i++) o[i] /= n; o[3] = sharpness(s, w, h, stride);
        if (overlay) { Bits b(e, overlay); if (b.p) { const int K = 4; int W = std::min<int>(b.i.width, w / K), H = std::min<int>(b.i.height, h / K); for (int r = 0; r < H; r++) { uint32_t* t = (uint32_t*)((uint8_t*)b.p + (size_t)r * b.i.stride); for (int c = 0; c < W; c++) { const uint8_t* p = s + (size_t)(r * K + 1) * stride + c * K + 1; uint32_t v = 0; if (edges) { int g = std::abs(p[0] - p[1]) + std::abs(p[0] - p[stride]) + std::abs(p[1] - p[stride]); if (g > 54) v = 0xFF47B5FFu; } if (burnt && p[0] > 250 && ((r + c) / 2 & 1)) v = 0xFF3C3CFFu; t[c] = v; } } } }
    }
    jfloatArray a = e->NewFloatArray(68); e->SetFloatArrayRegion(a, 0, 68, o); return a;
}
