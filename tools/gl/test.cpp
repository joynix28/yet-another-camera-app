// SPDX-License-Identifier: GPL-3.0-or-later
// Draws what Painter.kt draws, call for call, on a graphics driver that follows the rules to the letter (Mesa).
// Emulators are more forgiving than phones: a program the chip refuses to run shows a black screen on a phone, and nothing at all here... unless it is asked.
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <map>
#include <set>
#include <sstream>
#include <string>
#include <vector>

static int bad = 0;
static void say(bool ok, const char* what, const char* more = "") { printf("%s %-46s %s\n", ok ? "ok  " : "BAD ", what, more); if (!ok) bad++; }
static std::string slurp(const std::string& p) { std::ifstream f(p); std::stringstream s; s << f.rdbuf(); return s.str(); }
static std::string dir; static std::vector<std::string> plugs;
static int plug(const char* n) { for (size_t i = 0; i < plugs.size(); i++) if (plugs[i] == n) return (int)i; return 0; }

static GLuint shader(GLenum t, const std::string& s, const char* n) { GLuint o = glCreateShader(t); const char* c = s.c_str(); glShaderSource(o, 1, &c, nullptr); glCompileShader(o); GLint ok; glGetShaderiv(o, GL_COMPILE_STATUS, &ok); char l[2000] = ""; glGetShaderInfoLog(o, 2000, nullptr, l); if (!ok || *l) say(ok, n, l); return o; }
static void plugsOf(const char* who) { plugs.clear(); std::ifstream f(dir + "/" + who + ".plugs"); std::string l; while (std::getline(f, l)) if (!l.empty()) plugs.push_back(l); }
static GLuint make(const char* n, const char* v = "V") {
    GLuint p = glCreateProgram(); glAttachShader(p, shader(GL_VERTEX_SHADER, slurp(dir + "/" + v + ".vert"), v)); glAttachShader(p, shader(GL_FRAGMENT_SHADER, slurp(dir + "/" + n + ".frag"), n)); glLinkProgram(p); GLint ok; glGetProgramiv(p, GL_LINK_STATUS, &ok); char l[2000] = ""; glGetProgramInfoLog(p, 2000, nullptr, l); if (!ok) { say(false, n, l); exit(1); }
    glUseProgram(p); for (size_t i = 0; i < plugs.size(); i++) { GLint u = glGetUniformLocation(p, plugs[i].c_str()); if (u >= 0) glUniform1i(u, (int)i); }
    // The rule that made phones show a black screen: two kinds of textures never share a plug, used or not.
    std::map<int, GLenum> at; GLint k = 0; glGetProgramiv(p, GL_ACTIVE_UNIFORMS, &k); bool fine = true; for (int i = 0; i < k; i++) { char name[64]; GLint size; GLenum type; glGetActiveUniform(p, i, 64, nullptr, &size, &type, name); if (type != GL_SAMPLER_2D && type != GL_SAMPLER_EXTERNAL_OES) continue; GLint u = -1; glGetUniformiv(p, glGetUniformLocation(p, name), &u); if (at.count(u) && at[u] != type) fine = false; at[u] = type; }
    char t[80]; snprintf(t, 80, "%s: every texture has a plug of its own", n); say(fine, t); glValidateProgram(p); glGetProgramiv(p, GL_VALIDATE_STATUS, &ok); snprintf(t, 80, "%s: the driver would run it", n); l[0] = 0; glGetProgramInfoLog(p, 2000, nullptr, l); say(ok, t, l); return p;
}
static void soft(GLenum k) { glTexParameteri(k, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(k, GL_TEXTURE_MAG_FILTER, GL_LINEAR); glTexParameteri(k, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(k, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE); }
static const float UP[8] = {0, 0, 1, 0, 0, 1, 1, 1}; static const float ONE[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
static GLint at(GLuint p, const char* n) { return glGetUniformLocation(p, n); }
static void bind(const char* n, GLenum kind, GLuint t) { glActiveTexture(GL_TEXTURE0 + plug(n)); glBindTexture(kind, t); glActiveTexture(GL_TEXTURE0); }
static void quad(GLuint pr, const float* c) { static float v[16]; for (int i = 0; i < 4; i++) { v[i * 4] = (i & 1) * 2.f - 1; v[i * 4 + 1] = (i >> 1) * 2.f - 1; v[i * 4 + 2] = c[i * 2]; v[i * 4 + 3] = c[i * 2 + 1]; } GLint p = glGetAttribLocation(pr, "p"), t = glGetAttribLocation(pr, "t"); glVertexAttribPointer(p, 2, GL_FLOAT, 0, 16, v); glEnableVertexAttribArray(p); glVertexAttribPointer(t, 2, GL_FLOAT, 0, 16, v + 2); glEnableVertexAttribArray(t); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4); }
struct Pad { GLuint fbo, tex; int w, h; };
static Pad pad(int w, int h) { Pad p{0, 0, w, h}; glGenTextures(1, &p.tex); glGenFramebuffers(1, &p.fbo); glBindTexture(GL_TEXTURE_2D, p.tex); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr); soft(GL_TEXTURE_2D); glBindFramebuffer(GL_FRAMEBUFFER, p.fbo); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, p.tex, 0); glBindFramebuffer(GL_FRAMEBUFFER, 0); return p; }
static void draw(GLuint pr, const float* c, const Pad& o) { glBindFramebuffer(GL_FRAMEBUFFER, o.fbo); glViewport(0, 0, o.w, o.h); quad(pr, c); glBindFramebuffer(GL_FRAMEBUFFER, 0); }

// The same words as Brush in Painter.kt.
struct Brush { const char* name; bool table; float vignette, grain, blur, smooth, glow, even; bool bars; float bloom; int trick; bool alarm; int bokeh; int held; };

int main(int argc, char** argv) {
    dir = argv[1]; plugsOf("painter"); const char* album = argc > 2 ? argv[2] : nullptr;
    auto of = (PFNEGLGETPLATFORMDISPLAYEXTPROC)eglGetProcAddress("eglGetPlatformDisplayEXT"); // ANGLE, the driver of Chrome and of some recent phones, when the test is linked with it.
    const EGLint chrome[] = {0x3203, 0x3450, 0x3209, 0x3487, 0x348F, 0x34A5, EGL_NONE}; EGLDisplay d = !of ? EGL_NO_DISPLAY : getenv("ANGLE") ? of(0x3202, EGL_DEFAULT_DISPLAY, chrome) : of(EGL_PLATFORM_SURFACELESS_MESA, EGL_DEFAULT_DISPLAY, nullptr); EGLint a, b; if (!eglInitialize(d, &a, &b)) { puts("no graphics driver here: skipped"); return 0; }
    const int W = 540, H = 720; EGLint want[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE}; EGLConfig c; EGLint n; eglChooseConfig(d, want, &c, 1, &n); eglBindAPI(EGL_OPENGL_ES_API);
    EGLint two[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE}; EGLContext x = eglCreateContext(d, c, nullptr, two); EGLint size[] = {EGL_WIDTH, W, EGL_HEIGHT, H, EGL_NONE}; EGLSurface s = eglCreatePbufferSurface(d, c, size); eglMakeCurrent(d, s, s, x); printf("     %s\n", glGetString(GL_RENDERER));
    if (!strstr((const char*)glGetString(GL_EXTENSIONS), "GL_OES_EGL_image_external")) { puts("no camera textures here: skipped"); return 0; }

    // The picture of the camera: somebody in front of coloured lamps, bottom line first.
    std::vector<unsigned char> px(W * H * 4), who(256 * 256); auto person = [&](float u, float v) { float e = (u - .5f) * (u - .5f) / .035f + (v - .6f) * (v - .6f) / .03f; return e < 1 || (v < .42f && std::fabs(u - .5f) < .33f - (.42f - v) * .1f); };
    for (int y = 0; y < H; y++) for (int i = 0; i < W; i++) { float u = (i + .5f) / W, v = (y + .5f) / H; unsigned char* q = &px[(y * W + i) * 4]; float r = 45 + 90 * v, g = 60 + 60 * u, l = 95 - 40 * v; for (int k = 0; k < 9; k++) { float cx = .12f + .38f * (k % 3), cy = .62f + .15f * (k / 3), e = std::hypot((u - cx) * W, (v - cy) * H); if (e < 9) { r = 255; g = 235; l = 160 + 10 * k; } } if (person(u, v)) { bool face = v > .42f; r = face ? 205 : 60; g = face ? 160 : 90; l = face ? 135 : 150; float t = 9 * std::sin(i * .9f) * std::sin(y * .8f); r += t; g += t; l += t; } q[0] = r; q[1] = g; q[2] = l; q[3] = 255; }
    for (int y = 0; y < 256; y++) for (int i = 0; i < 256; i++) who[y * 256 + i] = person((i + .5f) / 256, (y + .5f) / 256) ? 255 : 0;
    GLuint base, cam, lut, mask; glPixelStorei(GL_UNPACK_ALIGNMENT, 1); glGenTextures(1, &base); glBindTexture(GL_TEXTURE_2D, base); soft(GL_TEXTURE_2D); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, W, H, 0, GL_RGBA, GL_UNSIGNED_BYTE, px.data());
    auto image = (PFNEGLCREATEIMAGEKHRPROC)eglGetProcAddress("eglCreateImageKHR"); auto outside = (PFNGLEGLIMAGETARGETTEXTURE2DOESPROC)eglGetProcAddress("glEGLImageTargetTexture2DOES"); EGLImageKHR im = image(d, x, EGL_GL_TEXTURE_2D_KHR, (EGLClientBuffer)(uintptr_t)base, nullptr); glGenTextures(1, &cam); glBindTexture(GL_TEXTURE_EXTERNAL_OES, cam); soft(GL_TEXTURE_EXTERNAL_OES); outside(GL_TEXTURE_EXTERNAL_OES, (GLeglImageOES)im);
    std::vector<unsigned char> t(33 * 33 * 33 * 3); for (int g = 0; g < 33; g++) for (int l = 0; l < 33; l++) for (int r = 0; r < 33; r++) { unsigned char* q = &t[((g * 33 + l) * 33 + r) * 3]; auto curve = [](float v) { return v * v * (3 - 2 * v); }; q[0] = 255 * curve(r / 32.f) * .96f + 10; q[1] = 255 * curve(g / 32.f) * .94f; q[2] = 235 * curve(l / 32.f) * .85f + 20; }
    glGenTextures(1, &lut); glBindTexture(GL_TEXTURE_2D, lut); soft(GL_TEXTURE_2D); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB, 1089, 33, 0, GL_RGB, GL_UNSIGNED_BYTE, t.data()); glGenTextures(1, &mask); glBindTexture(GL_TEXTURE_2D, mask); soft(GL_TEXTURE_2D); glTexImage2D(GL_TEXTURE_2D, 0, GL_LUMINANCE, 256, 256, 0, GL_LUMINANCE, GL_UNSIGNED_BYTE, who.data()); say(glGetError() == GL_NO_ERROR, "the textures are accepted");

    GLuint small = make("DOWN"), spread = make("SPREAD"), luma = make("LUMA"), all = make("ALL"); while (glGetError()) {}
    auto camera = [&](GLuint p) { bind("cam", GL_TEXTURE_EXTERNAL_OES, cam); glUniformMatrix4fv(at(p, "m"), 1, 0, ONE); }; auto masked = [&](GLuint p) { bind("who", GL_TEXTURE_2D, mask); glUniform2f(at(p, "head"), 1, 0); };
    Pad A = pad(360, 480), B = pad(360, 480), C = pad(180, 240), D = pad(180, 240), E = pad(256, 256), N = pad(160, 480);
    auto plain = [&](const Pad& o) { glUseProgram(small); camera(small); glUniform1f(at(small, "k"), 1); glUniform2f(at(small, "px"), 1.f / o.w, 1.f / o.h); glUniform1f(at(small, "on"), 0); draw(small, UP, o); };
    auto light = [&](int w, int h) { std::vector<unsigned char> o(w * h * 4); glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, o.data()); double m = 0; for (size_t i = 0; i < o.size(); i += 4) m += .299 * o[i] + .587 * o[i + 1] + .114 * o[i + 2]; return m / (w * h); };
    char m[120]; auto small_ = [&](const char* what, const Pad& o) { GLenum e = glGetError(); glBindFramebuffer(GL_FRAMEBUFFER, o.fbo); double l = light(o.w, o.h); glBindFramebuffer(GL_FRAMEBUFFER, 0); snprintf(m, 120, "error 0x%x, light %.0f", e, l); say(!e && l > 20, what, m); };
    plain(E); small_("the small picture where people are looked for", E); glUseProgram(luma); camera(luma); glUniform1f(at(luma, "k"), 1); glUniform2f(at(luma, "d"), 1.f / 640, 0); draw(luma, UP, N); small_("the grey picture for the maker's processing", N);

    std::vector<Brush> all_ = {{"nothing", false}, {"a style", true}, {"a style, its glow and its edges", true, .4f, .35f, 0, 0, 0, 0, false, .7f}, {"blur, round", false, 0, 0, 1}, {"blur, six sides", false, 0, 0, 1, 0, 0, 0, false, 0, 0, false, 1}, {"blur, cinema", true, 0, 0, 1, 0, 0, 0, true, 0, 0, false, 2}, {"blur, whirl", false, 0, 0, 1, 0, 0, 0, false, 0, 0, false, 3}, {"face", false, 0, 0, 0, 1, .6f, .6f},
        {"mirror", false, 0, 0, 0, 0, 0, 0, false, 0, 1}, {"four", false, 0, 0, 0, 0, 0, 0, false, 0, 2}, {"kaleidoscope", false, 0, 0, 0, 0, 0, 0, false, 0, 3}, {"bubble", false, 0, 0, 0, 0, 0, 0, false, 0, 4}, {"mosaic", false, 0, 0, 0, 0, 0, 0, false, 0, 5}, {"old tape", false, 0, 0, 0, 0, 0, 0, false, 0, 6}, {"sketch", false, 0, 0, 0, 0, 0, 0, false, 0, 7}, {"mirror, phone lying", false, 0, 0, 0, 0, 0, 0, false, 0, 1, false, 0, 90}, {"old tape, phone lying", false, 0, 0, 0, 0, 0, 0, false, 0, 6, false, 0, 270}, {"bubble, phone lying", false, 0, 0, 0, 0, 0, 0, false, 0, 4, false, 0, 90}, {"false colours", false, 0, 0, 0, 0, 0, 0, false, 0, 0, true}, {"everything at once", true, .3f, .3f, 1, 1, .5f, .5f, true, .5f, 4}};
    std::vector<std::vector<unsigned char>> shots;
    // Each alone in a driver that has forgotten the others, then one after the other: what one leaves behind must not break the next.
    for (int turn = 0; turn < 2; turn++) for (auto& r : all_) {
        if (turn == 0) for (int i = 0; i < 8; i++) { glActiveTexture(GL_TEXTURE0 + i); glBindTexture(GL_TEXTURE_2D, 0); glBindTexture(GL_TEXTURE_EXTERNAL_OES, 0); } glActiveTexture(GL_TEXTURE0);
        bool people = r.blur > 0 || r.smooth > 0 || r.glow > 0 || r.even > 0;
        if (r.blur > 0) { glUseProgram(small); camera(small); glUniform1f(at(small, "k"), 1); glUniform2f(at(small, "px"), 1.f / A.w, 1.f / A.h); glUniform1f(at(small, "on"), 1); masked(small); draw(small, UP, A); glUseProgram(spread); bind("s", GL_TEXTURE_2D, A.tex); float q = r.blur * .032f; glUniform2f(at(spread, "r"), q * A.h / A.w * (r.bokeh == 2 ? .52f : 1), q); glUniform1f(at(spread, "six"), r.bokeh == 1); glUniform2f(at(spread, "swirl"), r.bokeh == 3, (float)A.w / A.h); draw(spread, UP, B); }
        if (r.bloom > 0) { plain(D); glUseProgram(spread); bind("s", GL_TEXTURE_2D, D.tex); glUniform2f(at(spread, "r"), .045f * D.h / D.w, .045f); glUniform1f(at(spread, "six"), 0); glUniform2f(at(spread, "swirl"), 0, 1); draw(spread, UP, C); }
        glUseProgram(all); camera(all); if (r.table) bind("lut", GL_TEXTURE_2D, lut); if (r.blur > 0) bind("far", GL_TEXTURE_2D, B.tex); if (people) masked(all); glUniform2f(at(all, "head"), r.held % 180 == 0 ? 1 : 0, r.held == 90 ? 1 : r.held == 270 ? -1 : 0); if (r.bloom > 0) bind("halo", GL_TEXTURE_2D, C.tex); glUniform3f(at(all, "more"), r.bloom, r.trick, r.alarm);
        glUniform1f(at(all, "k"), 1); glUniform1f(at(all, "tone"), r.table); glUniform1f(at(all, "blur"), r.blur > 0); glUniform3f(at(all, "face"), r.smooth, r.glow, r.even); glUniform3f(at(all, "last"), r.vignette, r.grain, r.bars); glUniform2f(at(all, "size"), W, H); glUniform1f(at(all, "time"), .37f);
        glClearColor(0, 0, 0, 1); glClear(GL_COLOR_BUFFER_BIT); glViewport(0, 0, W, H); quad(all, UP); GLenum e = glGetError(); double l = light(W, H); snprintf(m, 120, "error 0x%x, light %.0f", e, l); say(!e && l > 20, r.name, m);
        if (turn == 0) { std::vector<unsigned char> o(W * H * 4); glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, o.data()); shots.push_back(o); }
    }
    // Two cameras in one picture.
    plugsOf("duo"); GLuint pane = make("PANE", "STAND"), edge = make("EDGE", "STAND"); while (glGetError()) {}
    for (int styled = 0; styled < 2; styled++) { glClear(GL_COLOR_BUFFER_BIT); glViewport(0, 0, W, H); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        for (GLuint p : {pane, edge}) { glUseProgram(p); glUniformMatrix4fv(at(p, "m"), 1, 0, ONE); glUniform2f(at(p, "box"), W, H); glUniform1f(at(p, "r"), p == edge ? 200 : 40); glUniform2f(at(p, "a"), 0, 0); glUniform2f(at(p, "b"), 1, 1); if (p == pane) { bind("lut", GL_TEXTURE_2D, lut); bind("s", GL_TEXTURE_EXTERNAL_OES, cam); glUniform1f(at(p, "tone"), styled); } if (p == pane) quad(p, UP); }
        GLenum e = glGetError(); double l = light(W, H); snprintf(m, 120, "error 0x%x, light %.0f", e, l); say(!e && l > 20, styled ? "two cameras, a style" : "two cameras", m); std::vector<unsigned char> o(W * H * 4); glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, o.data()); shots.push_back(o); glDisable(GL_BLEND); }
    if (album) { int across = 6, w = W / 2, h = H / 2, rows = ((int)shots.size() + across - 1) / across; std::vector<unsigned char> o(w * across * h * rows * 3); for (size_t k = 0; k < shots.size(); k++) for (int y = 0; y < h; y++) for (int i = 0; i < w; i++) for (int z = 0; z < 3; z++) o[(((k / across) * h + y) * w * across + (k % across) * w + i) * 3 + z] = shots[k][((H - 1 - y * 2) * W + i * 2) * 4 + z]; std::ofstream f(album, std::ios::binary); f << "P6\n" << w * across << " " << h * rows << "\n255\n"; f.write((char*)o.data(), o.size()); }
    puts(bad ? "the graphics chip of a phone would refuse this" : "all good"); return bad ? 1 : 0;
}
