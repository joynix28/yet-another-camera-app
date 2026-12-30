#!/bin/sh
# Tries the photo lab on this computer.
set -e
out="${1:-$(mktemp -d)}"
python3 -c "import sys, zlib; open(sys.argv[2], 'wb').write(zlib.decompress(open(sys.argv[1], 'rb').read()))" app/src/main/assets/face.bin "$out/face.flat"
g++ -O2 -std=c++17 -pthread -Iapp/src/main/cpp tools/native/test.cpp -o "$out/labtest"
"$out/labtest" "$out"
