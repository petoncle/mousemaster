#!/bin/bash
# Builds our Qt libraries in $1/libraries, from sources that it downloads. libQtJambi.so.6 is Qt
# and QtJambi with only what we use, and the other libraries only have the names that QtJambi
# loads.
# src/main/qt/classes.txt has the classes that Java can call: a call to another class throws an
# UnsatisfiedLinkError. src/main/qt/types.txt has the types that QtJambi only converts.
# Needs cmake, ninja, make, g++, git, curl, GLib, the headers of fontconfig and FreeType, and the
# JDK of JAVA_HOME. The libraries need the glibc of this computer or a later one.
set -euo pipefail
shared=$(cd "$(dirname "$0")/../../src/main/qt" && pwd)
cd "$1"
build=$PWD
# The packages of an installed Qt 6.8.2, which QtJambi's generator needs.
packages_url=https://download.qt.io/online/qtsdkrepository
if [ "$(uname -m)" = aarch64 ]; then
    packages_url=$packages_url/linux_arm64/desktop/qt6_682/qt6_682/qt.qt6.682.linux_gcc_arm64
    package_sha256s='qtbase-Linux-Ubuntu_24_04-GCC-Linux-Ubuntu_24_04-AARCH64
25339604cd20bc7dd164dfedbc32c5c845faa4aa18cf08398178fd1199ee9b26
qtdeclarative-Linux-Ubuntu_24_04-GCC-Linux-Ubuntu_24_04-AARCH64
e678850d770948a91afee8d771b71782c5743303f54543dc2b8664e256d46f4b
icu-linux-Debian11.6-arm64
13e0ffc4419d391a09184a852e22cb52075539a7beb1b92b6623cb9cf2c3e74f'
else
    packages_url=$packages_url/linux_x64/desktop/qt6_682/qt6_682/qt.qt6.682.linux_gcc_64
    package_sha256s='qtbase-Linux-RHEL_8_10-GCC-Linux-RHEL_8_10-X86_64
3283e68b777f42bc1f9eb05dfd7d5a6543714472a25c79ae559cd9f12d50b8d7
qtdeclarative-Linux-RHEL_8_10-GCC-Linux-RHEL_8_10-X86_64
71700b16e595dd0ddeab39a985c8c26b6affa7eaaeaa5bac7737c2888a1f6456
icu-linux-Rhel8.6-x86_64
86a2bcfb7dc896f4ca39c64ef1f0877d007114ef5f9ab7fb772191121b4cf037'
fi
qt=$build/qt
generated=$build/generated/cpp
objects=$build/objects
native=$build/qtjambi/src/cpp
libraries=$build/libraries
section_flags='-ffunction-sections -fdata-sections'
mkdir installed-qt qt generator generated objects libraries

while read -r name url commit; do
    git init -q "$name"
    git -C "$name" fetch -q --depth 1 "$url" "$commit"
    git -C "$name" checkout -q FETCH_HEAD
done < "$shared/repositories.txt"
git -C qtjambi apply "$shared/qtjambi-generator.patch"
while read -r package && read -r sha256; do
    curl -sSfL -o "$package.7z" "$packages_url/6.8.2-0-202501260838$package.7z"
    echo "$sha256  $package.7z" | sha256sum -c
    (cd installed-qt && cmake -E tar xf "../$package.7z")
done <<< "$package_sha256s"
mv installed-qt/libicu* installed-qt/lib

# Qt only paints, with its offscreen plugin. WindowSurface puts the windows on the desktop. Only the
# macOS plugin of Qt needs the last two features. QtManager sets the same glyph limit. With two
# different limits, Qt does not draw a glyph with a size between them.
(cd qt && ../qtbase/configure -release -static -opensource -confirm-license \
    -nomake examples -nomake tests -qpa offscreen -no-opengl -no-dbus -no-icu -no-openssl \
    -no-glib -no-xcb -no-linuxfb -qt-zlib -qt-libpng -qt-harfbuzz -qt-pcre -system-freetype \
    -fontconfig -no-widgets -no-pch -- -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
    -DCMAKE_C_FLAGS="$section_flags" \
    -DCMAKE_CXX_FLAGS="$section_flags -DQT_MAX_CACHED_GLYPH_SIZE=256" \
    $(sed '/^freetype$/d; s/.*/-DQT_FEATURE_&=OFF/' "$shared/disabled-features.txt") \
    -DQT_FEATURE_desktopservices=OFF -DQT_FEATURE_draganddrop=OFF)
cmake --build qt --target Core Gui QOffscreenIntegrationPlugin

export LD_LIBRARY_PATH=$build/installed-qt/lib:$build/lib
for project in library executable; do
    (cd generator && ../installed-qt/bin/qmake -o Makefile.$project \
        "$native/QtJambiGenerator/$project.pro" QTJAMBI_PATCH_VERSION=2 &&
        make -s -j "$(nproc)" -f Makefile.$project)
done
include_directories=$qt/include:$native/QtJambiGenerator/targets:$native
include_directories=$include_directories:$JAVA_HOME/include:$JAVA_HOME/include/linux
bin/QtJambiGenerator \
    "--import-directories=$native/QtJambiGenerator" "--output-directory=$build/generated" \
    "--include-directories=$include_directories" \
    -DQTJAMBI_GENERATOR_RUNNING

common_flags="$section_flags -fPIC -O2 -std=c++17 -fvisibility=hidden -fvisibility-inlines-hidden
    -fpermissive -ftemplate-depth=20000 -w -DNDEBUG -DQT_NO_DEBUG -DQT_CORE_LIB -DQT_GUI_LIB
    -DQTJAMBI_PATCH_VERSION=2 -DQT_DISABLE_DEPRECATED_UP_TO=0x050000"
for directory in "$build/qtbase/mkspecs/linux-g++" "$qt"/include{,/QtCore,/QtGui} \
        "$qt"/include/QtCore/6.8.2{,/QtCore} "$qt"/include/QtGui/6.8.2{,/QtGui} \
        "$generated"{,/QtJambiCore,/QtJambiGui} "$native" "$JAVA_HOME"/include{,/linux}; do
    common_flags="$common_flags -I$directory"
done

# Writes the build of the sources in the standard input. A precompiled header needs the flags of the
# sources that include it.
write_compilations() { # $1=name, $2=module, $3=header, $4=flags
    mkdir -p "$objects/$1"
    echo "#include \"$native/$2/$3\"" > "$objects/$1/header.h"
    echo "build $objects/$1/header.h.gch: header $objects/$1/header.h"
    echo "  flags = -I$native/$2 $4"
    while read -r source; do
        object=$objects/$1/$(basename "$source" .cpp).o
        echo "build $object: source $source | $objects/$1/header.h.gch"
        echo "  flags = -I$native/$2 $4 -include $objects/$1/header.h"
    done
}
list_sources() { # $1=directory, rest=the names to leave out
    local directory=$1
    shift
    find "$directory" -maxdepth 1 -name '*.cpp' $(printf '! -name %s ' "$@")
}
list_generated() { # $1=module, $2=list
    sed -n "s|^$1/.*|$generated/&_shell.cpp|p" "$shared/$2"
}
qtjambi_sources=$(list_sources "$native/QtJambi" containeraccess_linkedlist.cpp \
    containeraccess_vector.cpp variant.cpp)
Core_sources=$(list_sources "$native/QtJambiCore" QLinkedList_shell.cpp QVector_shell.cpp)
Gui_sources=$native/QtJambiGui/impl.cpp
{
    echo "rule header"
    echo "  command = g++ $(echo $common_flags) \$flags -x c++-header \$in -o \$out"
    echo "rule source"
    echo "  command = g++ $(echo $common_flags) \$flags -c \$in -o \$out"
    write_compilations QtJambi QtJambi qtjambi_pch.h "" <<< "$qtjambi_sources"
    for module in Core Gui; do
        module_sources=${module}_sources
        class_sources=$(list_generated QtJambi$module classes.txt)
        type_sources=$(list_generated QtJambi$module types.txt)
        # The start of a module registers all of its types: only the compiled ones here.
        cat $qtjambi_sources ${!module_sources} $class_sources $type_sources |
            sed -nE 's/^void (initialize_meta_info_[A-Za-z0-9_]+)\(\)[[:space:]]*\{.*/\1/p' \
            > "$objects/compiled.$module.txt"
        awk 'NR == FNR { compiled[$1]; next }
            match($0, /initialize_meta_info_[A-Za-z0-9_]+\(\);/) &&
                !(substr($0, RSTART, RLENGTH - 3) in compiled) { next }
            { sub(/JNI_ONLOAD\(/, "JNI_OnLoad_QtJambi" module "("); print }' module=$module \
            "$objects/compiled.$module.txt" "$generated/QtJambi$module/metainfo.cpp" \
            > "$objects/metainfo.$module.cpp"
        write_compilations $module QtJambi$module pch_p.h "" \
            <<< "${!module_sources}"$'\n'"$class_sources"$'\n'"$objects/metainfo.$module.cpp"
        write_compilations $module.types QtJambi$module pch_p.h -DJNIEXPORT= <<< "$type_sources"
    done
    echo '#include <QtPlugin>
Q_IMPORT_PLUGIN(QOffscreenIntegrationPlugin)' > "$objects/plugin.cpp"
    write_compilations plugin QtJambi qtjambi_pch.h "" <<< "$objects/plugin.cpp"
} > "$objects/build.ninja"
ninja -C "$objects"

add_library() { # $1=name, rest=what g++ links
    g++ -shared -static-libstdc++ -static-libgcc -Wl,--gc-sections,-s,-soname,"$1" \
        -o "$libraries/$1" "${@:2}"
}
echo '{ global: Java_*; JNI_OnLoad*; local: *; };' > "$objects/exported.map"
# QtJambi and QtJambiCore both define a few functions, the same way.
add_library libQtJambi.so.6 -Wl,--version-script="$objects/exported.map",-z,muldefs \
    "$objects"/{QtJambi,Core,Core.types,Gui,Gui.types,plugin}/*.o \
    "$qt/plugins/platforms/libqoffscreen.a" "$qt"/lib/libQt6{Gui,Core}.a \
    "$qt"/lib/libQt6Bundled*.a -lfontconfig -lfreetype -ldl -lpthread
for module in Core Gui; do
    echo '' > "$objects/Qt$module.c"
    add_library libQt6$module.so.6 -x c "$objects/Qt$module.c"
    echo "int JNI_OnLoad_QtJambi$module(void *vm, void *reserved);
int JNI_OnLoad(void *vm, void *reserved) { return JNI_OnLoad_QtJambi$module(vm, reserved); }" \
        > "$objects/QtJambi$module.c"
    add_library libQtJambi$module.so.6 -Wl,-rpath,'$ORIGIN' -x c "$objects/QtJambi$module.c" \
        -x none -L "$libraries" -l:libQtJambi.so.6
done
