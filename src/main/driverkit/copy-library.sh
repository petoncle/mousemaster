#!/bin/bash
# Copies the Karabiner library for the processor $1, an os.arch of Java, into target/driverkit, in
# the directory where JNA finds it on the classpath. It comes from the cache directory, where
# build.sh builds it once for each content of the files that it reads.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
case $1 in
    aarch64) processor=arm64 jna_directory=darwin-aarch64 ;;
    x86_64) processor=x86_64 jna_directory=darwin-x86-64 ;;
    *) echo "No Karabiner library for the processor $1" >&2; exit 1 ;;
esac
cache_directory=$HOME/Library/Caches/mousemaster-driverkit
hash=$(cat "$here/build.sh" "$here/driverkit.patch" "$here/keyboard-input.hpp" \
    | shasum -a 256 | cut -c 1-16)
cached_library=$cache_directory/$hash-$processor.dylib
if [ ! -f "$cached_library" ]; then
    mkdir -p "$cache_directory"
    build_directory=$(mktemp -d "$cache_directory/build.XXXXXX")
    trap 'rm -rf "$build_directory"' EXIT
    "$here/build.sh" "$build_directory" "$processor"
    mv "$build_directory/libdriverkit.dylib" "$cached_library"
fi
library_directory=$here/../../../target/driverkit/$jna_directory
mkdir -p "$library_directory"
cp "$cached_library" "$library_directory/libdriverkit.dylib"
