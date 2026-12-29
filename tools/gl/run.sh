#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# The effects of the viewfinder on a strict graphics driver. Needs libegl-dev, libgles-dev and Mesa.
set -e; cd "$(dirname "$0")/../.."; out="${1:-build/gl}"; mkdir -p "$out"
python3 tools/gl/shaders.py app/src/main/kotlin/io/github/joynix28/camera/cam/Painter.kt "$out"
g++ -std=c++17 -O1 -o "$out/gl" tools/gl/test.cpp -lEGL -lGLESv2 && LIBGL_ALWAYS_SOFTWARE=1 "$out/gl" "$out" "$out/album.ppm"
