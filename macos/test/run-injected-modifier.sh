#!/bin/bash
# Asserts that a modifier that another app sends is read as pressed, then released, whatever flags
# the app sets. Some apps set only the bit of either side, which stays set in the release of one
# command key while the other is down. One release comes after a keyboard layout change, which
# resets the keyboard.
#
#   QT_LIB=~/Qt/6.8.2/macos/lib ./macos/test/run-injected-modifier.sh
#
# Needs the karabiner driver activated, root, Input Monitoring and Accessibility.
set -u
here=$(cd "$(dirname "$0")" && pwd)
CONFIG=/tmp/mousemaster-injected-modifier.properties
OUT=/tmp/injected-modifier.out
cd "$here/../.." || exit 1
. "$here/mousemaster.sh"
FAILED=0
PROBE=/tmp/injected-modifier-probe
clang -framework AppKit -framework ApplicationServices -o "$PROBE" "$here/probe.m" || exit 1

modes() { grep -oE 'Switching to [a-z0-9-]+' "$1" | sed 's/Switching to //' | tr '\n' ' '; }

# 0x37 is the left command and 0x36 the right command. 0x100000 is the bit of either side.
post() { # $1=virtual key code, $2=flags, $3=modes expected, $4=description
    local before after
    before=$(modes "$OUT")
    "$PROBE" post "$1" "$2"
    sleep 0.5
    after=$(modes "$OUT")
    [ "${after#"$before"}" = "$3" ] && echo "  ok   $4" \
        || { echo "  FAIL $4: '${after#"$before"}', expected '$3'"; FAILED=1; }
}

cp "$here/injected-modifier.properties" "$CONFIG" || exit 1
start_mousemaster "$OUT" "1000"
wait_for "$OUT" "Finished simulating keys"
assert_ran "$OUT" || { stop_mousemaster; exit 1; }
post 37 100000 "a-mode " "a press with only the bit of either side"
post 36 100000 "" "a press of the right command"
post 37 100000 "idle-mode " "the release of the left command while the right command is down"
post 36 0 "" "the release of the right command"
post 37 100000 "a-mode " "a second press"
post 36 100000 "" "a second press of the right command"
# Written in place: an atomic rename is not an ENTRY_MODIFY.
sed 's/us-qwerty/uk-qwerty/' "$here/injected-modifier.properties" > "$CONFIG"
wait_for "$OUT" "Reloaded configuration"
# The reload switches to idle-mode right after its log line.
sleep 0.5
post 37 100000 "" "the same release after the layout change"
post 36 0 "" "the release of the right command after the layout change"
post 37 100000 "a-mode " "a third press"
post 37 0 "idle-mode " "a release with no flag"
stop_mousemaster
assert_no_exception "$OUT" || FAILED=1

echo
[ $FAILED -eq 0 ] && echo "INJECTED MODIFIER PASSED" || echo "INJECTED MODIFIER FAILED"
exit $FAILED
