#!/bin/sh
# Builds $1/libdriverkit.dylib for the processor $2 (arm64 or x86_64): the
# Karabiner-DriverKit-VirtualHIDDevice client that mousemaster grabs the keyboard with on macOS. We
# patch the input callbacks of the karabiner-driverkit crate to apply each keyboard's function key
# map, and to swap two keys of Apple's ISO keyboards. Needs the Xcode command line tools. The
# compile flags follow the crate's build.rs.
set -e
here=$(cd "$(dirname "$0")" && pwd)
build_directory=$(cd "$1" && pwd)
version=0.4.0
cd "$build_directory"
curl -fsSL -o driverkit.crate \
    "https://static.crates.io/crates/karabiner-driverkit/karabiner-driverkit-$version.crate"
# The checksum that the crates.io index gives for this version.
echo "4f670d53bddbec6ca268f774aabbe22a14a5a8d7c76108337e4751e374dd5973  driverkit.crate" \
    | shasum -a 256 -c -
tar xzf driverkit.crate
cd "karabiner-driverkit-$version"
patch -p0 < "$here/driverkit.patch"
cp "$here/keyboard-input.hpp" c_src/
# The client narrates its connection handshake on stdout, which lands in the middle of
# mousemaster's own output. Those lines are sent to a discarded stream rather than deleted, since
# some of them are the whole body of a braceless if. What list_keyboards prints is left alone.
sed -i '' '1i\
#include <ostream>\
static std::ostream mm_quiet(nullptr);
' c_src/driverkit.cpp
sed -i '' -E '/"(connected|closed|release called|connect_failed |error_occurred |virtual_hid_keyboard_ready |virtual_hid_pointing_ready |driver activated|driver connected|driver version matched)/ s/std::cout/mm_quiet/' c_src/driverkit.cpp
# Without the version, the library calls functions of the macOS of this computer.
clang++ -std=c++23 -w -shared -fPIC -O2 -arch "$2" -mmacosx-version-min=13.0 \
    -install_name @rpath/libdriverkit.dylib \
    -I c_src/Karabiner-DriverKit-VirtualHIDDevice/include/pqrs/karabiner/driverkit \
    -I c_src/Karabiner-DriverKit-VirtualHIDDevice/vendor/vendor/include \
    -I c_src/Karabiner-DriverKit-VirtualHIDDevice/src/Daemon/vendor/include \
    -framework IOKit -framework CoreFoundation \
    -o "$build_directory/libdriverkit.dylib" c_src/driverkit.cpp
