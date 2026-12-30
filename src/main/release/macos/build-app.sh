#!/bin/bash
# Assembles target/mousemaster.app around the native image, so the binary is relocatable: it finds
# the Qt frameworks of target/qt next to itself.
#
#   ./src/main/release/macos/build-app.sh
set -e
root=$(cd "$(dirname "$0")/../../../.." && pwd)
APP=$root/target/mousemaster.app
# Read rather than repeated, so the bundle cannot claim a version the build is not.
VERSION=$(sed -n 's/^version=//p' "$root/target/classes/application.properties")

[ -x "$root/target/mousemaster" ] || { echo "build the native image first"; exit 1; }

rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS"

cp "$root/target/mousemaster" "$APP/Contents/MacOS/mousemaster"
cp -R "$root/target/qt" "$APP/Contents/Frameworks"

cat > "$APP/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN"
        "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleExecutable</key><string>mousemaster</string>
    <key>CFBundleIdentifier</key><string>petoncle.mousemaster</string>
    <key>CFBundleName</key><string>mousemaster</string>
    <key>CFBundlePackageType</key><string>APPL</string>
    <key>CFBundleShortVersionString</key><string>$VERSION</string>
    <key>NSHighResolutionCapable</key><true/>
    <!-- An overlay, not an app with a dock icon or a menu bar. -->
    <key>LSUIElement</key><true/>
</dict>
</plist>
PLIST

# Nested code has to be signed before the bundle that contains it, and a signing failure is
# reported rather than aborting, so the build says which part failed.
set +e
for nested in "$APP"/Contents/Frameworks/*.framework; do
    codesign --force --sign - "$nested" 2>&1 | sed 's/^/  /'
done
# Ad hoc is enough: Apple Silicon kills unsigned code, and nothing keys off the identity. TCC
# grants a terminal-launched mousemaster the permissions of the terminal, not of the bundle.
codesign --force --sign - "$APP" 2>&1 | sed 's/^/  /'
set -e
echo "built $APP ($(du -sh "$APP" | cut -f1))"
codesign -dvv "$APP" 2>&1 | grep -E "Identifier=|Signature=|CDHash=" | sed 's/^/  /'
