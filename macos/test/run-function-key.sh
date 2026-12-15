#!/bin/bash
# Run with the driver active and no other Karabiner client.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
lib="$here/../../src/main/resources-macos-aarch64/darwin-aarch64"
test=$(mktemp -d)
trap 'rm -f "$test/function-key"; rmdir "$test"' EXIT
clang++ -std=c++23 -framework IOKit -framework CoreFoundation -L"$lib" -ldriverkit \
    -Wl,-rpath,"$lib" "$here/function-key.cpp" -o "$test/function-key"
sudo "$test/function-key"
