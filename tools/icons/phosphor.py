#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes the icons of the app from Phosphor (MIT). Add a line here, do not draw them by hand.

    npm pack @phosphor-icons/core && tar xzf phosphor-icons-core-*.tgz
    python3 tools/icons/phosphor.py package/assets
"""
import pathlib, re, sys

ICONS = {
    "gear": "bold/gear-six-bold", "flash_on": "fill/lightning-fill", "flash_off": "bold/lightning-slash-bold", "flash_auto": "bold/lightning-a-bold", "torch": "fill/flashlight-fill",
    "timer": "bold/timer-bold", "flip": "bold/camera-rotate-bold", "swap": "bold/swap-bold", "close": "bold/x-bold", "check": "bold/check-bold", "trash": "bold/trash-bold", "share": "bold/share-network-bold",
    "back": "bold/arrow-left-bold", "mic": "fill/microphone-fill", "mic_off": "fill/microphone-slash-fill", "key": "bold/key-bold", "coach": "fill/lightbulb-fill", "voice": "bold/waveform-bold", "lock": "fill/lock-simple-fill",
    "pause": "fill/pause-fill", "play": "fill/play-fill", "stop": "fill/stop-fill", "plus": "bold/plus-bold", "wand": "fill/magic-wand-fill", "translate": "bold/translate-bold", "text": "bold/text-aa-bold", "eraser": "fill/eraser-fill",
    "sun": "fill/sun-fill", "cloud": "fill/cloud-sun-fill", "photo": "bold/image-bold", "open": "bold/arrow-square-out-bold", "scope": "bold/stethoscope-bold", "qr": "bold/qr-code-bold", "globe": "bold/globe-hemisphere-west-bold",
    "up": "bold/caret-up-bold", "down": "bold/caret-down-bold", "info": "bold/info-bold", "chat": "bold/chat-circle-text-bold", "drop": "fill/drop-fill", "focus": "bold/crosshair-bold", "send": "fill/paper-plane-right-fill", "sharp": "bold/sparkle-bold", "star": "bold/star-bold", "book": "bold/book-open-text-bold", "tilt": "bold/arrows-clockwise-bold", "update": "bold/download-simple-bold",
    "mode_auto": "fill/camera-fill", "mode_portrait": "fill/user-focus-fill", "mode_night": "fill/moon-stars-fill", "mode_backlight": "fill/sun-horizon-fill", "mode_action": "fill/person-simple-run-fill", "mode_video": "fill/video-camera-fill", "mode_duo": "fill/picture-in-picture-fill",
    "mode_sphere": "fill/globe-hemisphere-west-fill", "mode_panorama": "fill/panorama-fill", "mode_trails": "fill/shooting-star-fill", "mode_slow": "bold/gauge-bold", "mode_lapse": "fill/fast-forward-fill", "mode_scan": "fill/file-text-fill", "mode_macro": "fill/flower-tulip-fill", "mode_hires": "bold/arrows-out-bold", "mode_pro": "bold/sliders-horizontal-bold", "mode_cinema": "fill/film-slate-fill", "palette": "fill/palette-fill", "face": "fill/smiley-fill", "aperture": "bold/aperture-bold", "behind": "fill/selection-background-fill",
}

src, out = pathlib.Path(sys.argv[1]), pathlib.Path(__file__).resolve().parents[2] / "app/src/main/res/drawable"
for name, icon in ICONS.items():
    svg = (src / f"{icon}.svg").read_text()
    paths = "".join(f'\n    <path android:fillColor="#FFFFFFFF" android:pathData="{d}"/>' for d in re.findall(r'<path d="([^"]+)"', svg))
    assert paths, icon
    (out / f"ic_{name}.xml").write_text(f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="256" android:viewportHeight="256">{paths}\n</vector>\n')
print(len(ICONS), "icons")
