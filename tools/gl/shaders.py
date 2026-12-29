#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Takes the programs of the graphics chip out of the Kotlin files, exactly as the phone gets them, with the plug of each texture.

    python3 tools/gl/shaders.py Painter.kt out
"""
import pathlib, re, sys

src = pathlib.Path(sys.argv[1]).read_text(encoding="utf8"); out = pathlib.Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True)
body = src[src.index("companion object"):]; known = {}
TEXT = r'"(?:[^"\\]|\\.)*"'; PART = rf"(?:{TEXT}|[A-Z]{{2,}})"
def value(e): return "".join(known[n] if n else t[1:-1].replace("\\n", "\n").replace('\\"', '"') for t, n in re.findall(rf"({TEXT})|\b([A-Z]{{2,}})\b", re.sub(r"^\s*//.*$", "", e, flags=re.M)))
for m in re.finditer(rf"private const val ([A-Z]+) = ({PART}(?:\s*\+\s*(?://[^\n]*\n\s*)*{PART})*)", body): known[m[1]] = value(m[2])
for n in ("DOWN", "SPREAD", "LUMA", "ALL"): (out / f"{n}.frag").write_text(known[n])
(out / "V.vert").write_text(re.search(r'GL_VERTEX_SHADER, "([^"]*)"', src)[1])
plugs = re.search(r"PLUGS = listOf\(([^)]*)\)", body); (out / "plugs").write_text("\n".join(re.findall(r'"(\w+)"', plugs[1])) if plugs else "")
assert not plugs or "PLUGS.forEachIndexed" in src, "the plugs are listed but never given to the programs"
print(", ".join(f"{k} {len(v)}" for k, v in known.items() if k in ("DOWN", "SPREAD", "LUMA", "ALL")))
