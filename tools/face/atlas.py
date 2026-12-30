#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Draws, once and for all, where make-up goes on a face laid flat.

MediaPipe's face model (Apache 2.0) says where each of its 468 points lies on that flat face, and which three make a triangle. Areas are drawn there with a
soft brush; on the phone the triangles carry them to the real face, whatever its shape and its expression. The result is assets/face.bin:

    "FACE", points, triangles, side, planes (int32), then: corners (3 int16 a triangle), kind of each triangle (byte), place of each point (2 float32), then three pictures of four areas each (bytes).

    python3 tools/face/atlas.py canonical_face_model.obj app/src/main/assets/face.bin [preview.png]
"""
import pathlib, struct, sys, zlib
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

N = 1024
UPPER_OUT = [61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291]; UPPER_IN = [78, 191, 80, 81, 82, 13, 312, 311, 310, 415, 308]
LOWER_OUT = [61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291]; LOWER_IN = [78, 95, 88, 178, 87, 14, 317, 402, 318, 324, 308]
# The eye on the left of the picture, from its outer corner to the nose, then the other.
LID = ([33, 246, 161, 160, 159, 158, 157, 173, 133], [263, 466, 388, 387, 386, 385, 384, 398, 362]); UNDER = ([33, 7, 163, 144, 145, 153, 154, 155, 133], [263, 249, 390, 373, 374, 380, 381, 382, 362])
CREASE = ([226, 247, 30, 29, 27, 28, 56, 190, 243], [446, 467, 260, 259, 257, 258, 286, 414, 463]); BONE = ([124, 113, 225, 224, 223, 222, 221, 189, 244], [353, 342, 445, 444, 443, 442, 441, 413, 464])
BAG = ([226, 31, 228, 229, 230, 231, 232, 233, 244], [446, 261, 448, 449, 450, 451, 452, 453, 464])
BROW = ([70, 63, 105, 66, 107, 55, 65, 52, 53, 46], [300, 293, 334, 296, 336, 285, 295, 282, 283, 276])

def model(path):
    vt, f, uv = [], [], {}
    for l in pathlib.Path(path).read_text().splitlines():
        a = l.split()
        if a[:1] == ["vt"]: vt.append((float(a[1]), 1 - float(a[2])))
        elif a[:1] == ["f"]: t = [tuple(int(q) - 1 for q in x.split("/")) for x in a[1:4]]; f.append([q[0] for q in t]); uv.update({q[0]: vt[q[1]] for q in t})
    return np.array([uv[i] for i in range(468)], np.float32), np.array(f, np.int16)

def build(path):
    uv, tri = model(path); mouth = set(UPPER_IN + LOWER_IN); eyes = [set(LID[i] + UNDER[i]) for i in (0, 1)]
    kind = np.array([1 if set(t) <= mouth else 2 if set(t) <= eyes[0] or set(t) <= eyes[1] else 0 for t in tri.tolist()], np.uint8)
    at = lambda i: uv[i] * N; line = lambda l: [tuple(at(i)) for i in l]
    def plane(draw, blur):
        m = Image.new("L", (N, N), 0); draw(ImageDraw.Draw(m)); return np.asarray(m.filter(ImageFilter.GaussianBlur(blur)), np.float32) / 255
    def curve(l, n=10):
        p = np.array(line(l)); o = []
        for i in range(len(p) - 1):
            a, b, c, d = p[max(i - 1, 0)], p[i], p[i + 1], p[min(i + 2, len(p) - 1)]
            for t in np.arange(n) / n: o.append(.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t ** 3))
        return np.array(o + [p[-1]])
    Y, X = np.mgrid[0:N, 0:N].astype(np.float32)
    def spot(c, rx, ry, turn=0., power=1.3):
        dx, dy = X - c[0], Y - c[1]; u = (dx * np.cos(turn) + dy * np.sin(turn)) / rx; v = (-dx * np.sin(turn) + dy * np.cos(turn)) / ry; return np.exp(-(u * u + v * v) * power)
    side = lambda i: 1 if i == 0 else -1 # towards the nose
    P = {}
    P["lips"] = plane(lambda d: (d.polygon(line(UPPER_OUT + UPPER_IN[::-1]), fill=255), d.polygon(line(LOWER_OUT + LOWER_IN[::-1]), fill=255)), 3)
    P["blush"] = np.clip(sum(spot(at(c) + (side(i) * 12, -10), 104, 58, -.38 * side(i)) for i, c in enumerate((50, 280))), 0, 1)
    P["lid"] = np.maximum(plane(lambda d: [d.polygon(line(LID[i] + CREASE[i][::-1]), fill=255) for i in (0, 1)], 4), plane(lambda d: [d.polygon(line(LID[i] + BONE[i][::-1]), fill=120) for i in (0, 1)], 12))
    smoky = plane(lambda d: [(d.polygon(line(LID[i][:6] + BONE[i][:5][::-1]), fill=230), d.polygon(line(UNDER[i] + BAG[i][::-1]), fill=60)) for i in (0, 1)], 13); P["smoky"] = np.clip(smoky * 1.1, 0, 1)
    def liner(wing):
        def d(g):
            for i in (0, 1):
                p = curve(LID[i]); n = len(p); s = -side(i)
                for k, (x, y) in enumerate(p): r = 1.6 + (3.4 + 2.2 * wing) * (1 - k / n) ** 1.1; g.ellipse((x - r, y - r * .9 - r * .35, x + r, y + r * .55), fill=255)
                if wing: x, y = p[0]; g.polygon([(x - s * 16, y - 9), (x - s * 2, y + 4), (x + s * 40, y - 27)], fill=255)
        return plane(d, 1.3)
    P["liner"] = liner(0); P["wing"] = liner(1)
    def lashes(g):
        for i in (0, 1):
            s = -side(i)
            for l, up, long, many in ((LID[i], -1, 21, 26), (UNDER[i], 1, 9, 18)):
                p = curve(l); n = len(p)
                for k in range(many):
                    j = int((k + .5) / many * n * .94); t = 1 - k / many; x, y = p[j]; z = long * (.45 + .55 * np.sin(np.pi * (.25 + .6 * t))) * (.75 if k % 3 == 1 else 1.); lean = s * (.15 + .95 * t); q = [(x + lean * z * a, y + up * z * (a - .28 * a * a)) for a in np.linspace(0, 1, 6)]
                    for a in range(5): g.line([q[a], q[a + 1]], fill=255, width=max(1, int(3.2 - a * .6)))
    P["lashes"] = plane(lashes, .8)
    P["brows"] = plane(lambda d: [d.polygon(line(BROW[i]), fill=255) for i in (0, 1)], 7)
    contour = sum(spot(at(c) + (side(i) * 20, 0), 118, 34, .62 * side(i)) for i, c in enumerate((213, 433))); contour += .8 * sum(spot(at(c), 26, 110, .06 * side(i)) for i, c in enumerate((126, 355))) + .7 * sum(spot(at(c), 74, 92) for c in (54, 284)); P["contour"] = np.clip(contour, 0, 1)
    light = .85 * sum(spot(at(c) + (side(i) * 14, -10), 66, 22, -.5 * side(i)) for i, c in enumerate((117, 346))) + 1.1 * spot(at(197), 13, 96) + .8 * spot(at(0) + (0, -12), 30, 9) + .7 * spot(at(151), 60, 52) + .6 * spot(at(199), 40, 24) + .7 * sum(spot(at(c) + (0, 10), 42, 12) for c in (52, 282)); P["light"] = np.clip(light, 0, 1)
    rng = np.random.default_rng(7); f = Image.new("L", (N, N), 0); g = ImageDraw.Draw(f); zone = sum(spot(at(c), 128, 66) for c in (50, 280)) + .9 * spot(at(195), 60, 60); zone /= zone.max(); k = 0
    while k < 260:
        x, y = rng.uniform(150, N - 150), rng.uniform(300, 720)
        if rng.uniform() > zone[int(y), int(x)] ** 1.4: continue
        r = rng.uniform(1.0, 3.4); g.ellipse((x - r * 1.25, y - r, x + r * 1.25, y + r), fill=int(rng.uniform(60, 220))); k += 1
    P["freckles"] = np.asarray(f.filter(ImageFilter.GaussianBlur(1.6)), np.float32) / 255
    skin = np.ones((N, N), np.float32); skin -= plane(lambda d: d.polygon(line(UPPER_OUT + LOWER_OUT[::-1]), fill=255), 6); skin -= plane(lambda d: [d.polygon(line(CREASE[i] + UNDER[i][::-1]), fill=255) for i in (0, 1)], 6); skin -= P["brows"]; skin -= .8 * sum(spot(at(c), 26, 15) for c in (166, 392)); P["skin"] = np.clip(skin, 0, 1)
    return uv, tri, kind, P

if __name__ == "__main__":
    uv, tri, kind, P = build(sys.argv[1]); planes = (np.stack(list(P.values())) * 255 + .5).astype(np.uint8); fours = [np.moveaxis(planes[i:i + 4], 0, -1).copy() for i in range(0, 12, 4)]
    raw = b"FACE" + struct.pack("<4i", len(uv), len(tri), N, len(planes)) + tri.astype("<i2").tobytes() + kind.tobytes() + uv.astype("<f4").tobytes() + b"".join(f.tobytes() for f in fours); o = zlib.compress(raw, 9); pathlib.Path(sys.argv[2]).write_bytes(o); print(list(P), len(raw), len(o))
    if len(sys.argv) > 3: h = np.concatenate([np.concatenate(list(planes[i:i + 4]), 1) for i in range(0, 12, 4)], 0); Image.fromarray(h).resize((1600, 1200)).save(sys.argv[3])
