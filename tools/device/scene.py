#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""What is put behind somebody, and what is made of the whole picture: on the screen, in the photo, in the film and in the gallery.
Somebody is bust.jpg, hung in front of the pretend camera: nobody, drawn by bust.py. The networks see through a flat drawing, not through this one.

    python3 tools/device/scene.py app.apk out
"""
import subprocess, sys, time
from phone import *

def small(p, crop=None): return subprocess.run(["convert", f"{p}[0]", "-auto-orient", *(["-gravity", "North", "-crop", crop] if crop else []), "+repage", "-resize", "48x48!", "-depth", "8", "rgb:-"], capture_output=True).stdout
def apart(a, b): return sum(abs(x - y) for x, y in zip(a, b)) / max(1, len(a))
VIEW = "90%x45%+0+420" # of the screen, where the picture is
def seen(n, last, least, seconds=45):
    """Waits for the screen to show something else than before, and than the plain picture: a pretend phone paints slowly."""
    at = time.time()
    while True:
        time.sleep(3); p = shot(n, False); s = small(p, VIEW); d = apart(screen, s)
        if d >= least and apart(last, s) > 5 or time.time() - at > seconds: break
    time.sleep(1); p = shot(n, False); s = small(p, VIEW); d = apart(screen, s); show(p, n); print(f"{n}: on the screen after {time.time() - at:.0f} s"); (d < least) and bad.append(f"{n}: does not show on the screen, {d:.1f}"); return s
def light(p, where): r = subprocess.run(["convert", f"{p}[0]", "-auto-orient", "-gravity", "NorthWest", "-crop", where, "+repage", "-resize", "1x1!", "-depth", "8", "rgb:-"], capture_output=True).stdout; return sum(r[:3]) / 3
begin(sys.argv[1]); start("--es mode AUTO --es hevc off --es quality FAST --es style NATURAL --es zoom 1"); time.sleep(7); calm(); screen = last = small(shot("plain"), VIEW); p = photo("plain"); file = small(p) if p else b""
for n in ("NORTH", "STICKER", "BLACK", "CLONES", "GLOW", "PARTY"):
    start(f"--es mode AUTO --es back {n}"); last = seen(f"back-{n}", last, 6, 120 if n == "NORTH" else 45); q = photo(f"back-{n}"); e = apart(file, small(q)) if q else 99; print(n, f"screen {apart(screen, last):.1f}, photo {e:.1f}"); (e < 6) and bad.append(f"{n}: not in the photo, {e:.1f}")
    if n == "BLACK" and q: a = light(q, "8%x30%+0+0"); b = light(q, "20%%x15%%+%d+%d" % tuple(int(x * k) for x, k in zip(map(int, subprocess.run(["identify", "-format", "%w %h\n", f"{q}[0]"], capture_output=True, text=True).stdout.split()), (.35, .4)))); print(f"behind {a:.0f}, somebody {b:.0f}"); (a > 16 or b < 40) and bad.append(f"BLACK: behind {a:.0f}, somebody {b:.0f}")
start("--es mode AUTO --es back NONE")
for n in ("COMIC", "SNOW", "NEON", "HOLO", "GOLD", "FIREWORKS"):
    start(f"--es mode AUTO --es quality FUSION --es trick {n}"); last = seen(f"trick-{n}", last, 3); q = photo(f"trick-{n}"); e = apart(file, small(q)) if q else 99; print(n, f"screen {apart(screen, last):.1f}, photo {e:.1f}"); (e < 3) and bad.append(f"{n}: not in the photo, {e:.1f}")
start("--es mode VIDEO --es trick COMIC --es back SPACE"); time.sleep(8); film("both")
# The two drawers, with each effect tried on what is there.
start("--es mode AUTO --es trick NONE --es back NONE"); time.sleep(4)
if tap("Effects"):
    time.sleep(3); tap("Background"); time.sleep(20); shot("shelf-back"); sh("input swipe 900 1800 150 1800 300"); time.sleep(2); shot("shelf-back-2"); tap("Fun"); time.sleep(8); shot("shelf-fun"); tap("Drawing"); time.sleep(12); shot("shelf-drawing"); tap("Scenery"); time.sleep(12); shot("shelf-scenery"); tap("Snow", False); time.sleep(2); shot("shelf-snow"); sh("input keyevent KEYCODE_BACK"); crash("shelves")
# From the gallery: a plain photo, given another background afterwards.
start("--es mode AUTO --es trick NONE --es back NONE"); time.sleep(5); photo("bare"); start("--es page REVIEW"); time.sleep(5)
if tap("Effects"):
    time.sleep(4); tap("Background"); time.sleep(20); sh("input swipe 900 2000 150 2000 300"); time.sleep(2); tap("Neon"); time.sleep(6); shot("retouch"); had = media("images"); tap("Save"); p = taken("images", had, "retouch"); p and show(p, "retouch-photo"); crash("retouch")
print(notes("people", "scene", "darkroom", ": !")); [bad.append(l) for l in notes("! scene", "! darkroom", "! people").splitlines()]; end("scene")
