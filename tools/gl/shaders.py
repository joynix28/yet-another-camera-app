#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Takes the programs of the graphics chip out of the Kotlin files, exactly as the phone gets them, with the plug of each texture.

    python3 tools/gl/shaders.py folder out
"""
import pathlib, re, sys

folder = pathlib.Path(sys.argv[1]); out = pathlib.Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True); known = {}
TEXT = r'"(?:[^"\\]|\\.)*"'; PART = rf"(?:{TEXT}|(?:Painter\.)?[A-Z]{{2,}})"
def value(e): return "".join(known[n] if n else t[1:-1].replace("\\n", "\n").replace('\\"', '"') for t, n in re.findall(rf"({TEXT})|\b([A-Z]{{2,}})\b", re.sub(r"^\s*//.*$", "", e, flags=re.M)))
def take(name, programs, first):
    src = (folder / name).read_text(encoding="utf8"); body = src[src.rindex("companion object"):]
    for m in re.finditer(rf"const val ([A-Z]+) = ({PART}(?:\s*\+\s*(?://[^\n]*\n\s*)*{PART})*)", body): known[m[1]] = value(m[2])
    plugs = re.search(r"PLUGS = listOf\(([^)]*)\)", body); assert plugs and "PLUGS.forEachIndexed" in src, f"{name}: the plugs are never given to the programs"
    (out / f"{first}.plugs").write_text("\n".join(re.findall(r'"(\w+)"', plugs[1])))
    for n in programs: (out / f"{n}.frag").write_text(known[n])
    return src
src = take("Painter.kt", ("DOWN", "SPREAD", "LUMA", "ALL", "LOW", "WHOLE"), "painter"); (out / "V.vert").write_text(re.search(r'GL_VERTEX_SHADER, "([^"]*)"', src)[1])
take("Mirror.kt", ("BEND", "MAKE", "WEAR", "BARE"), "mirror"); take("Scene.kt", ("TRICK", "BACK"), "scene"); take("Duo.kt", ("PANE", "EDGE"), "duo"); (out / "STAND.vert").write_text(known["STAND"])
print(", ".join(f"{k} {len(known[k])}" for k in ("DOWN", "SPREAD", "LUMA", "ALL", "LOW", "WHOLE", "BEND", "MAKE", "WEAR", "BARE", "PANE", "EDGE")))
