#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The search for hidden things, on an emulator that hides nothing: alone, then with Shizuku. What counts is that it ends, says so, and leaves a camera that works.

    python3 tools/device/hunt.py app.apk out [shizuku.apk]
"""
import base64, pathlib, re, subprocess, sys, time

APP = "io.github.joynix28.camera"; SHIZUKU = "moe.shizuku.privileged.api"; apk, out = sys.argv[1], pathlib.Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True); bad = []; other = sys.argv[3] if len(sys.argv) > 3 and pathlib.Path(sys.argv[3]).exists() else None
def adb(*a, **k): return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=180, errors="replace", **k).stdout
def sh(c): return adb("shell", c)
def shot(n): (out / f"{n}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
def show(n):
    """A small copy in the text of the run: it can be looked at when no branch keeps the pictures."""
    subprocess.run(["convert", str(out / f"{n}.png"), "-resize", "360x", "-quality", "45", "/tmp/s.jpg"]); print("PIC", n, base64.b64encode(pathlib.Path("/tmp/s.jpg").read_bytes()).decode())
def journal(): return adb("logcat", "-d", "-s", "Journal:I", "-v", "time")
def start(*extra): sh(f"am start -W -n {APP}/.ui.MainActivity " + " ".join(extra))
def crash(n):
    c = adb("logcat", "-d", "-b", "crash")
    if APP in c: bad.append(f"{n}: crash"); print(c[:6000]); adb("logcat", "-b", "crash", "-c")
def tap(text):
    sh("uiautomator dump /sdcard/ui.xml"); m = re.search(r'(?:text|content-desc)="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', sh("cat /sdcard/ui.xml"))
    if m: a = list(map(int, m.groups())); sh(f"input tap {(a[0] + a[2]) // 2} {(a[1] + a[3]) // 2}")
    return bool(m)
def photos(): return [l for l in sh("content query --uri content://media/external/images/media --projection _display_name:width:height").splitlines() if "Row" in l]
def search(name, most=420):
    adb("logcat", "-c"); start("--es hunt 1"); time.sleep(6); shot(f"unlock-{name}-going"); from_ = time.time(); done = None
    while time.time() - from_ < most and not done: time.sleep(4); done = re.search(r"hunt: over, (\d+) found", journal())
    print(name, done and done.group(0), f"{time.time() - from_:.0f} s"); print("\n".join(l.split("Journal", 1)[1] for l in journal().splitlines() if "hunt" in l or "shizuku" in l or "helper" in l or ": !" in l)); shot(f"unlock-{name}"); crash(name)
    if not done: bad.append(f"search {name}: never ends")
    n = len(re.findall("first picture", journal())); start("--es mode AUTO --es page CAMERA"); time.sleep(7)
    if len(re.findall("first picture", journal())) <= n: bad.append(f"search {name}: no picture afterwards"); shot(f"unlock-{name}-black")

adb("wait-for-device"); print(adb("install", "-r", "-g", apk)); sh("settings put global hide_error_dialogs 1"); sh("svc power stayon true"); start("--es mode AUTO"); time.sleep(8)
d = sh("dumpsys media.camera"); (out / "dump.txt").write_text(d); i = d.find("is open. Client instance dump"); print("---- dump, the camera in use"); print(d[max(0, i - 200):i + 9000]); j = d.find("== Vendor tags"); print("---- vendor tags"); print(d[j:j + 1200])
search("alone")
# What was found is used by the app itself: the photo has every point.
n = len(photos()); start("--es mode HIRES"); time.sleep(6); shot("whole"); sh("input keyevent KEYCODE_CAMERA"); got = []
for _ in range(30): # the pretend phone is sometimes three times slower than the day before
    time.sleep(2); got = photos()[n:]
    if got: break
print("whole sensor", got); print("\n".join(l.split("Journal", 1)[1] for l in journal().splitlines()[-14:]))
if not any("2560" in l and "1920" in l for l in got): bad.append(f"whole sensor: {got}")
if other:
    print(adb("install", "-r", "-g", other)); sh(f"pm grant {APP} moe.shizuku.manager.permission.API_V23"); lib = sh(f"pm path {SHIZUKU}").strip().splitlines()[0].replace("package:", "").replace("base.apk", "lib/x86_64/libshizuku.so"); sh(f"am start -W -n {SHIZUKU}/moe.shizuku.manager.MainActivity"); time.sleep(4); shot("shizuku"); print(sh(lib)[-1500:]); time.sleep(5)
    sh(f"am force-stop {APP}"); start("--es mode AUTO"); time.sleep(5); search("shizuku")
    # The lesson: another camera app is watched while it works.
    cam = next((p for p in ("com.android.camera2", "com.google.android.GoogleCamera", "com.android.camera") if p in sh("pm list packages")), None); print("other camera", cam)
    if cam:
        for p in ("CAMERA", "RECORD_AUDIO", "ACCESS_FINE_LOCATION", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO"): sh(f"pm grant {cam} android.permission.{p}")
        # Its first screens are questions: answered once, before the lesson.
        sh(f"am start -W -a android.media.action.STILL_IMAGE_CAMERA -p {cam}"); time.sleep(6)
        for _ in range(3): (tap("NEXT") or tap("Next")) and time.sleep(3)
        sh("input keyevent KEYCODE_HOME"); time.sleep(2)
        adb("logcat", "-c"); start("--es learn 1"); time.sleep(6); shot("lesson-0"); sh(f"am start -W -a android.media.action.STILL_IMAGE_CAMERA -p {cam}"); time.sleep(12); shot("lesson-1"); start("--es page SETTINGS"); time.sleep(3); shot("lesson-2"); time.sleep(20); l = re.search(r"learnt: (\d+) sessions", journal()); print("lesson", l and l.group(0)); crash("lesson")
        if not l or int(l[1]) < 1: bad.append("lesson: nothing seen"); print(journal()[-3000:])
adb("root"); time.sleep(4); adb("wait-for-device")
for f in ("hunt.txt", "hunt.seen", "hunt.ways"): t = sh(f"cat /data/data/{APP}/files/{f}"); (out / f).write_text(t); print(f"---- {f}, {len(t)} letters"); print(t[:7000]); print("...", t[-2500:] if len(t) > 9500 else "")
for n in ("whole", "unlock-alone", "unlock-shizuku", "lesson-0", "lesson-1", "lesson-2"):
    if (out / f"{n}.png").exists(): show(n)
print("\n".join(bad) or "all good"); sys.exit(1 if bad else 0)
