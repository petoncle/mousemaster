#!/bin/bash
# Runs in a virtual machine:
# start.sh mousemaster <configuration> | probe [sandbox] [arguments] | session <command> | stop
# Each variable comes from the newest process that has it. niri runs in cage, and the process of
# niri has the variables of cage. Only the programs that Wayfire starts have its socket.
export $(for process in $(pgrep -u tester | sort -rn); do
        tr '\0' '\n' 2>/dev/null < "/proc/$process/environ"
    done | grep -E -e '^(DISPLAY|XAUTHORITY|WAYLAND_DISPLAY|XDG_CURRENT_DESKTOP)=' \
        -e '^(SWAYSOCK|HYPRLAND_INSTANCE_SIGNATURE|NIRI_SOCKET|WAYFIRE_SOCKET|UMBRIEL_SOCKET)=' \
        -e '^MANGO_INSTANCE_SIGNATURE=' |
    awk -F= '!seen[$1]++')
# Only this renderer of GTK works with the X server of the virtual machine.
[ -n "${WAYLAND_DISPLAY:-}" ] || export GSK_RENDERER=cairo
# Without this input method, GTK composes no dead keys on the compositors other than GNOME and KDE.
[ -n "${WAYLAND_DISPLAY:-}" ] && [[ ${XDG_CURRENT_DESKTOP:-} != *GNOME* ]] &&
    [ "${XDG_CURRENT_DESKTOP:-}" != KDE ] && export GTK_IM_MODULE=gtk-im-context-simple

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
