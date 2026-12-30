#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""A face in front of the lens: found, made up and dressed, on the screen, in the photo, in the film and in the gallery.
The face is a drawing of ours, doll.png, hung in front of the pretend camera: see .github/workflows/build.yml.

    python3 tools/device/face.py app.apk out
"""
import base64, pathlib, re, subprocess, sys, time

APP = "io.github.joynix28.camera"; apk, out = sys.argv[1], pathlib.Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True); bad = []
def adb(*a, **k): return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=180, errors="replace", **k).stdout
def sh(c): return adb("shell", c)
def show(p, n):
    """A small copy in the text of the run: it can be looked at when no branch keeps the pictures."""
    subprocess.run(["convert", f"{p}[0]", "-auto-orient", "-resize", "300x", "-quality", "50", "/tmp/s.jpg"]); print("PIC", n, base64.b64encode(pathlib.Path("/tmp/s.jpg").read_bytes()).decode())
def shot(n, seen=True):
    (out / f"face-{n}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
    if seen: show(out / f"face-{n}.png", n)
def journal(): return adb("logcat", "-d", "-s", "Journal:I", "-v", "time")
def start(*extra): sh(f"am start -W -n {APP}/.ui.MainActivity " + " ".join(extra))
def crash(n):
    c = adb("logcat", "-d", "-b", "crash")
    if APP in c: bad.append(f"{n}: crash"); print(c[:6000]); adb("logcat", "-b", "crash", "-c")
def media(kind): return [re.search(r"_display_name=([^,\s]+)", l).group(1) for l in sh(f"content query --uri content://media/external/{kind}/media --projection _display_name:is_pending").splitlines() if "Row" in l and "is_pending=0" in l]
def taken(kind, had, n):
    """The new file, on this computer."""
    for _ in range(30):
        new = [x for x in media(kind) if x not in had]
        if new: adb("pull", f"/sdcard/DCIM/Camera/{new[-1]}", str(out / new[-1])); return out / new[-1]
        time.sleep(2)
    bad.append(f"{n}: nothing saved"); return None
def tap(text):
    for _ in range(4):
        sh("uiautomator dump /sdcard/ui.xml"); m = re.search(r'(?:text|content-desc)="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', sh("cat /sdcard/ui.xml"))
        if m: a = list(map(int, m.groups())); sh(f"input tap {(a[0] + a[2]) // 2} {(a[1] + a[3]) // 2}"); return True
        time.sleep(1)
    bad.append(f"no button {text}"); return False
def rose(p):
    """How much of a picture has the pink of the lipstick that was asked, in thousandths: nothing else in the scene has it."""
    r = subprocess.run(["convert", f"{p}[0]", "-resize", "480x", "-depth", "8", "rgb:-"], capture_output=True).stdout; n = len(r) // 3; return 1000 * sum(1 for i in range(0, n * 3, 3) if r[i] > 150 and r[i] - r[i + 1] > 95 and r[i + 2] - r[i + 1] > 25) / max(1, n)

LIPS = "glam=NONE,stick=6,glamK=1"
adb("wait-for-device"); print(adb("install", "-r", "-g", apk)); sh("settings put global hide_error_dialogs 1"); sh("svc power stayon true"); adb("logcat", "-G", "16M"); adb("logcat", "-c"); adb("logcat", "-b", "crash", "-c")
start("--es mode AUTO --es hevc off --es quality FAST --es style NATURAL --es zoom 1"); time.sleep(7); shot("plain"); base = rose(out / "face-plain.png")
start(f"--es mode AUTO --es wear {LIPS}"); time.sleep(9); shot("lipstick"); now = rose(out / "face-lipstick.png"); print("pink on the screen", base, now); print("\n".join(l.split("Journal", 1)[1] for l in journal().splitlines() if "face" in l or "mirror" in l))
found = "faces 1 in" in journal() or "faces 2 in" in journal()
if not found: bad.append("no face found in the viewfinder")
elif now < base + 1: bad.append(f"lipstick: does not show on the screen, {base:.1f} then {now:.1f}")
had = media("images"); sh("input keyevent KEYCODE_CAMERA"); p = taken("images", had, "lipstick")
if p: show(p, "lipstick-photo"); k = rose(p); print("pink in the photo", k); (found and k < .8) and bad.append(f"lipstick: not in the photo, {k:.1f}")
crash("lipstick")
for n, w in [("glam", "glam=GLAM,worn=ROUND,faceTeeth=.6"), ("cat", "glam=SOFT,worn=CAT,iris=3"), ("year", "glam=GOLD,worn=YEAR"), ("tiger", "glam=NONE,worn=TIGER"), ("shape", "faceSlim=1,faceEyes=1,faceNose=.8,faceLips=.8,faceSmile=1")]:
    start(f"--es mode AUTO --es quality FUSION --es wear {w}"); time.sleep(5); shot(n); had = media("images"); sh("input keyevent KEYCODE_CAMERA"); p = taken("images", had, n); p and show(p, f"{n}-photo"); crash(n)
start(f"--es mode PORTRAIT --es fstop 1.4 --es face 1 --es wear {LIPS}"); time.sleep(6); shot("portrait"); had = media("images"); sh("input keyevent KEYCODE_CAMERA"); p = taken("images", had, "portrait"); p and show(p, "portrait-photo"); crash("portrait")
start(f"--es mode VIDEO --es face 0 --es wear {LIPS}"); time.sleep(6); had = media("video"); sh("input keyevent KEYCODE_CAMERA"); time.sleep(6); shot("filming"); sh("input keyevent KEYCODE_CAMERA"); p = taken("video", had, "film")
if p:
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", "2", "-i", str(p), "-frames:v", "1", "/tmp/f.png"]); show("/tmp/f.png", "film"); k = rose("/tmp/f.png"); print("pink in the film", k); (found and k < .8) and bad.append(f"lipstick: not in the film, {k:.1f}")
crash("film")
# The shelves, with each look tried on the face that is there.
start("--es mode AUTO --es wear glam=NONE")
if tap("Effects"):
    time.sleep(3); tap("Face"); time.sleep(1); tap("Make-up"); time.sleep(6); shot("shelf-makeup"); tap("Smoky"); time.sleep(2); shot("shelf-smoky"); tap("Accessories"); time.sleep(3); shot("shelf-worn"); tap("Aviator"); time.sleep(2); shot("shelf-aviator"); tap("Eyes and smile"); time.sleep(1); shot("shelf-eyes"); tap("Shape"); time.sleep(1); shot("shelf-shape"); sh("input keyevent KEYCODE_BACK"); crash("shelves")
# From the gallery: the drawing itself, sharp, made up afterwards.
start("--es mode AUTO --es wear glam=NONE"); sh("mkdir -p /sdcard/DCIM/Camera"); adb("push", str(pathlib.Path(__file__).with_name("doll.png")), "/sdcard/DCIM/Camera/doll.png"); sh("content call --method scan_volume --uri content://media --arg external_primary"); time.sleep(4); start("--es page REVIEW"); time.sleep(5); shot("review")
if tap("Effects"):
    time.sleep(4); tap("Face"); time.sleep(1); tap("Make-up"); time.sleep(5); tap("Pop"); time.sleep(3); shot("retouch"); had = media("images"); tap("Save"); p = taken("images", had, "retouch"); p and show(p, "retouch-photo"); crash("retouch")
print("\n".join(l.split("Journal", 1)[1] for l in journal().splitlines() if "face" in l or "mirror" in l or ": !" in l)); [bad.append(l.split("Journal", 1)[1]) for l in journal().splitlines() if "! mirror" in l or "! faces" in l]
(out / "result-face.txt").write_text("\n".join(bad) or "all good"); print("\n".join(bad) or "all good"); sys.exit(1 if bad else 0)
