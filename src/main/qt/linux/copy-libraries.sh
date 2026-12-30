#!/bin/bash
# Copies the Qt libraries into target/qt. They come from the cache directory, where build.sh builds
# them once for each content of the files that it reads: 4 minutes with 8 cores.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
cache_directory=${XDG_CACHE_HOME:-$HOME/.cache}/mousemaster-qt
hash=$(cat "$here/build.sh" "$here"/../*.txt "$here/../qtjambi-generator.patch" |
    sha256sum | cut -c 1-16)
cached_libraries=$cache_directory/$hash
if [ ! -d "$cached_libraries" ]; then
    mkdir -p "$cache_directory"
    build_directory=$(mktemp -d "$cache_directory/build.XXXXXX")
    trap 'rm -rf "$build_directory"' EXIT
    "$here/build.sh" "$build_directory"
    mv "$build_directory/libraries" "$cached_libraries"
fi
rm -rf "$here/../../../../target/qt"
mkdir -p "$here/../../../../target"
cp -a "$cached_libraries" "$here/../../../../target/qt"
