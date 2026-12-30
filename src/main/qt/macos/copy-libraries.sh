#!/bin/bash
# Copies the Qt frameworks into target/qt. They come from the cache directory, where build.sh builds
# them once for each content of the files that it reads: 5 minutes with 10 cores.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
cache_directory=$HOME/Library/Caches/mousemaster-qt
hash=$(cat "$here/build.sh" "$here"/../*.txt "$here/../qtjambi-generator.patch" |
    shasum -a 256 | cut -c 1-16)
cached_libraries=$cache_directory/$hash
if [ ! -d "$cached_libraries" ]; then
    mkdir -p "$cache_directory"
    build_directory=$(mktemp -d "$cache_directory/build.XXXXXX")
    trap 'rm -rf "$build_directory"' EXIT
    "$here/build.sh" "$build_directory"
    mv "$build_directory/libraries" "$cached_libraries"
fi
mkdir -p "$here/../../../../target/qt"
rsync -a --delete "$cached_libraries/" "$here/../../../../target/qt"
