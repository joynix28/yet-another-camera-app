#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""What is put behind somebody, and what is made of the whole picture: on the screen, in the photo, in the film and in the gallery.
Somebody is the drawing of face.py, hung in front of the pretend camera.

    python3 tools/device/scene.py app.apk out
"""
import pathlib, subprocess, sys, time
from phone import *

def small(p, crop=None): return subprocess.run(["convert", f"{p}[0]", "-auto-orient", *(["-gravity", "North", "-crop", crop] if crop else []), "+repage", "-resize", "48x48!", "-depth", "8", "rgb:-"], capture_output=True).stdout
def apart(a, b): return sum(abs(x - y) for x, y in zip(a, b)) / max(1, len(a))
VIEW = "90%x45%+0+420" # of the screen, where the picture is
begin(sys.argv[1]); start("--es mode AUTO --es hevc off --es quality FAST --es style NATURAL --es zoom 1"); time.sleep(7); calm(); screen = small(shot("plain"), VIEW); p = photo("plain"); file = small(p) if p else b""
for n in ("NORTH", "STICKER", "GLOW", "BLACK", "CLONES", "PARTY"):
    start(f"--es mode AUTO --es back {n}"); time.sleep(9 if n == "NORTH" else 6); d = apart(screen, small(shot(f"back-{n}"), VIEW)); q = photo(f"back-{n}"); e = apart(file, small(q)) if q else 99; print(n, f"screen {d:.1f}, photo {e:.1f}"); (d < 6) and bad.append(f"{n}: does not show on the screen, {d:.1f}"); (e < 6) and bad.append(f"{n}: not in the photo, {e:.1f}")
start("--es mode AUTO --es back NONE")
for n in ("COMIC", "SNOW", "NEON", "HOLO", "GOLD", "FIREWORKS"):
    start(f"--es mode AUTO --es quality FUSION --es trick {n}"); time.sleep(6); d = apart(screen, small(shot(f"trick-{n}"), VIEW)); q = photo(f"trick-{n}"); e = apart(file, small(q)) if q else 99; print(n, f"screen {d:.1f}, photo {e:.1f}"); (d < 3) and bad.append(f"{n}: does not show on the screen, {d:.1f}"); (e < 3) and bad.append(f"{n}: not in the photo, {e:.1f}")
start("--es mode VIDEO --es trick COMIC --es back SPACE"); time.sleep(8); film("both")
# The two drawers, with each effect tried on what is there.
start("--es mode AUTO --es trick NONE --es back NONE"); time.sleep(4)
if tap("Effects"):
    time.sleep(3); tap("Background"); time.sleep(20); shot("shelf-back"); sh("input swipe 900 1800 150 1800 300"); time.sleep(2); shot("shelf-back-2"); tap("Fun"); time.sleep(8); shot("shelf-fun"); tap("Drawing"); time.sleep(12); shot("shelf-drawing"); tap("Scenery"); time.sleep(12); shot("shelf-scenery"); tap("Snow", False); time.sleep(2); shot("shelf-snow"); sh("input keyevent KEYCODE_BACK"); crash("shelves")
start("--es mode AUTO --es trick NONE --es back NONE"); sh("mkdir -p /sdcard/DCIM/Camera"); adb("push", str(pathlib.Path(__file__).with_name("doll.png")), "/sdcard/DCIM/Camera/doll.png"); sh("content call --method scan_volume --uri content://media --arg external_primary"); time.sleep(4); start("--es page REVIEW"); time.sleep(5)
if tap("Effects"):
    time.sleep(4); tap("Background"); time.sleep(20); tap("Neon"); time.sleep(4); shot("retouch"); had = media("images"); tap("Save"); p = taken("images", had, "retouch"); p and show(p, "retouch-photo"); crash("retouch")
print(notes("people", "scene", "darkroom", ": !")); [bad.append(l) for l in notes("! scene", "! darkroom", "! people").splitlines()]; end("scene")
