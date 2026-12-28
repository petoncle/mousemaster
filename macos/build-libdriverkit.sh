#!/bin/sh
# Builds libdriverkit.dylib, the Karabiner-DriverKit-VirtualHIDDevice client that mousemaster
# grabs the keyboard with on macOS, once for each processor. We patch the input callbacks of the
# karabiner-driverkit crate to apply each keyboard's function key map, and to swap two keys of
# Apple's ISO keyboards. Needs the Xcode command line tools. The compile flags follow the crate's
# build.rs.
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
VERSION=0.4.0
WORK=${1:-/tmp/driverkit-build}
RESOURCES=$HERE/../src/main/resources-macos
mkdir -p "$WORK"
cd "$WORK"
# crates.io answers 403 without a user agent.
if [ ! -f dk.crate ]; then
    curl -fsSL -A mousemaster-build -o dk.crate \
        "https://crates.io/api/v1/crates/karabiner-driverkit/$VERSION/download"
fi
rm -rf "karabiner-driverkit-$VERSION"
tar xzf dk.crate
cd "karabiner-driverkit-$VERSION"
patch -p0 < "$HERE/driverkit.patch"
cp "$HERE/keyboard-input.hpp" c_src/
# The client narrates its connection handshake on stdout, which lands in the middle of
# mousemaster's own output. Those lines are sent to a discarded stream rather than deleted, since
# some of them are the whole body of a braceless if. What list_keyboards prints is left alone.
sed -i '' '1i\
#include <ostream>\
static std::ostream mm_quiet(nullptr);
' c_src/driverkit.cpp
sed -i '' -E '/"(connected|closed|release called|connect_failed |error_occurred |virtual_hid_keyboard_ready |virtual_hid_pointing_ready |driver activated|driver connected|driver version matched)/ s/std::cout/mm_quiet/' c_src/driverkit.cpp
build() { # $1=processor, $2=os.arch of Java, $3=the directory where JNA finds it on the classpath
    out=$RESOURCES-$2/$3
    mkdir -p "$out"
    # Without the version, the library calls functions of the macOS of this computer.
    clang++ -std=c++23 -w -shared -fPIC -O2 -arch "$1" -mmacosx-version-min=13.0 \
        -install_name @rpath/libdriverkit.dylib \
        -I c_src/Karabiner-DriverKit-VirtualHIDDevice/include/pqrs/karabiner/driverkit \
        -I c_src/Karabiner-DriverKit-VirtualHIDDevice/vendor/vendor/include \
        -I c_src/Karabiner-DriverKit-VirtualHIDDevice/src/Daemon/vendor/include \
        -framework IOKit -framework CoreFoundation \
        -o "$out/libdriverkit.dylib" c_src/driverkit.cpp
    echo "built $out/libdriverkit.dylib"
}
build arm64 aarch64 darwin-aarch64
build x86_64 x86_64 darwin-x86-64
