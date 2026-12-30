#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Nobody at all, but round, lit and in front of a room: what the networks take for somebody. Drawn here, ray by ray, from a few balls."""
import sys, numpy as np
from scipy.ndimage import gaussian_filter, zoom
W, H = 720, 960
def ball(p, c, r): q = (p - np.array(c, np.float32)) / np.array(r, np.float32); k0 = np.linalg.norm(q, axis=-1); k1 = np.linalg.norm(q / np.array(r, np.float32), axis=-1); return k0 * (k0 - 1) / np.maximum(k1, 1e-6)
def stick(p, a, b, r, r2=None):
    a = np.array(a, np.float32); b = np.array(b, np.float32); pa = p - a; ba = b - a; h = np.clip(pa @ ba / (ba @ ba), 0, 1); return np.linalg.norm(pa - h[..., None] * ba, axis=-1) - (r + (0 if r2 is None else (r2 - r) * h))
def join(a, b, k): h = np.maximum(k - np.abs(a - b), 0) / k; return np.minimum(a, b) - h * h * k * .25
def cut(a, b, k): h = np.maximum(k - np.abs(-b - a), 0) / k; return np.maximum(a, -b) + h * h * k * .25
def flat(p): q = p.copy(); q[..., 0] = np.abs(q[..., 0]); return q
def skin(p):
    q = flat(p); d = join(ball(p, (0, .38, -.05), (.60, .78, .70)), ball(p, (0, -.06, .10), (.44, .56, .54)), .25)
    d = join(d, ball(p, (0, -.42, .42), (.17, .13, .14)), .22) # chin
    d = join(d, ball(q, (.33, .05, .40), (.17, .15, .16)), .25) # cheeks
    d = join(d, ball(p, (0, .60, .55), (.36, .10, .12)), .25) # brow
    d = cut(d, ball(q, (.225, .37, .70), (.15, .10, .13)), .12)
    d = join(d, stick(p, (0, .42, .60), (0, .12, .76), .055, .085), .10); d = join(d, ball(q, (.075, .09, .70), (.055, .045, .07)), .05)
    d = join(d, ball(p, (0, -.135, .60), (.16, .035, .06)), .05); d = join(d, ball(p, (0, -.215, .59), (.13, .045, .06)), .05); d = cut(d, ball(p, (0, -.172, .67), (.17, .010, .05)), .02)
    d = join(d, ball(q, (.60, .24, -.08), (.07, .17, .11)), .05)
    return join(d, stick(p, (0, -.30, -.12), (0, -1.15, -.18), .30, .36), .16)
def lid(p): q = flat(p); return ball(q, (.225, .37, .515), (.135, .125, .125))
def hair(p):
    q = flat(p); w = .012 * np.sin(p[..., 0] * 60 + 4 * np.sin(p[..., 1] * 5)) + .02 * np.sin(p[..., 0] * 17 + p[..., 2] * 9)
    d = cut(ball(p, (0, .52, -.14), (.72, .80, .78)), ball(p, (.04, .02, .72), (.50, .86, .60)), .08); d = join(d, stick(q, (.62, .45, -.10), (.70, -1.05, -.05), .17, .20), .2); d = join(d, ball(p, (0, -.35, -.55), (.68, 1.0, .30)), .2); return d + w
def cloth(p):
    q = flat(p); w = .015 * np.sin(p[..., 0] * 9 + 3 * np.sin(p[..., 1] * 4)) + .01 * np.sin(p[..., 1] * 13 + p[..., 0] * 5)
    d = join(ball(p, (0, -2.35, -.22), (1.02, 1.25, .56)), stick(q, (.25, -1.18, -.22), (1.08, -1.42, -.22), .24, .30), .30); d = join(d, stick(q, (1.12, -1.45, -.20), (1.34, -3.2, .05), .31, .27), .2); return cut(d, ball(p, (0, -.98, .12), (.36, .34, .55)), .08) + w
PARTS = (skin, hair, cloth, lid)
def all_(p): return np.min(np.stack([f(p) for f in PARTS]), 0)
def room(rng):
    y, x = np.mgrid[0:H, 0:W].astype(np.float32); a = np.stack([.62 + .10 * x / W, .58 + .06 * x / W, .52 + .02 * x / W], -1) * (1 - .25 * y[..., None] / H)
    for _ in range(26):
        u, v = rng.uniform(0, W), rng.uniform(0, H); w, h = rng.uniform(20, 150), rng.uniform(40, 260); a[(np.abs(x - u) < w / 2) & (np.abs(y - v) < h / 2)] = rng.uniform(.12, .95) * np.array([1, rng.uniform(.75, 1.05), rng.uniform(.55, 1.05)])
    a[int(H * .82):] = a[int(H * .82):] * .4 + np.array([.36, .26, .18]) * .5; return np.stack([gaussian_filter(a[..., k], 11) for k in range(3)], -1)
def draw(turn=.25, seed=3):
    rng = np.random.default_rng(seed); y, x = np.mgrid[0:H, 0:W].astype(np.float32); f = 2.9; d = np.stack([(x - W / 2) / H * 2, -(y - H * .5) / H * 2, np.full_like(x, -f)], -1); d /= np.linalg.norm(d, axis=-1, keepdims=True); o = np.array([0, -.52, 5.4], np.float32)
    ca, sa = np.cos(turn), np.sin(turn); R = np.array([[ca, 0, -sa], [0, 1, 0], [sa, 0, ca]], np.float32); d = (d @ R.T).astype(np.float32); o = (R @ o).astype(np.float32)
    t = np.full(x.shape, 3.2, np.float32); live = np.ones(x.shape, bool)
    for _ in range(90):
        p = o + d[live] * t[live][:, None]; s = all_(p); t[live] += s * .7; l = live.copy(); l[live] = (s > .002) & (t[live] < 9); live = l
        if not live.any(): break
    hit = t < 8; p = o + d[hit] * t[hit][:, None]; e = .004; n = np.stack([all_(p + np.array(v, np.float32) * e) - all_(p - np.array(v, np.float32) * e) for v in np.eye(3)], -1); n /= np.linalg.norm(n, axis=-1, keepdims=True) + 1e-6
    ds = np.stack([g(p) for g in PARTS]); who = ds.argmin(0); lum = lambda v: np.array(v, np.float32) / np.linalg.norm(v); key = R @ lum((-.7, .75, .85)); fill = R @ lum((.9, .1, .7)); rim = R @ lum((.6, .5, -.8))
    # Shade: from the lamp, and in the folds.
    sh = np.ones(len(p), np.float32); u = np.full(len(p), .06, np.float32)
    for _ in range(28): q = all_(p + n * .02 + key * u[:, None]); sh = np.minimum(sh, np.clip(q * 9 / u, 0, 1)); u += np.clip(q, .02, .25)
    ao = np.ones(len(p), np.float32)
    for k in (.05, .12, .25): ao -= np.clip(k - all_(p + n * k), 0, 1) * (.9 / k) * .28
    ao = np.clip(ao, .15, 1); q = np.abs(p[:, 0]); col = np.zeros((len(p), 3), np.float32)
    sk = np.array([.80, .56, .44]) * (1 + .05 * np.sin(p[:, :1] * 23 + p[:, 1:2] * 31) * np.sin(p[:, 1:2] * 19)); cheek = np.exp(-((q - .34) ** 2 + (p[:, 1] - .04) ** 2) / .022)[:, None] * (p[:, 2:] > .2); sk = sk * (1 - cheek * np.array([.0, .20, .16]))
    lips = (np.abs(p[:, 0]) < .20) & (np.abs(p[:, 1] + .175) < .078 - .9 * p[:, 0] ** 2) & (p[:, 2] > .3); sk[lips] = (.62, .26, .25); brow = (np.abs(q - .23) < .16) & (np.abs(p[:, 1] - .565 + .5 * (q - .25) ** 2) < .032) & (p[:, 2] > .2); sk[brow] = (.20, .12, .08)
    col[who == 0] = sk[who == 0]; col[who == 1] = np.array([.17, .10, .06]) * (1 + .35 * np.sin(p[who == 1][:, :1] * 70 + 5 * np.sin(p[who == 1][:, 1:2] * 6))); col[who == 2] = np.array([.16, .28, .50]) * (1 + .12 * np.sin(p[who == 2][:, :1] * 90) * np.sin(p[who == 2][:, 1:2] * 90))
    c = np.stack([np.sign(p[:, 0]) * .225 - .012, np.full(len(p), .37)], -1); r = np.linalg.norm(p[:, :2] - c, axis=1); eye = np.where((r < .026)[:, None], .02, np.where((r < .058)[:, None], np.array([.22, .33, .30]), np.array([.80, .78, .75]))); shut = np.abs(p[:, 1] - .37) > .052 - 2.0 * (q - .225) ** 2; eye[shut] = (.66, .44, .35); col[who == 3] = eye[who == 3]
    dif = np.clip(n @ key, 0, 1) * sh; wrap = np.clip((n @ key + .35) / 1.35, 0, 1) * (.35 + .65 * sh); L = np.where((who == 0)[:, None], np.stack([wrap, wrap * .55 + dif * .45, wrap * .4 + dif * .6], -1), dif[:, None]) * np.array([1.05, 1., .94]) * 1.05
    L += (.30 * ao * (.6 + .4 * n[:, 1]) + .22 * ao * np.clip(n @ fill, 0, 1))[:, None] * np.array([.92, .97, 1.08]) + (.35 * np.clip(n @ rim, 0, 1) ** 2)[:, None]; view = -(d[hit]); half = key + view; half /= np.linalg.norm(half, axis=1, keepdims=True); sp = np.clip((n * half).sum(1), 0, 1); shine = np.where(who == 0, .10 * sp ** 24, np.where(who == 1, .16 * sp ** 14, np.where(who == 3, .6 * sp ** 90, .02))) * sh
    img = room(rng) ** 2.0 * .8; img[hit] = col ** 1.35 * L * 1.15 + shine[:, None]; a = np.stack([gaussian_filter(img[..., k], .8) for k in range(3)], -1); a = np.clip(a, 0, 1.4); a = a * (1 + a / 2.2) / (1 + a) * 1.25; a = np.clip(a, 0, 1) ** (1 / 2.1); a += rng.normal(0, .008, (H, W, 1)); return (np.clip(a, 0, 1) * 255).astype(np.uint8), hit
if __name__ == "__main__":
    from PIL import Image
    a, hit = draw(float(sys.argv[2]) if len(sys.argv) > 2 else .25); Image.fromarray(a).save(sys.argv[1]); print(a.shape, hit.mean())
