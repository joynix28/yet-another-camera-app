// SPDX-License-Identifier: GPL-3.0-or-later
#include <android/bitmap.h>
#include <jni.h>
#include <memory>
#include "portrait.hpp"
#include "scan.hpp"
#include "sphere.hpp"
#include "stack.hpp"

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
FN(void, framePortrait)(JNIEnv* e, jclass, jlong f, jfloatArray mask, jint mw, jint mh, jfloat strength) { jfloat* m = e->GetFloatArrayElements(mask, nullptr); portrait(*at<Nv21>(f), m, mw, mh, strength); e->ReleaseFloatArrayElements(mask, m, JNI_ABORT); }

FN(jlong, stack)(JNIEnv*, jclass, jint w, jint h, jint mix) { return reinterpret_cast<jlong>(new Stack(w, h, (Mix)mix)); }
FN(void, stackAdd)(JNIEnv*, jclass, jlong s, jlong f) { at<Stack>(s)->add(*at<Nv21>(f)); }
FN(jfloat, stackKept)(JNIEnv*, jclass, jlong s) { return at<Stack>(s)->kept(); }
FN(jlong, stackFinish)(JNIEnv*, jclass, jlong s, jfloat gain, jfloat shadows, jfloat highlights, jfloat sharpen, jfloat colour, jint chroma) { Tone t{gain, shadows, highlights, sharpen, colour, chroma}; return reinterpret_cast<jlong>(new Nv21(at<Stack>(s)->finish(t))); }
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
FN(jfloat, sphereRender)(JNIEnv* e, jclass, jlong s, jobject bmp) { Bits b(e, bmp); return b.p ? at<Sphere>(s)->render((uint8_t*)b.p, b.i.width, b.i.height, b.i.stride) : -1.f; }
FN(jintArray, sphereBand)(JNIEnv* e, jclass, jobject bmp) { Bits b(e, bmp); jint r[4] = {0, 0, 0, 0}; if (b.p) Sphere::band((uint8_t*)b.p, b.i.width, b.i.height, b.i.stride, r); jintArray o = e->NewIntArray(4); e->SetIntArrayRegion(o, 0, 4, r); return o; }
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
