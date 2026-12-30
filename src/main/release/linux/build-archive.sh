#!/bin/bash
# Packs the native image, the libraries of target/qt and the files that the installation needs in
# target/mousemaster-linux-<processor>.tar.xz. The native image finds the libraries in the lib
# directory next to it.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
target=$here/../../../../target
[ -x "$target/mousemaster" ] || { echo "build the native image first"; exit 1; }
directory=$(mktemp -d)
trap 'rm -rf "$directory"' EXIT
mkdir "$directory/mousemaster"
cp "$target/mousemaster" "$here/70-mousemaster.rules" "$here/local-overrides.quirks" \
    "$here/mousemaster.desktop" "$directory/mousemaster"
cp -R "$target/qt" "$directory/mousemaster/lib"
[ "$(uname -m)" != x86_64 ] || cp "$target/onnx-text-recognizer.so" "$directory/mousemaster/lib"
cp -R "$here/gnome-extension" "$directory/mousemaster/mousemaster@petoncle.github.io"
archive=$target/mousemaster-linux-$(uname -m).tar.xz
XZ_OPT=-T0 tar -cJf "$archive" --owner=0 --group=0 -C "$directory" mousemaster
echo "built $archive ($(du -h "$archive" | cut -f1))"
