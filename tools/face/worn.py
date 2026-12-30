#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Draws what a face can wear: glasses, ears, hats, and paint for the skin. Everything is drawn here, nothing is taken from anywhere.

    python3 tools/face/worn.py canonical_face_model.obj app/src/main/assets/worn [preview.png]
"""
import math, pathlib, sys
import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter
sys.path.insert(0, str(pathlib.Path(__file__).parent))
import atlas

K = 3 # drawn larger, then reduced: smooth edges
rng = np.random.default_rng(27)

class Sheet:
    """A transparent sheet, w by h, on which shapes are laid one over the other."""
    def __init__(s, w, h): s.w, s.h = w * K, h * K; s.im = Image.new("RGBA", (s.w, s.h), (0, 0, 0, 0))
    def mask(s, draw, blur=0): m = Image.new("L", (s.w, s.h), 0); draw(ImageDraw.Draw(m)); return m.filter(ImageFilter.GaussianBlur(blur * K)) if blur else m
    def poly(s, pts): return s.mask(lambda d: d.polygon([(x * K, y * K) for x, y in pts], fill=255))
    def oval(s, x, y, rx, ry): return s.mask(lambda d: d.ellipse(((x - rx) * K, (y - ry) * K, (x + rx) * K, (y + ry) * K), fill=255))
    def stroke(s, pts, width, taper=0.):
        # Close enough together for the line to be one, and not beads.
        q = [pts[0]]
        for a, b in zip(pts, pts[1:]): m = max(1, int(math.dist(a, b) / max(.35, width * .12))); q += [(a[0] + (b[0] - a[0]) * i / m, a[1] + (b[1] - a[1]) * i / m) for i in range(1, m + 1)]
        pts = q
        def d(g):
            n = len(pts)
            for i, (x, y) in enumerate(pts): r = width / 2 * (1 - taper * abs(2 * i / max(1, n - 1) - 1) ** 1.5) * K; g.ellipse((x * K - r, y * K - r, x * K + r, y * K + r), fill=255)
        return s.mask(d)
    def lay(s, mask, colour, alpha=1.):
        """colour: one colour, or a function of the height 0..1 that gives one."""
        if callable(colour):
            b = mask.getbbox()
            if not b: return s
            rows = np.zeros((s.h, 1, 3), np.float32)
            for y in range(b[1], b[3]): rows[y, 0] = colour((y - b[1]) / max(1, b[3] - b[1] - 1))
            c = Image.fromarray(np.broadcast_to(rows, (s.h, s.w, 3)).astype(np.uint8))
        else: c = Image.new("RGB", (s.w, s.h), tuple(int(v) for v in colour))
        l = c.convert("RGBA"); l.putalpha(mask.point(lambda v: int(v * alpha))); s.im = Image.alpha_composite(s.im, l); return s
    def shine(s, mask, over, k=.55): return s.lay(ImageChops.multiply(mask, over), (255, 255, 255), k)
    def glitter(s, mask, n, colours, lo=.6, hi=2.2):
        a = np.asarray(mask); ys, xs = np.nonzero(a > 200)
        if not len(xs): return s
        d = ImageDraw.Draw(s.im)
        for i in rng.integers(0, len(xs), n): r = rng.uniform(lo, hi) * K; c = colours[rng.integers(len(colours))]; x, y = xs[i], ys[i]; d.regular_polygon((float(x), float(y), r), 4, rotation=float(rng.uniform(0, 90)), fill=c + (int(rng.uniform(150, 255)),))
        return s
    def out(s): return s.im.resize((s.w // K, s.h // K), Image.LANCZOS)

def curve(pts, n=24, closed=False):
    p = [np.array(q, float) for q in pts]; o = []; m = len(p)
    for i in range(m if closed else m - 1):
        g = (lambda j: p[j % m]) if closed else (lambda j: p[min(max(j, 0), m - 1)]); a, b, c, d = g(i - 1), g(i), g(i + 1), g(i + 2)
        for t in np.arange(n) / n: o.append(tuple(.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t ** 3)))
    return o if closed else o + [tuple(p[-1])]
def blend(*stops):
    """From one colour to the next, going down."""
    def f(t):
        x = t * (len(stops) - 1); i = min(int(x), len(stops) - 2); u = x - i; return tuple(stops[i][k] * (1 - u) + stops[i + 1][k] * u for k in range(3))
    return f
def flip(pts, w): return [(w - x, y) for x, y in pts]
GOLD = blend((255, 236, 170), (232, 184, 76), (176, 120, 32), (244, 208, 110))

def glasses(lens, frame, glass, thick, bridge, alpha=.9, w=640, h=260, sparkle=None):
    s = Sheet(w, h); both = [lens, flip(lens, w)]
    for l in both:
        m = s.poly(l); s.lay(m, glass, alpha); a = Image.new("L", (s.w, s.h), 0); g = ImageDraw.Draw(a); x0 = min(p[0] for p in l); g.polygon([((x0 + 30) * K, 0), ((x0 + 78) * K, 0), ((x0 + 8) * K, s.h), ((x0 - 40) * K, s.h)], fill=255); s.shine(m, a.filter(ImageFilter.GaussianBlur(3 * K)), .20)
    f = s.mask(lambda d: None)
    for l in both: f = ImageChops.lighter(f, s.stroke(l + l[:1], thick))
    for b in bridge: f = ImageChops.lighter(f, s.stroke(b, thick * .9))
    s.lay(f, frame)
    if sparkle: s.glitter(f, *sparkle)
    return s.out()

def aviator():
    l = curve([(30, 72), (74, 46), (170, 42), (256, 56), (282, 96), (272, 160), (236, 216), (172, 242), (102, 226), (52, 172), (30, 116)], closed=True)
    return glasses(l, GOLD, blend((22, 26, 34), (40, 48, 60), (104, 112, 124)), 7, [curve([(262, 64), (320, 54), (378, 64)]), curve([(274, 104), (320, 92), (366, 104)])], .93)
def round_():
    l = [(168 + 116 * math.cos(a), 134 + 112 * math.sin(a)) for a in np.linspace(0, 2 * math.pi, 120, endpoint=False)]
    return glasses(l, (24, 22, 24), blend((250, 150, 70), (246, 120, 110), (236, 110, 170)), 9, [curve([(282, 118), (320, 92), (358, 118)])], .52)
def hearts():
    t = np.linspace(0, 2 * math.pi, 160, endpoint=False); l = [(168 + 7.9 * 16 * math.sin(a) ** 3, 116 - 7.8 * (13 * math.cos(a) - 5 * math.cos(2 * a) - 2 * math.cos(3 * a) - math.cos(4 * a))) for a in t]
    return glasses(l, blend((255, 92, 130), (214, 20, 70)), blend((255, 70, 110), (190, 10, 60)), 12, [curve([(270, 78), (320, 66), (370, 78)])], .78)
def year():
    s = Sheet(720, 380); rings = [[(x + 118 * math.cos(a), 246 + 104 * math.sin(a)) for a in np.linspace(0, 2 * math.pi, 140)] for x in (196, 524)]; f = s.mask(lambda d: None)
    for r in rings: s.lay(s.poly(r), (255, 244, 214), .10); f = ImageChops.lighter(f, s.stroke(r, 17))
    f = ImageChops.lighter(f, s.stroke(curve([(306, 226), (360, 208), (414, 226)]), 14))
    # The digits are drawn by hand: no letter is taken from a font.
    two = curve([(4, 34), (20, 6), (50, 2), (68, 26), (54, 60), (20, 92), (2, 120)]) + [(74, 120)]; zero = [(38 + 34 * math.cos(a), 61 + 57 * math.sin(a)) for a in np.linspace(0, 2 * math.pi, 90)]; seven = [(2 + i * .72, 6) for i in range(101)] + curve([(74, 6), (50, 56), (30, 120)])
    for d, x, y in ((two, 118, 8), (zero, 214, -2), (two, 428, -2), (seven, 524, 8)): f = ImageChops.lighter(f, s.stroke([(a + x, b + y + 14) for a, b in (d if d is not two else d[:-1] + [(2 + i * .72, 120) for i in range(101)])], 20))
    shade = ImageChops.offset(f, 0, 3 * K).filter(ImageFilter.GaussianBlur(3 * K)); s.lay(shade, (60, 34, 0), .45); s.lay(f, GOLD); s.glitter(f, 2600, [(255, 250, 220), (255, 224, 120), (190, 126, 20), (255, 255, 255)]); return s.out()

def ears(kind):
    w, h = 640, 420 if kind == "bunny" else 260; s = Sheet(w, h)
    if kind == "bunny":
        out = curve([(196, 416), (150, 300), (138, 150), (168, 34), (208, 30), (236, 140), (246, 290), (262, 410)], closed=False); ins = curve([(206, 380), (178, 290), (168, 160), (184, 74), (202, 78), (216, 160), (224, 290), (226, 372)])
        fur, deep, pink = blend((255, 255, 255), (236, 230, 232), (222, 214, 218)), (190, 180, 186), blend((255, 196, 208), (244, 158, 178))
    elif kind == "cat": out = [(84, 252), (108, 60), (126, 26), (150, 44), (268, 196), (258, 232), (170, 238)]; ins = [(118, 226), (128, 92), (138, 72), (152, 86), (226, 194), (180, 222)]; fur, deep, pink = blend((58, 54, 62), (32, 30, 36)), (14, 13, 16), blend((250, 170, 188), (206, 112, 138))
    for l, i in ((out, ins), (flip(out, w), flip(ins, w))):
        m = s.poly(l); s.lay(m.filter(ImageFilter.GaussianBlur(4 * K)), deep, .35); s.lay(m, fur); inner = s.poly(i).filter(ImageFilter.GaussianBlur(4 * K)); s.lay(ImageChops.multiply(inner, m), pink)
        ys, xs = np.nonzero(np.asarray(m) > 128); d = ImageDraw.Draw(s.im); tone = (92, 88, 98) if kind == "cat" else (255, 255, 255)
        for n in rng.integers(0, len(xs), 900): x, y = float(xs[n]), float(ys[n]); a = rng.normal(-1.57, .35); r = rng.uniform(5, 13) * K; d.line((x, y, x + math.cos(a) * r, y + math.sin(a) * r), fill=tone + (int(rng.uniform(18, 80)),), width=K)
    s.im.putalpha(ImageChops.multiply(s.im.getchannel("A"), s.mask(lambda d: d.rectangle((0, 0, s.w, s.h * .93), fill=255), 8))); return s.out()
def muzzle():
    s = Sheet(640, 260); n = curve([(286, 96), (320, 88), (354, 96), (344, 122), (320, 136), (296, 122)], closed=True); s.lay(s.poly(n).filter(ImageFilter.GaussianBlur(2 * K)), (40, 10, 20), .4); s.lay(s.poly(n), blend((255, 176, 192), (222, 104, 132))); s.shine(s.poly(n), s.oval(310, 100, 14, 5).filter(ImageFilter.GaussianBlur(2 * K)), .8)
    for y0, y1, b in ((128, 96, -14), (140, 142, 0), (152, 190, 14)):
        l = curve([(214, y0 + 6), (130, (y0 + y1) / 2 + b * .4), (26, y1)]); m = ImageChops.lighter(s.stroke(l, 5, .75), s.stroke(flip(l, 640), 5, .75)); s.lay(m.filter(ImageFilter.GaussianBlur(1.5 * K)), (0, 0, 0), .35); s.lay(m, (250, 248, 246), .95)
    for x, y in ((232, 126), (240, 146), (228, 160)): s.lay(ImageChops.lighter(s.oval(x, y, 3, 3), s.oval(640 - x, y, 3, 3)), (60, 34, 40), .6)
    return s.out()
def crown():
    s = Sheet(640, 330); top = [(40, 280), (22, 96), (132, 196), (196, 52), (268, 186), (320, 18), (372, 186), (444, 52), (508, 196), (618, 96), (600, 280)]; base = curve([(40, 280), (180, 312), (320, 322), (460, 312), (600, 280)]); m = s.poly(top + base[::-1]); s.lay(m, GOLD)
    a = Image.new("L", (s.w, s.h), 0); g = ImageDraw.Draw(a); [g.polygon([(x * K, 0), ((x + 46) * K, 0), ((x - 20) * K, s.h), ((x - 66) * K, s.h)], fill=255) for x in (130, 330, 540)]; s.shine(m, a.filter(ImageFilter.GaussianBlur(9 * K)), .42)
    band = s.poly(curve([(36, 236), (180, 266), (320, 276), (460, 266), (604, 236)]) + base[::-1]); s.lay(ImageChops.multiply(band, m), blend((250, 214, 120), (166, 108, 26)), .85); s.lay(s.stroke(curve([(38, 236), (180, 266), (320, 276), (460, 266), (602, 236)]), 4), (255, 240, 190))
    for x, y in ((22, 92), (196, 48), (320, 20), (444, 48), (618, 92)): s.lay(s.oval(x, y + 4, 15, 15), blend((255, 250, 236), (214, 196, 170))); s.lay(s.oval(x - 4, y - 1, 4, 4), (255, 255, 255))
    for x, y, c in ((110, 272, ((255, 90, 110), (150, 0, 30))), (215, 288, ((110, 190, 255), (10, 60, 160))), (320, 294, ((120, 240, 170), (0, 110, 60))), (425, 288, ((110, 190, 255), (10, 60, 160))), (530, 272, ((255, 90, 110), (150, 0, 30)))): s.lay(s.oval(x, y, 19, 14), (110, 66, 10), .7); s.lay(s.oval(x, y, 16, 11), blend(*c)); s.lay(s.oval(x - 5, y - 4, 5, 3), (255, 255, 255), .85)
    s.glitter(m, 260, [(255, 255, 240)], .4, 1.2); return s.out()
def flowers():
    s = Sheet(800, 340); arc = curve([(70, 266), (165, 174), (280, 126), (400, 110), (520, 126), (635, 174), (730, 266)], 40)
    for i in range(0, len(arc), 5):
        x, y = arc[i]; a = rng.uniform(0, 6.28); l = rng.uniform(30, 48); p = curve([(x, y), (x + math.cos(a - .35) * l * .6, y + math.sin(a - .35) * l * .6), (x + math.cos(a) * l, y + math.sin(a) * l), (x + math.cos(a + .35) * l * .6, y + math.sin(a + .35) * l * .6)], 8, True); s.lay(s.poly(p), blend((126, 176, 98), (52, 104, 52))); s.lay(s.stroke([(x + math.cos(a) * l * t, y + math.sin(a) * l * t) for t in np.linspace(.1, .9, 14)], 1.5), (190, 220, 160), .6)
    kinds = [((255, 214, 224), (236, 110, 146)), ((255, 246, 236), (242, 206, 190)), ((255, 178, 150), (226, 92, 80)), ((226, 206, 255), (150, 112, 214))]; order = list(np.linspace(6, len(arc) - 7, 13).astype(int)); rng.shuffle(order)
    for j, i in enumerate(order):
        x, y = arc[i]; r = 37 + 15 * (1 - abs(i / len(arc) - .5) * 2) + rng.uniform(-3, 3); y += rng.uniform(-9, 9); lo, hi = kinds[j % 4]
        for ring, (n, k, m) in enumerate(((8, 1., .52), (7, .72, .42), (5, .44, .32))):
            for q in range(n): a = 6.283 * (q + ring * .4) / n + j; c = s.oval(x + math.cos(a) * r * k * .55, y + math.sin(a) * r * k * .55, r * m, r * m); s.lay(c.filter(ImageFilter.GaussianBlur(1.6 * K)), (90, 30, 50), .16); s.lay(c, blend(*(tuple(v * (1 - .07 * ring) for v in z) for z in (lo, hi))), .97)
        s.lay(s.oval(x, y, r * .19, r * .19), blend((255, 226, 120), (214, 150, 40)))
    return s.out()
def horns():
    s = Sheet(640, 280)
    for f in (False, True):
        l = curve([(196, 268), (128, 214), (96, 130), (112, 30), (142, 118), (196, 176), (258, 214)]); l = flip(l, 640) if f else l; m = s.poly(l); s.lay(m.filter(ImageFilter.GaussianBlur(5 * K)), (60, 0, 0), .4); s.lay(m, blend((60, 6, 10), (190, 18, 26), (120, 6, 14)))
        for t in np.linspace(.18, .9, 8): y = 30 + 220 * t; x = 150 - 40 * math.sin(t * 2.4); z = curve([(x - 60, y + 10), (x, y - 8), (x + 70, y + 14)]); z = flip(z, 640) if f else z; s.lay(ImageChops.multiply(s.stroke(z, 4), m), (40, 0, 4), .4)
        hi = curve([(116, 60), (116, 130), (150, 196)]); s.shine(m, s.stroke(flip(hi, 640) if f else hi, 9, .8).filter(ImageFilter.GaussianBlur(4 * K)), .5)
    return s.out()
def halo():
    s = Sheet(640, 240); r = [(320 + 236 * math.cos(a), 120 + 58 * math.sin(a)) for a in np.linspace(0, 2 * math.pi, 220)]; s.lay(s.stroke(r, 46).filter(ImageFilter.GaussianBlur(16 * K)), (255, 226, 130), .75); s.lay(s.stroke(r, 20), blend((255, 250, 214), (255, 214, 96), (255, 240, 180))); s.lay(s.stroke(r, 6), (255, 255, 246), .9); return s.out()
def party():
    s = Sheet(460, 520); cone = [(230, 40), (60, 470)] + curve([(60, 470), (140, 500), (230, 508), (320, 500), (400, 470)]) + [(400, 470)]; m = s.poly(cone); s.lay(m, blend((130, 70, 220), (90, 40, 180)))
    for i in range(7): y = 90 + i * 62; b = s.poly([(0, y + 34), (460, y - 34), (460, y - 6), (0, y + 62)]); s.lay(ImageChops.multiply(b, m), [(255, 204, 64), (255, 96, 140), (80, 210, 220)][i % 3])
    s.lay(ImageChops.multiply(s.poly([(230, 0), (460, 0), (460, 520), (300, 520)]).filter(ImageFilter.GaussianBlur(26 * K)), m), (20, 0, 50), .34); s.lay(ImageChops.multiply(s.poly([(214, 40), (226, 40), (150, 510), (104, 500)]).filter(ImageFilter.GaussianBlur(10 * K)), m), (255, 255, 255), .28)
    d = ImageDraw.Draw(s.im)
    for i in range(420): a = rng.uniform(0, 6.283); r = rng.uniform(14, 46) * K; c = [(255, 224, 120), (255, 180, 60), (255, 246, 200)][rng.integers(3)]; d.line((230 * K, 44 * K, 230 * K + math.cos(a) * r, 44 * K + math.sin(a) * r), fill=c + (230,), width=2 * K)
    for i in range(150): x = 60 + 340 * i / 149; y = 470 + 38 * math.sin(math.pi * i / 149); a = rng.uniform(0, 6.283); r = rng.uniform(8, 19) * K; d.line((x * K, y * K, x * K + math.cos(a) * r, y * K + math.sin(a) * r), fill=(255, 236, 170, 235), width=2 * K)
    return s.out()
def bonnet():
    s = Sheet(820, 520); cap = curve([(92, 400), (112, 262), (196, 150), (330, 88), (470, 84), (598, 132), (694, 230), (736, 340), (700, 356), (656, 300), (636, 316), (650, 400)], 20, True); m = s.poly(cap); s.lay(m, blend((226, 40, 50), (196, 20, 34), (150, 8, 22)))
    for f in ([(320, 110), (450, 170), (620, 268)], [(220, 190), (350, 196), (490, 246)], [(590, 160), (670, 246), (712, 330)]): s.lay(ImageChops.multiply(s.stroke(curve(f), 30, .8).filter(ImageFilter.GaussianBlur(9 * K)), m), (90, 0, 12), .5)
    s.lay(ImageChops.multiply(s.stroke(curve([(170, 236), (260, 156), (370, 126)]), 34, .8).filter(ImageFilter.GaussianBlur(13 * K)), m), (255, 150, 150), .45)
    def fluff(x, y, rx, ry, n):
        g = ImageDraw.Draw(s.im)
        for _ in range(n): a = rng.uniform(0, 6.283); q = math.sqrt(rng.uniform()); px, py = x + math.cos(a) * rx * q, y + math.sin(a) * ry * q; r = rng.uniform(6, 13); v = int(255 - 44 * max(0, math.sin(a)) * q - rng.uniform(0, 16)); g.ellipse(((px - r) * K, (py - r) * K, (px + r) * K, (py + r) * K), fill=(v, v, min(255, v + 3), 235))
    for x, y in curve([(84, 424), (220, 454), (370, 462), (520, 454), (660, 424)], 12): fluff(x, y, 32, 28, 50)
    fluff(724, 368, 44, 44, 760); return s.out()
def moustache():
    s = Sheet(520, 180); half = curve([(260, 62), (214, 44), (160, 60), (110, 98), (60, 104), (22, 70), (30, 118), (78, 144), (140, 140), (204, 116), (260, 104)], 16); both = half + [(520 - x, y) for x, y in half[::-1]]; m = s.poly(both); s.lay(m.filter(ImageFilter.GaussianBlur(4 * K)), (10, 5, 2), .45); s.lay(m, blend((72, 46, 30), (30, 18, 12))); d = ImageDraw.Draw(s.im); ys, xs = np.nonzero(np.asarray(m) > 200)
    for n in rng.integers(0, len(xs), 1500): x, y = float(xs[n]), float(ys[n]); q = -1 if x < 260 * K else 1; a = .5 - .9 * min(1, abs(x / K - 260) / 200); r = rng.uniform(9, 24) * K; v = rng.uniform(.3, 1.5); d.line((x, y, x + q * r * math.cos(a), y + r * math.sin(a) * .7), fill=(int(70 * v), int(44 * v), int(28 * v), 130), width=K)
    a = s.im.getchannel("A"); s.im.putalpha(ImageChops.multiply(a, m.filter(ImageFilter.GaussianBlur(2.4 * K)).point(lambda v: min(255, int(v * 1.35))))); return s.out()

# ---- paint, on the face laid flat
def paints(obj):
    uv, _ = atlas.model(obj); N = 1024; at = lambda i: tuple(uv[i] * N); line = lambda l: [at(i) for i in l]
    def sheet():
        s = Sheet.__new__(Sheet); s.w = s.h = N * 2; s.im = Image.new("RGBA", (s.w, s.h), (0, 0, 0, 0)); return s
    global K; old, K = K, 2; o = {}
    eyes = [curve(line(atlas.LID[i] + atlas.UNDER[i][::-1][1:-1]), 8, True) for i in (0, 1)]
    def hole(s, grow=5):
        m = s.mask(lambda d: [d.polygon([(x * K, y * K) for x, y in e], fill=255) for e in eyes]).filter(ImageFilter.MaxFilter(2 * grow + 1)); s.im.putalpha(ImageChops.multiply(s.im.getchannel("A"), ImageChops.invert(m.filter(ImageFilter.GaussianBlur(2 * K)))))
        lips = s.poly(line(atlas.UPPER_OUT + atlas.LOWER_OUT[::-1])); s.im.putalpha(ImageChops.multiply(s.im.getchannel("A"), ImageChops.invert(lips.filter(ImageFilter.GaussianBlur(3 * K))))); return s.im.resize((N, N), Image.LANCZOS)
    # Butterfly: a wing around each eye.
    s = sheet(); cx = 512
    def wing(i):
        up = [(cx - 16, 400), (cx - 74, 300), (cx - 210, 190), (cx - 350, 214), (cx - 392, 318), (cx - 340, 420), (cx - 210, 452), (cx - 70, 446)]; lo = [(cx - 40, 452), (cx - 150, 470), (cx - 262, 486), (cx - 300, 560), (cx - 236, 628), (cx - 140, 600), (cx - 66, 520)]; return [flip(q, 1024) if i else q for q in (up, lo)]
    for i in (0, 1):
        for q, c in zip(wing(i), (blend((250, 130, 200), (150, 80, 230), (60, 110, 240)), blend((90, 190, 250), (150, 90, 230)))):
            m = s.poly(curve(q, 20, True)); s.lay(m.filter(ImageFilter.GaussianBlur(1.5 * K)), c, .86); s.lay(s.stroke(curve(q, 20, True), 7), (24, 14, 44), .95)
            mx, my = np.mean([p[0] for p in q]), np.mean([p[1] for p in q]); far = [p for p in q if abs(p[0] - cx) > 130]
            for p in far: s.lay(s.stroke(curve([(cx + (-34 if not i else 34), 430), ((mx + p[0]) / 2, (my + p[1]) / 2 + 6), p]), 4, .6), (24, 14, 44), .8); s.lay(s.oval(p[0] + (mx - p[0]) * .13, p[1] + (my - p[1]) * .13, 8, 8), (255, 250, 255), .92)
    s.glitter(s.mask(lambda d: [d.polygon([(x * K, y * K) for x, y in curve(q, 20, True)], fill=255) for i in (0, 1) for q in wing(i)]), 900, [(255, 255, 255), (255, 214, 250), (190, 230, 255)], .5, 1.6); o["butterfly"] = hole(s)
    # Tiger: warm ground, white around the eyes and the mouth, stripes that follow the face.
    s = sheet(); s.lay(s.oval(512, 540, 446, 384).filter(ImageFilter.GaussianBlur(24 * K)), blend((246, 152, 50), (240, 130, 34), (248, 176, 90)), .78)
    for x, y, rx, ry in ((345, 330, 96, 50), (679, 330, 96, 50), (420, 706, 118, 86), (604, 706, 118, 86), (512, 830, 110, 70)): s.lay(s.oval(x, y, rx, ry).filter(ImageFilter.GaussianBlur(15 * K)), (255, 250, 242), .84)
    marks = [[(512, 130), (508, 190), (512, 250)], [(452, 140), (462, 200), (488, 262)], [(392, 158), (412, 214), (446, 258)], [(330, 190), (350, 236), (386, 262)], [(60, 420), (150, 440), (232, 430)], [(40, 510), (140, 520), (246, 496)], [(52, 606), (150, 604), (250, 566)], [(92, 700), (186, 684), (276, 640)], [(150, 790), (232, 756), (300, 706)], [(214, 330), (250, 300), (300, 288)]]
    for l in marks: s.lay(ImageChops.lighter(s.stroke(curve(l), 24, .92), s.stroke(flip(curve(l), 1024), 24, .92)), (22, 14, 10), .93)
    nose = curve([at(98), at(64), at(4), at(294), at(327), at(2)], 12, True); s.lay(s.poly(nose).filter(ImageFilter.GaussianBlur(3 * K)), (40, 16, 18), .85); s.lay(s.stroke([at(2), at(164), at(0)], 6), (30, 14, 14), .9)
    for x, y in ((392, 660), (362, 690), (400, 704), (366, 728)): s.lay(ImageChops.lighter(s.oval(x, y, 5, 5), s.oval(1024 - x, y, 5, 5)), (24, 14, 12), .9)
    o["tiger"] = hole(s)
    # Strass: small stones along the cheekbones and under the eyes.
    s = sheet(); d = [(100, 1.), (121, .8), (230, .9), (118, 1.1), (117, 1.), (111, .8), (35, .7), (124, .8), (156, .7), (143, .6), (116, .7), (123, .6), (50, .7), (36, .5)]
    for a, k in d:
        for i in (0, 1):
            x, y = at(a); x = 1024 - x if i else x; r = 10.5 * k; c = [((255, 255, 255), (170, 190, 230)), ((255, 236, 250), (226, 130, 190)), ((236, 246, 255), (110, 160, 240))][(a + i) % 3]; s.lay(s.oval(x, y + 1.5, r * 1.12, r * .98).filter(ImageFilter.GaussianBlur(1.5 * K)), (40, 20, 40), .45); s.lay(s.oval(x, y, r, r * .86), blend(*c)); s.lay(s.poly([(x - r * .6, y - r * .1), (x, y - r * .62), (x + r * .5, y - r * .1), (x, y + r * .2)]), (255, 255, 255), .75)
    zone = s.mask(lambda g: [g.ellipse(((x - 104) * K, (y - 44) * K, (x + 104) * K, (y + 44) * K), fill=255) for x, y in (at(117), at(346))], 0); s.glitter(zone, 420, [(255, 255, 255), (255, 226, 244), (214, 232, 255)], .5, 1.5); o["gems"] = hole(s)
    K = old; return o

SPRITES = dict(aviator=aviator, round=round_, hearts=hearts, year=year, cat=lambda: ears("cat"), muzzle=muzzle, bunny=lambda: ears("bunny"), crown=crown, flowers=flowers, horns=horns, halo=halo, party=party, bonnet=bonnet, moustache=moustache)
if __name__ == "__main__":
    out = pathlib.Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True); all_ = {n: f() for n, f in SPRITES.items()}; all_.update({"paint_" + n: i for n, i in paints(sys.argv[1]).items()}); total = 0
    for n, i in all_.items(): f = out / f"{n}.webp"; i.save(f, quality=86, alpha_quality=90, method=6, exact=False); total += f.stat().st_size; print(n, i.size, f.stat().st_size)
    print("total", total)
    if len(sys.argv) > 3:
        p = Image.new("RGB", (4 * 420, 5 * 330), (150, 158, 170))
        for k, (n, i) in enumerate(all_.items()): t = i.copy(); t.thumbnail((400, 310)); p.paste(t, (k % 4 * 420 + 10, k // 4 * 330 + 10), t)
        p.save(sys.argv[3])
