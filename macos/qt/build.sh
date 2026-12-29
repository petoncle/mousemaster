#!/bin/bash
# Builds the Qt frameworks of mousemaster in $1/libraries, from sources that it downloads. The
# QtJambi framework is Qt and QtJambi with only the parts that mousemaster uses, and the other
# frameworks only have the names that QtJambi loads.
# src/main/qt/classes.txt has the classes that Java can call: a call to another class throws an
# UnsatisfiedLinkError. src/main/qt/types.txt has the types that QtJambi only converts.
# Needs cmake and ninja, and the JDK of JAVA_HOME. The frameworks are for the processor of this Mac.
set -euo pipefail
shared=$(cd "$(dirname "$0")/../../src/main/qt" && pwd)
cd "$1"
build=$PWD
# The packages of an installed Qt 6.8.2, which QtJambi's generator needs.
packages_url=https://download.qt.io/online/qtsdkrepository/mac_x64/desktop/qt6_682/qt6_682/qt.qt6.682.clang_64/6.8.2-0-202501260836
package_sha256s='qtbase 7d7634ee7bdc6594961dd745fed9c1f8b6cef862d3442531231d8cf3c183210b
qtdeclarative 1c007fa8fade95a01dfd05f3dac10cb9880e189090312be7a7794c1755aa73be'
architecture=$(uname -m)
qt=$build/qt
generated=$build/generated/cpp
objects=$build/objects
native=$build/qtjambi/src/cpp
libraries=$build/libraries
# A header of Qt 6.8.2 calls __yield without its declaration, which clang refuses since Xcode 26.
yield_flag=-Wno-implicit-function-declaration
mkdir installed-qt qt generator generated objects libraries

while read -r name url commit; do
    git init -q "$name"
    git -C "$name" fetch -q --depth 1 "$url" "$commit"
    git -C "$name" checkout -q FETCH_HEAD
done < "$shared/repositories.txt"
git -C qtjambi apply "$shared/qtjambi-generator.patch"
while read -r package sha256; do
    curl -sSfL -o "$package.7z" \
        "$packages_url$package-MacOS-MacOS_14-Clang-MacOS-MacOS_14-X86_64-ARM64.7z"
    echo "$sha256  $package.7z" | shasum -a 256 -c
    (cd installed-qt && cmake -E tar xf "../$package.7z")
done <<< "$package_sha256s"

# The check of the Xcode version fails with the command line tools alone.
(cd qt && ../qtbase/configure -release -static -no-framework -opensource -confirm-license \
    -nomake examples -nomake tests -no-opengl -no-dbus -no-icu -no-openssl -qt-zlib -qt-harfbuzz \
    -qt-pcre -no-widgets -no-pch -- -DCMAKE_OSX_ARCHITECTURES="$architecture" \
    -DCMAKE_CXX_FLAGS=$yield_flag -DCMAKE_OBJCXX_FLAGS=$yield_flag \
    -DQT_FORCE_WARN_APPLE_SDK_AND_XCODE_CHECK=ON \
    $(sed 's/.*/-DQT_FEATURE_&=OFF/' "$shared/disabled-features.txt"))
cmake --build qt --target Core Gui QCocoaIntegrationPlugin

for project in library executable; do
    (cd generator && ../installed-qt/bin/qmake -o Makefile.$project \
        "$native/QtJambiGenerator/$project.pro" QTJAMBI_PATCH_VERSION=2 \
        QMAKE_APPLE_DEVICE_ARCHS="$architecture" QMAKE_CXXFLAGS+=$yield_flag \
        CONFIG+=sdk_no_version_check &&
        make -s -j "$(sysctl -n hw.ncpu)" -f Makefile.$project)
done
DYLD_FRAMEWORK_PATH=$build/installed-qt/lib DYLD_LIBRARY_PATH=$build/lib bin/QtJambiGenerator \
    "--import-directories=$native/QtJambiGenerator" "--output-directory=$build/generated" \
    "--include-directories=$qt/include:$native/QtJambiGenerator/targets:$native:$JAVA_HOME/include:$JAVA_HOME/include/darwin" \
    -DQTJAMBI_GENERATOR_RUNNING

flags="-arch $architecture -mmacosx-version-min=12.0"
# The headers of Xcode 26 do not define _VSTD, which QtJambi uses.
common_flags="$flags -D_VSTD=std -O2 -std=c++17 -fvisibility=hidden -fvisibility-inlines-hidden -fpermissive
    -ftemplate-depth=20000 -w -DNDEBUG -DQT_NO_DEBUG -DQT_CORE_LIB -DQT_GUI_LIB
    -DQTJAMBI_PATCH_VERSION=2 -DQT_DISABLE_DEPRECATED_UP_TO=0x050000"
for directory in "$build/qtbase/mkspecs/macx-clang" "$qt"/include{,/QtCore,/QtGui} \
        "$qt"/include/QtCore/6.8.2{,/QtCore} "$qt"/include/QtGui/6.8.2{,/QtGui} \
        "$generated"{,/QtJambiCore,/QtJambiGui} "$native" "$JAVA_HOME"/include{,/darwin}; do
    common_flags="$common_flags -I$directory"
done

# Writes the build of the sources in the standard input.
write_compilations() { # $1=name, $2=module, $3=header, $4=flags
    echo "build $objects/$1.pch: header $native/$2/$3"
    echo "  flags = -I$native/$2 $4"
    while read -r source; do
        echo "build $objects/$1/$(basename "$source" .cpp).o: source $source | $objects/$1.pch"
        echo "  flags = -I$native/$2 $4 -include-pch $objects/$1.pch"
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
    echo "  command = clang++ $(echo $common_flags) \$flags -x c++-header \$in -o \$out"
    echo "rule source"
    echo "  command = clang++ $(echo $common_flags) \$flags -c \$in -o \$out"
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
Q_IMPORT_PLUGIN(QCocoaIntegrationPlugin)' > "$objects/plugin.cpp"
    write_compilations plugin QtJambi qtjambi_pch.h "" <<< "$objects/plugin.cpp"
} > "$objects/build.ninja"
ninja -C "$objects"

add_framework() { # $1=name, $2=version, rest=what clang links
    local framework=$libraries/$1.framework
    mkdir -p "$framework/Versions/$2/Resources"
    ln -s "$2" "$framework/Versions/Current"
    ln -s "Versions/Current/$1" "$framework/$1"
    ln -s Versions/Current/Resources "$framework/Resources"
    cat > "$framework/Versions/$2/Resources/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN"
        "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleExecutable</key><string>$1</string>
    <key>CFBundleIdentifier</key><string>petoncle.mousemaster.$1</string>
    <key>CFBundlePackageType</key><string>FMWK</string>
</dict>
</plist>
PLIST
    clang++ $flags -dynamiclib -Wl,-dead_strip,-x -install_name "@rpath/$1.framework/Versions/$2/$1" \
        -Wl,-rpath,@loader_path/../../.. -o "$framework/Versions/$2/$1" "${@:3}"
}
# QtJambi and QtJambiCore both define a few functions, the same way: the ones of QtJambiCore become
# private.
list_functions() {
    nm -mU "$1" | awk '/ external / && !/ weak / { print $NF }' | sort
}
comm -12 <(list_functions "$objects/QtJambi/java.o") <(list_functions "$objects/Core/utils.o") \
    > "$objects/duplicates.txt"
nmedit -R "$objects/duplicates.txt" "$objects/Core/utils.o"
add_framework QtJambi 6 -Wl,-exported_symbol,'_Java_*' -Wl,-exported_symbol,'_JNI_OnLoad*' \
    "$objects"/{QtJambi,Core,Core.types,Gui,Gui.types,plugin}/*.o \
    "$qt/plugins/platforms/libqcocoa.a" "$qt"/lib/libQt6{Gui,Core}.a "$qt"/lib/libQt6Bundled*.a \
    $(printf -- '-framework %s ' AppKit ApplicationServices Carbon CoreFoundation CoreGraphics \
        CoreServices CoreText CoreVideo DiskArbitration Foundation ImageIO IOKit IOSurface Metal \
        QuartzCore Security UniformTypeIdentifiers)
for module in Core Gui; do
    echo '' > "$objects/Qt$module.c"
    add_framework Qt$module A -x c "$objects/Qt$module.c"
    echo "int JNI_OnLoad_QtJambi$module(void *vm, void *reserved);
int JNI_OnLoad(void *vm, void *reserved) { return JNI_OnLoad_QtJambi$module(vm, reserved); }" \
        > "$objects/QtJambi$module.c"
    add_framework QtJambi$module 6 -F "$libraries" -framework QtJambi -x c "$objects/QtJambi$module.c"
done
