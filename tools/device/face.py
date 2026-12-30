#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""A face in front of the lens: found, made up and dressed, on the screen, in the photo, in the film and in the gallery.
The face is a drawing of ours, doll.png, hung in front of the pretend camera: see .github/workflows/build.yml.

    python3 tools/device/face.py app.apk out
"""
import pathlib, subprocess, sys, time
from phone import *

def rose(p):
    """How much of a picture has the pink of the lipstick that was asked, in thousandths: nothing else in the scene has it."""
    r = subprocess.run(["convert", f"{p}[0]", "-resize", "480x", "-depth", "8", "rgb:-"], capture_output=True).stdout; n = len(r) // 3; return 1000 * sum(1 for i in range(0, n * 3, 3) if r[i] > 150 and r[i] - r[i + 1] > 95 and r[i + 2] - r[i + 1] > 25) / max(1, n)
LIPS = "glam=NONE,stick=6,glamK=1"
begin(sys.argv[1]); start("--es mode AUTO --es hevc off --es quality FAST --es style NATURAL --es zoom 1"); time.sleep(7); calm(); base = rose(shot("plain"))
start(f"--es mode AUTO --es wear {LIPS}"); time.sleep(9); calm(); now = rose(shot("lipstick")); print("pink on the screen", base, now); print(notes("face", "mirror"))
found = "faces 1 in" in journal() or "faces 2 in" in journal()
if not found: bad.append("no face found in the viewfinder")
elif now < base + 1: bad.append(f"lipstick: does not show on the screen, {base:.1f} then {now:.1f}")
p = photo("lipstick")
if p: k = rose(p); print("pink in the photo", k); (found and k < .8) and bad.append(f"lipstick: not in the photo, {k:.1f}")
for n, w in [("glam", "glam=GLAM,worn=ROUND,faceTeeth=.6"), ("cat", "glam=SOFT,worn=CAT,iris=3"), ("year", "glam=GOLD,worn=YEAR"), ("tiger", "glam=NONE,worn=TIGER"), ("shape", "faceSlim=1,faceEyes=1,faceNose=.8,faceLips=.8,faceSmile=1")]:
    start(f"--es mode AUTO --es quality FUSION --es wear {w}"); time.sleep(5); shot(n); photo(n)
start(f"--es mode PORTRAIT --es fstop 1.4 --es face 1 --es wear {LIPS}"); time.sleep(8); shot("portrait"); photo("portrait")
start(f"--es mode VIDEO --es face 0 --es wear {LIPS}"); time.sleep(6); f = film("film")
if f: k = rose(f); print("pink in the film", k); (found and k < .8) and bad.append(f"lipstick: not in the film, {k:.1f}")
# The shelves, with each look tried on the face that is there.
start("--es mode AUTO --es wear glam=NONE"); time.sleep(4)
if tap("Effects"):
    time.sleep(3); tap("Face"); time.sleep(1); tap("Make-up"); time.sleep(8); shot("shelf-makeup"); tap("Fresh"); time.sleep(2); shot("shelf-fresh"); tap("Accessories"); time.sleep(3); shot("shelf-worn"); tap("Aviator"); time.sleep(2); shot("shelf-aviator"); sh("input swipe 900 1700 200 1700 300"); tap("Shape"); time.sleep(1); shot("shelf-shape"); sh("input keyevent KEYCODE_BACK"); crash("shelves")
# From the gallery: the drawing itself, sharp, made up afterwards.
start("--es mode AUTO --es wear glam=NONE"); sh("mkdir -p /sdcard/DCIM/Camera"); adb("push", str(pathlib.Path(__file__).with_name("doll.png")), "/sdcard/DCIM/Camera/doll.png"); sh("content call --method scan_volume --uri content://media --arg external_primary"); time.sleep(4); start("--es page REVIEW"); time.sleep(5); shot("review")
if tap("Effects"):
    time.sleep(4); tap("Face"); time.sleep(1); tap("Make-up"); time.sleep(6); tap("Fresh"); time.sleep(3); shot("retouch"); had = media("images"); tap("Save"); p = taken("images", had, "retouch"); p and show(p, "retouch-photo"); crash("retouch")
print(notes("face", "mirror", ": !")); [bad.append(l) for l in notes("! mirror", "! faces").splitlines()]; end("face")
