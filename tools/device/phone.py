# SPDX-License-Identifier: GPL-3.0-or-later
"""What the scripts of this folder ask of a pretend phone."""
import base64, pathlib, re, subprocess, sys, time

APP = "io.github.joynix28.camera"; bad = []; out = pathlib.Path(sys.argv[2] if len(sys.argv) > 2 else "device-test"); out.mkdir(parents=True, exist_ok=True)
def adb(*a, **k): return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=180, errors="replace", **k).stdout
def sh(c): return adb("shell", c)
def show(p, n):
    """A small copy in the text of the run: it can be looked at when no branch keeps the pictures."""
    subprocess.run(["convert", f"{p}[0]", "-auto-orient", "-resize", "300x", "-quality", "50", "/tmp/s.jpg"]); print("PIC", n, base64.b64encode(pathlib.Path("/tmp/s.jpg").read_bytes()).decode(), flush=True)
def shot(n, seen=True):
    p = out / f"{n}.png"; p.write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
    if seen: show(p, n)
    return p
def journal(): return adb("logcat", "-d", "-s", "Journal:I", "-v", "time")
def notes(*words): return "\n".join(l.split("Journal", 1)[1] for l in journal().splitlines() if any(w in l for w in words))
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
def photo(n):
    """Presses the button, and brings the photo here."""
    had = media("images"); sh("input keyevent KEYCODE_CAMERA"); p = taken("images", had, n); p and show(p, f"{n}-photo"); crash(n); return p
def film(n, seconds=6):
    """@return one picture of the middle of a film"""
    had = media("video"); sh("input keyevent KEYCODE_CAMERA"); time.sleep(seconds); shot(f"{n}-filming"); sh("input keyevent KEYCODE_CAMERA"); p = taken("video", had, n); crash(n)
    if not p: return None
    f = f"/tmp/{n}.png"; subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", str(seconds / 3), "-i", str(p), "-frames:v", "1", f]); show(f, f"{n}-film"); return pathlib.Path(f)
def words(): sh("uiautomator dump /sdcard/ui.xml"); return sh("cat /sdcard/ui.xml")
def tap(text, must=True):
    for _ in range(4 if must else 1):
        m = re.search(r'(?:text|content-desc)="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', words())
        if m: a = list(map(int, m.groups())); sh(f"input tap {(a[0] + a[2]) // 2} {(a[1] + a[3]) // 2}"); return True
        time.sleep(1)
    if must: bad.append(f"no button {text}")
    return False
def calm():
    """The pretend phone's own apps give up now and then, and say so over ours."""
    for _ in range(6):
        if "responding" not in words(): return
        tap("Close app", False); time.sleep(2)
def begin(apk):
    adb("wait-for-device"); print(adb("install", "-r", "-g", apk)); sh("settings put global hide_error_dialogs 1"); sh("am force-stop com.google.android.apps.nexuslauncher"); sh("svc power stayon true"); adb("logcat", "-G", "16M"); adb("logcat", "-c"); adb("logcat", "-b", "crash", "-c")
def end(name):
    (out / f"result-{name}.txt").write_text("\n".join(bad) or "all good"); print("\n".join(bad) or "all good"); sys.exit(1 if bad else 0)
