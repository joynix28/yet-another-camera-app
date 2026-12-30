#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# The effects of the viewfinder on a strict graphics driver. Needs libegl-dev, libgles-dev and Mesa.
# With ANGLE=folder, on the driver of Chrome too: the folder holds libEGL.so, libGLESv2.so and vk_swiftshader_icd.json.
set -e; cd "$(dirname "$0")/../.."; out="${1:-build/gl}"; mkdir -p "$out"; out="$(cd "$out" && pwd)"
python3 tools/gl/shaders.py app/src/main/kotlin/io/github/joynix28/camera/cam "$out"
python3 -c "import sys, zlib; open(sys.argv[2], 'wb').write(zlib.decompress(open(sys.argv[1], 'rb').read()))" app/src/main/assets/face.bin "$out/face.flat"
rm -rf "$out/scene"; cp -r app/src/main/assets/scene "$out/scene"; (cd "$out/scene" && ls trick/*.glsl back/*.glsl) > "$out/scenes"
build() { g++ -std=c++17 -O1 -pthread -Iapp/src/main/cpp -o "$out/$1" tools/gl/test.cpp "${@:2}"; }
build gl -lEGL -lGLESv2; env -u ANGLE LIBGL_ALWAYS_SOFTWARE=1 "$out/gl" "$out" "$out/album.ppm"
if [ -n "$ANGLE" ]; then build angle "$ANGLE/libEGL.so" "$ANGLE/libGLESv2.so"; VK_ICD_FILENAMES="$ANGLE/vk_swiftshader_icd.json" LD_LIBRARY_PATH="$ANGLE" "$out/angle" "$out" "$out/angle.ppm"; fi
