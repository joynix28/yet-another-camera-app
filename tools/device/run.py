#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Drives the APK on an emulator with its two pretend cameras: every mode, a photo or a film in each, a picture of each step.

    python3 tools/device/run.py app.apk out
"""
import pathlib, re, subprocess, sys, time

APP = "io.github.joynix28.camera"; apk, out = sys.argv[1], pathlib.Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True); bad = []
def adb(*a, **k): return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=120, **k).stdout
def sh(c): return adb("shell", c)
def shot(n): (out / f"{n}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
def alive(n):
    crash = adb("logcat", "-d", "-b", "crash")
    if APP in crash: bad.append(f"{n}: crash"); (out / f"crash-{n}.txt").write_text(crash); adb("logcat", "-b", "crash", "-c")
def media(kind): return [l for l in sh(f"content query --uri content://media/external/{kind}/media --projection _display_name:_size:width:height:is_pending").splitlines() if "Row" in l]
def fresh(kind, n):
    # The emulator is sometimes three times slower than the day before: what counts is that the photo comes.
    for _ in range(12):
        got = media(kind)[n:]
        if got: return got
        time.sleep(2)
    return []
def start(*extra): sh(f"am start -W -n {APP}/.ui.MainActivity " + " ".join(extra))
def tap(text):
    for _ in range(4):
        sh("uiautomator dump /sdcard/ui.xml"); x = sh("cat /sdcard/ui.xml")
        m = re.search(r'(?:text|content-desc)="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        if m: a = list(map(int, m.groups())); sh(f"input tap {(a[0] + a[2]) // 2} {(a[1] + a[3]) // 2}"); return True
        time.sleep(1)
    (out / f"missing-{re.sub('[^a-zA-Z]', '_', text)}.xml").write_text(x); bad.append(f"no button {text}"); return False
def tone(name):
    """The mean colour of the viewfinder, in the middle of a picture of the screen."""
    try: return [int(v) for v in subprocess.run(["convert", str(out / f"{name}.png"), "-gravity", "North", "-crop", "60%x30%+0+400", "-resize", "1x1!", "-format", "%[fx:int(255*r)] %[fx:int(255*g)] %[fx:int(255*b)]", "info:"], capture_output=True, text=True).stdout.split()]
    except OSError: return []
def words(): sh("uiautomator dump /sdcard/ui.xml"); return sh("cat /sdcard/ui.xml")
def slide(name):
    """Drags the slider of that name to the right, then back to its middle: the number has to follow."""
    x = words(); m = re.search(r'text="' + re.escape(name) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
    if not m: bad.append(f"no slider {name}"); return
    y = (int(m[2]) + int(m[4])) // 2; dp = w / 411.4; middle = int((130 + 411.4 - 70) / 2 * dp); sh(f"input swipe {middle} {y} {int(w * .78)} {y} 500"); time.sleep(1); shot(f"slider-{name}"); far = re.findall(r'text="(\+\d+)"', words()); sh(f"input swipe {int(w * .78)} {y} {middle} {y} 700"); time.sleep(1); back = re.findall(r'text="(\+\d+)"', words()); print("slider", name, far, back)
    if not far: bad.append(f"slider {name}: does not move")
    if back: bad.append(f"slider {name}: does not find zero again")

adb("wait-for-device"); sh("settings put global window_animation_scale 1"); print(adb("install", "-r", "-g", apk)); sh("settings put global hide_error_dialogs 1"); sh("am force-stop com.google.android.apps.nexuslauncher"); sh("svc power stayon true"); adb("logcat", "-G", "16M"); adb("logcat", "-c"); adb("logcat", "-b", "crash", "-c")
w, h = map(int, re.search(r"(\d+)x(\d+)", sh("wm size")).groups()); start("--es mode AUTO --es hevc off"); time.sleep(6); shot("00-photo"); alive("start")
for mode, wait, kind in [("DUO", 8, "video"), ("AUTO", 4, "images"), ("NIGHT", 14, "images"), ("PORTRAIT", 14, "images"), ("SCAN", 8, "images"), ("TRAILS", 16, "images"), ("HIRES", 8, "images"), ("PRO", 5, "images"), ("VIDEO", 6, "video"), ("LAPSE", 6, "video"), ("CINEMA", 6, "video"), ("DUO", 8, "video"), ("SLOW", 4, "video")]:
    start(f"--es mode {mode}"); time.sleep(4); shot(f"mode-{mode}"); n = len(media(kind))
    sh("input keyevent KEYCODE_CAMERA"); time.sleep(wait)
    if kind == "video": shot(f"mode-{mode}-filming"); sh("input keyevent KEYCODE_CAMERA"); time.sleep(4)
    got = media(kind)[n:] if mode in ("HIRES", "SLOW") else fresh(kind, n); print(mode, got); alive(mode)
    if not got and mode not in ("HIRES", "SLOW"): bad.append(f"{mode}: nothing saved"); shot(f"mode-{mode}-nothing")
# Never a black screen: the camera changes view again and again, then parts of the app go silent on purpose, and a picture must still come.
def pictures(): return len(re.findall(r"Journal\s*\(\s*\d+\): first picture", adb("logcat", "-d", "-s", "Journal:I", "-v", "time")))
def comes(what, n, most=30):
    for _ in range(most // 2):
        if pictures() > n: return True
        time.sleep(2)
    bad.append(f"{what}: black screen"); shot("black-" + re.sub("[^a-z0-9]", "-", what.lower())); return False
for i in range(8):
    n = pictures(); start("--es mode " + ("VIDEO" if i % 2 else "AUTO") + " --es style " + ("NATURAL" if i % 4 < 2 else "CINE")); comes(f"round {i + 1}", n)
start("--es style NATURAL --es mode PRO"); time.sleep(4)
for f, extra in [("painter", "--es quality FUSION --es style VIVID"), ("maker", "--es quality MAKER --es style NATURAL"), ("session", "--es quality FUSION")]:
    n = pictures(); start(f"--es mode AUTO --es fault {f} {extra}"); time.sleep(2)
    if comes(f"silent {f}", n, 60): time.sleep(2); k = len(media("images")); sh("input keyevent KEYCODE_CAMERA"); (fresh("images", k) or bad.append(f"silent {f}: no photo"))
    alive(f); start("--es fault none --es quality RAW --es style NATURAL --es mode PRO"); time.sleep(5)
sh(f"am force-stop {APP}"); start("--es mode AUTO"); time.sleep(6)
# The app tries itself, as on a phone: every mode, effect and lens, looked at on the screen and in the file.
start("--es quality FUSION --es trial all"); done = None
for i in range(160):
    time.sleep(4); done = re.search(r"trial: done, (\d+) bad of (\d+)", adb("logcat", "-d", "-s", "Journal:I"))
    if i in (6, 25): shot(f"trial-{i}")
    if done: break
time.sleep(2); shot("trial"); alive("trial"); print("trial", done and done.group(0)); [bad.append(l.split("trial: ", 1)[1]) for l in adb("logcat", "-d", "-s", "Journal:I").splitlines() if "trial: BAD" in l]
if not done: bad.append("trial: never ends")
sh("input keyevent KEYCODE_BACK"); time.sleep(1)
# Somebody in a hurry: modes and qualities one after the other, without waiting for a picture. The last one must show, and take its photo.
HURRY = [("VIDEO", "RAW"), ("PRO", "FAST"), ("AUTO", "FAST"), ("AUTO", "RAW"), ("HIRES", "RAW"), ("NIGHT", "FUSION"), ("PRO", "RAW"), ("CINEMA", "RAW"), ("AUTO", "FUSION")]
for i in range(4):
    for m, q in HURRY[i:] + HURRY[:i]: start(f"--es mode {m} --es quality {q}"); time.sleep(.15 * i)
    last = HURRY[i - 1][0]; kind = "video" if last in ("VIDEO", "CINEMA") else "images"; time.sleep(5); shot(f"hurry-{i}"); n = len(media(kind)); sh("input keyevent KEYCODE_CAMERA"); time.sleep(4)
    if kind == "video": sh("input keyevent KEYCODE_CAMERA")
    print("hurry", last, fresh(kind, n) or bad.append(f"hurry {i}, {last}: nothing saved")); alive(f"hurry {i}")
# The mode changes, and the app leaves the screen, right after the button: the photo must be there all the same.
for m, then in [("AUTO", "mode"), ("NIGHT", "mode"), ("AUTO", "home")]:
    start(f"--es mode {m} --es quality RAW"); time.sleep(5); n = len(media("images")); sh("input keyevent KEYCODE_CAMERA"); start("--es mode VIDEO") if then == "mode" else sh("input keyevent KEYCODE_HOME"); (fresh("images", n) or bad.append(f"{m} then {then}: photo lost")); alive(f"{m} then {then}")
for m, extra in [("PRO", "--es quality RAW"), ("PRO", "--es quality FAST"), ("AUTO", "--es quality RAW --es zoom 4"), ("HIRES", "--es zoom 1"), ("HIRES", "--es zoom 2")]:
    start(f"--es mode {m} {extra}"); time.sleep(5); n = len(media("images")); sh("input keyevent KEYCODE_CAMERA"); time.sleep(6); print(m, extra, fresh("images", n) or bad.append(f"{m} {extra}: nothing saved")); alive(f"{m} {extra}")
start("--es zoom 1 --es mode AUTO --es quality RAW"); time.sleep(4)
# Styles, face, aperture and moving photos, by the painter.
for name, extra, wait in [("classic", "--es mode AUTO --es style CLASSIC", 9), ("mono", "--es mode AUTO --es style MONO_HARD --es quality FAST", 6), ("face", "--es mode PORTRAIT --es style NATURAL --es quality FUSION --es fstop 1.4 --es face 1", 14), ("kaleido", "--es mode AUTO --es style TOKYO --es face 0 --es trick KALEIDO", 9), ("sketch", "--es mode AUTO --es style NATURAL --es trick SKETCH", 9), ("dreamy", "--es mode AUTO --es style DREAMY --es trick NONE", 9), ("caption", "--es mode AUTO --es style NATURAL --es trick NONE --es border CAPTION --es quality FAST", 6), ("instant", "--es border INSTANT --es style FILM_INSTANT", 6), ("date", "--es border DATE --es style FILM_SUN --es quality FUSION", 9), ("four", "--es border WHITE --es style NATURAL --es trick FOUR", 9), ("moving", "--es mode AUTO --es border NONE --es trick NONE --es style NATURAL --es face 0 --es quality FUSION --es moving on", 14)]:
    start(extra); time.sleep(5); shot(f"fx-{name}"); n = len(media("images")); sh("input keyevent KEYCODE_CAMERA"); time.sleep(wait); got = fresh("images", n); print(name, got); alive(name)
    if not got: bad.append(f"{name}: nothing saved")
start("--es mode VIDEO --es moving off --es style CINE"); time.sleep(5); shot("fx-film"); n = len(media("video")); sh("input keyevent KEYCODE_CAMERA"); time.sleep(5); sh("input keyevent KEYCODE_CAMERA"); time.sleep(4); alive("styled film")
if not fresh("video", n): bad.append("styled film: nothing saved")
start("--es mode AUTO --es style NATURAL --es quality MAKER"); time.sleep(5); alive("back to plain")
def builds(): return sum(" build " in l or ": build " in l for l in adb("logcat", "-d", "-s", "Journal:I").splitlines())
if tap("Effects"):
    time.sleep(4); k = builds(); shot("fx-touch-0"); tap("Vivid"); time.sleep(.3); shot("fx-touch-1"); time.sleep(1.5); shot("fx-touch-2"); t = [tone(f"fx-touch-{i}") for i in range(3)]; print("first touch, sessions started:", builds() - k, "colours", t)
    if t[0] and max(abs(a - b) for a, b in zip(t[0], t[2])) < 2: bad.append("effect: nothing changes on the screen at the first touch")
    if builds() != k: bad.append("effect: the camera starts again at the first touch")
    tap("Natural"); time.sleep(1); shot("fx-panel"); tap("Cinema"); time.sleep(1); shot("fx-panel-cinema"); tap("Light"); time.sleep(1); shot("fx-panel-light"); slide("Contrast"); tap("Face"); time.sleep(1); shot("fx-panel-face"); tap("Fun"); time.sleep(1); shot("fx-panel-fun"); tap("Frame"); time.sleep(1); tap("Caption"); time.sleep(1); shot("fx-panel-frame"); tap("Off"); time.sleep(1); tap("Mine"); time.sleep(1); tap("Keep"); time.sleep(1); shot("fx-panel-mine"); sh("input keyevent KEYCODE_BACK"); time.sleep(1)
# A moving photo is painted all along, like the maker's processing: opening the effects and choosing one starts nothing again.
start("--es mode AUTO --es moving on"); time.sleep(6); k = builds()
if tap("Effects"): time.sleep(3); tap("Vivid"); time.sleep(1); tap("Natural"); time.sleep(1); sh("input keyevent KEYCODE_BACK"); time.sleep(2); print("moving, sessions started:", builds() - k)
if builds() != k: bad.append("moving photo: an effect starts the camera again")
start("--es mode AUTO --es moving off"); time.sleep(3)
start("--es mode CINEMA --es fstop 2"); time.sleep(5)
if tap("Effects"): time.sleep(2); tap("Aperture"); time.sleep(1); shot("fx-panel-aperture"); sh("input keyevent KEYCODE_BACK")
# The film and the two cameras have views of the same size: from one to the other, the second must still come up.
ready = lambda: len(re.findall(r"Duo\s*\(\s*\d+\): ready", adb("logcat", "-d", "-s", "Duo:I", "-v", "time")))
for i in range(6):
    start("--es mode " + ("LAPSE" if i % 2 else "VIDEO")); time.sleep(4); n = ready(); start("--es mode DUO"); time.sleep(6)
    if ready() == n: bad.append(f"DUO: no picture, round {i + 1}"); shot(f"duo-round-{i + 1}")
    start("--es mode DUO"); time.sleep(3); alive(f"DUO again, round {i + 1}") # opened again over itself, as when another pair is chosen
alive("rounds")
start("--es mode SPHERE"); time.sleep(4); shot("mode-SPHERE"); sh("input keyevent KEYCODE_CAMERA"); time.sleep(5); shot("mode-SPHERE-running"); alive("SPHERE"); start("--es mode AUTO"); time.sleep(3)
if tap("Switch camera"): time.sleep(4); shot("front"); sh("input keyevent KEYCODE_CAMERA"); time.sleep(4); alive("front"); tap("Switch camera"); time.sleep(2)
sh(f"input tap {w // 2} {h // 3}"); time.sleep(1); shot("focus")
if tap("Quick settings"): time.sleep(2); shot("panel"); sh("input keyevent KEYCODE_BACK"); time.sleep(1)
if tap("More"): time.sleep(2); shot("drawer"); sh("input keyevent KEYCODE_BACK"); time.sleep(1)
if tap("Help me"): time.sleep(2); shot("ai"); sh("input keyevent KEYCODE_BACK"); time.sleep(1)
for q in ("RAW", "FAST"):
    start(f"--es quality {q} --es mode AUTO"); time.sleep(5); n = len(media("images")); sh("input keyevent KEYCODE_CAMERA"); time.sleep(14); shot(f"quality-{q}"); alive(q); print(q, media("images")[n:])
    if not fresh("images", n): bad.append(f"{q}: nothing saved")
start("--es quality FUSION --es zoom 14 --es style FILM"); time.sleep(5); shot("zoom-style"); sh("input keyevent KEYCODE_CAMERA"); time.sleep(9); alive("zoom"); start("--es zoom 1 --es style NATURAL")
start("--es page REVIEW"); time.sleep(4); shot("review"); alive("review")
# Effects on a photo already taken, then on a film.
if tap("Effects"):
    time.sleep(4); tap("Vibrant"); time.sleep(2); shot("retouch"); n = len(media("images")); tap("Save"); fresh("images", n) or bad.append("retouch: nothing saved"); alive("retouch")
start("--es mode VIDEO --es page CAMERA"); time.sleep(5); sh("input keyevent KEYCODE_CAMERA"); time.sleep(6); sh("input keyevent KEYCODE_CAMERA"); time.sleep(4); start("--es page REVIEW"); time.sleep(4)
if tap("Effects"):
    time.sleep(5); tap("Film"); time.sleep(1); shot("retouch-film"); tap("Colours"); time.sleep(1); tap("Vivid"); time.sleep(1); n = len(media("video")); tap("Save"); time.sleep(2); shot("retouch-going"); fresh("video", n) or bad.append("film painted again: nothing saved"); alive("film painted again") 
start("--es page SETTINGS"); time.sleep(3); shot("settings-1")
for i in range(2, 10): sh(f"input swipe {w // 2} {int(h * .8)} {w // 2} {int(h * .22)} 400"); time.sleep(1); shot(f"settings-{i}")
if tap("Update"): time.sleep(8); shot("update"); print("update", re.findall(r'text="(Build \d+[^"]*|[^"]*[Ii]nternet[^"]*|[^"]*network[^"]*)"', words())[:3])
if tap("Camera check-up"): time.sleep(3); shot("checkup")
alive("settings"); sh(f"cmd locale set-app-locales {APP} --locales fr"); start("--es mode NIGHT --es page CAMERA"); time.sleep(5); shot("francais"); alive("fr")
for i, l in enumerate(media("images")[-18:]):
    n = re.search(r"_display_name=([^,]+)", l).group(1); adb("pull", f"/sdcard/DCIM/Camera/{n}", str(out / n))
for l in media("video"):
    n = re.search(r"_display_name=([^,]+)", l).group(1)
    if "DUO" not in n and "LAPSE" not in n: adb("pull", f"/sdcard/DCIM/Camera/{n}", str(out / n))
for p in out.glob("*_MP.jpg"):
    b = p.read_bytes(); m = re.search(rb'GCamera:MotionPhoto="1".*?Item:Semantic="MotionPhoto" Item:Length="(\d+)"', b, re.S); n = int(m[1]) if m else 0; print("moving", p.name, len(b), n)
    if not n or b[-n + 4:-n + 8] != b"ftyp": bad.append(f"moving photo {p.name}: no film in it")
if not list(out.glob("*_MP.jpg")): bad.append("moving photo: none")
log = adb("logcat", "-d", "-v", "time"); (out / "log.txt").write_text("\n".join(l for l in log.splitlines() if re.search(r"Camera\s*\(|Journal|Painter|Rewind|Duo\s*\(|Globe|AndroidRuntime|" + APP, l))[-400000:])
(out / "result.txt").write_text("\n".join(bad) or "all good"); print("\n".join(bad) or "all good"); sys.exit(1 if bad else 0)
