# Yet Another Camera

Android camera: Kotlin, Compose, Camera2, a photo lab in C++. No CameraX, no Hilt, no Room.

- `core/` pure logic, tested, no Android (except `Settings`). `cam/` Camera2 and OpenGL. `lab/` + `cpp/` pictures. `save/` MediaStore. `ai/` Gemini. `ui/` Compose. `Deck` holds everything and is what the buttons call.
- Every call to Camera2 is made on the "camera" thread, every heavy work on "lab", every look at the viewfinder on "eye".
- A session is asked with its spare streams last: `Engine.ask` drops them one by one until the driver accepts.
- A frame (`Frame`) lives outside Java's memory: whoever takes it closes it.
- Models of Gemini are never written in stone: `ai/Models` picks from the list Google gives.
- Xiaomi's private switches: only from `cam/XiaomiTags`, off by default, only when the driver announces them. Nothing may require Shizuku or root.
- `hunt/` asks the driver for what it does not announce, one question at a time (`Prober`), and keeps what works (`Find`, `Way`). A `Way` is used exactly as it was proved: no extra stream, no extra setting. When it fails twice it is forgotten (`Engine.lose`) and the ordinary way comes back. `ShellService` runs with the rights of the debugging shell, through Shizuku, for who has it: it only reads, and takes no command from outside. `tools/device/hunt.py` tries it all.
- Faces: `lab/Faces` (478 points each, networks cut by `tools/models/face.py`), `core/Face` (shape, pose), `core/Glam` (make-up, what is worn). `cam/Mirror` paints them on the viewfinder, `cpp/face.hpp` on the photo: the same formulas in both, and `tools/gl` compares the two pictures. Drawings come from `tools/face/`.
- Scenes, that is backgrounds and most tricks: one small program each in `assets/scene/`, run by `cam/Scene` for the viewfinder and by `lab/Dark` for photos. A new one is a file there, a name in `Trick` or `Back`, two texts. `tools/gl` tries it at once, both ways.
- Who is in the picture: `lab/Person`. `Matte` (hair, films), `Thing` (animals, things), and a small network for slow phones. All of it is done in time for the picture it belongs to when the phone is quick enough, a little late otherwise.
- Never copy code, assets, names or layouts from Xiaomi. `docs/XIAOMI.md` describes interfaces only.
- Every text goes in `values/` and `values-fr/`. Icons come from `tools/icons/phosphor.py`.
- `tools/gl/run.sh` draws every effect on Mesa, which follows the rules like a phone does; the emulator does not. Each texture has its own plug (`PLUGS`), used or not: two kinds of textures on one plug and a real chip shows a black screen, without a word. `ANGLE=folder tools/gl/run.sh` does it again on the driver of Chrome (the folder comes out of `swiftshader.tar.br` in the npm package `@sparticuz/chromium@131.0.1`); not in CI, where the signing key lives.
- `tools/native/run.sh` tries the lab, `tools/device/` drives the APK on four emulators: every mode (`run.py`), somebody hung in front of the lens, flat for the faces (`face.py`), in relief for what is cut out (`scene.py`, drawn by `bust.py`: the network for people sees through a flat drawing), the search (`hunt.py`). Their pictures are on the `device-test*` branches, and small ones in the log. Look at them. `[quick]` in a commit message leaves out `run.py`, the longest. `Trial` is the app trying itself, on a phone as on the emulator: a new mode or effect gets a step there.
- `[publier]` in a commit message publishes a `versionName` that is new. Without it only `latest-build` moves.
