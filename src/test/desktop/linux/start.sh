#!/bin/bash
# Runs in a virtual machine:
# start.sh mousemaster <configuration> | probe [sandbox] [arguments] | session <command> | stop
for process in $(pgrep -u tester); do
    variables=$(tr '\0' '\n' 2>/dev/null < "/proc/$process/environ" |
        grep -E -e '^(DISPLAY|XAUTHORITY|WAYLAND_DISPLAY|XDG_CURRENT_DESKTOP)=' \
            -e '^(SWAYSOCK|HYPRLAND_INSTANCE_SIGNATURE)=')
    [[ $variables == *DISPLAY=:* ]] && export $variables && break
done
# Only this renderer of GTK works with the X server of the virtual machine.
[ -n "${WAYLAND_DISPLAY:-}" ] || export GSK_RENDERER=cairo
# Without this input method, GTK composes no dead keys on Sway and Hyprland.
[ -n "${SWAYSOCK:-}${HYPRLAND_INSTANCE_SIGNATURE:-}" ] && export GTK_IM_MODULE=gtk-im-context-simple

# pgrep no longer finds a process that is ending, but the process still has the lock of the single
# instance.
stop() {
    processes=$(pgrep -f -- --configuration-file=) || return 0
    kill $processes
    for _ in $(seq 100); do
        kill -0 $processes 2> /dev/null || return 0
        sleep 0.05
    done
    echo "mousemaster does not stop" >&2
    exit 1
}

case $1 in
mousemaster)
    stop
    cd ~/mousemaster || exit 1
    program=(java -Djava.library.path=qt --enable-native-access=ALL-UNNAMED
        --add-modules jdk.incubator.vector
        --add-exports java.base/sun.misc=ALL-UNNAMED -cp "classes:lib/*"
        mousemaster.platform.linux.LinuxMain)
    [ -x ./mousemaster ] && program=(./mousemaster)
    : > /tmp/mousemaster.log
    setsid "${program[@]}" "--configuration-file=$2" --log-level=DEBUG \
        > /tmp/mousemaster.log 2>&1 < /dev/null &
    ;;
probe)
    pkill -KILL -f probe.py
    rm -f /tmp/probe.log
    chmod +x /tmp/probe.py
    sandbox=()
    [[ " $* " != *" sandbox "* ]] || sandbox=(unshare --user --map-current-user --pid --fork)
    setsid "${sandbox[@]}" /tmp/probe.py /tmp/probe.log "${@:2}" > /tmp/probe.out 2>&1 < /dev/null &
    for _ in $(seq 200); do
        [ ! -s /tmp/probe.log ] || exit 0
        sleep 0.05
    done
    echo "the probe window does not open: $(cat /tmp/probe.out)" >&2
    exit 1
    ;;
session) eval "$2" ;;
stop)
    pkill -KILL -f probe.py
    stop
    ;;
esac
