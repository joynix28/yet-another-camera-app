#!/bin/sh
# Tries the photo lab on this computer.
set -e
out="${1:-$(mktemp -d)}"
g++ -O2 -std=c++17 -pthread -Iapp/src/main/cpp tools/native/test.cpp -o "$out/labtest"
"$out/labtest" "$out"
