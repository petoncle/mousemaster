#!/bin/bash
# The virtual machines of the Linux desktops: sway, kde, gnome, x11, hyprland, labwc, river,
# wayfire, niri, cosmic, scroll, swayfx, mango, umbriel and budgie. On macOS, they have an ARM
# processor. In a WSL distribution, they have an x86-64 processor, and the script runs as root.
# Hyprland runs on Debian, because Fedora has no Hyprland package.
# Needs QEMU and Python 3. In WSL, it also needs xorriso, curl and novnc.
#
# Once, in this order:
#   vm.sh build-base                  makes the base images from the Fedora and Debian cloud images
#   vm.sh build-builder               makes the machine that compiles, from the Ubuntu cloud image
#   vm.sh build <desktop>...          makes the images of the desktops
# After a change of the code:
#   vm.sh compile                     compiles this checkout in the builder
#   vm.sh deploy <desktop>...         starts the desktops, and copies the classes to them
# Or with the native image:
#   vm.sh compile -Pnative package
#   vm.sh deploy-native <desktop>...
# After a change of guest-session.sh, of guest-<desktop>.sh, of the GNOME extension or of the udev
# rules:
#   vm.sh build <desktop>...
# The unit tests on Linux:
#   vm.sh compile -DskipTests=false test
# Then src/test/desktop/linux/run.py checks the desktops. The other commands:
#   vm.sh start <desktop>             starts the builder, or a desktop on a copy of its image
#   vm.sh view <desktop>              starts it, and prints the page that shows it (WSL only)
#   vm.sh stop <desktop>              stops it: a desktop starts again from its image
#   vm.sh ssh <desktop> [command]     runs a command as the desktop user
#   vm.sh qmp <desktop> <json>        sends a command to QEMU
#   vm.sh screenshot <desktop> <file.png> [screen]
#   vm.sh second-screen <desktop> <width> <height>
#                                     sets the size of the second screen, 0 0 unplugs it
set -euo pipefail

if [ "$(uname)" = Darwin ]; then
    vm_directory=$HOME/linux-vm
    PATH=/opt/homebrew/bin:$PATH
    qemu=(qemu-system-aarch64 -machine "virt,accel=hvf" -bios edk2-aarch64-code.fd)
    gpu=virtio-gpu-pci
    fedora_processor=aarch64
    debian_processor=arm64
else
    vm_directory=/vm
    qemu=(qemu-system-x86_64 -machine "q35,accel=kvm,i8042=off" -vga none)
    gpu=virtio-vga
    fedora_processor=x86_64
    debian_processor=amd64
fi
fedora_url=https://download.fedoraproject.org/pub/fedora/linux/releases/45/Cloud
fedora_url=$fedora_url/$fedora_processor/images
fedora_url=$fedora_url/Fedora-Cloud-Base-Generic-45-1.4.$fedora_processor.qcow2
debian_url=https://cloud.debian.org/images/cloud/forky/daily/latest
debian_url=$debian_url/debian-14-generic-$debian_processor-daily.qcow2
ubuntu_url=https://cloud-images.ubuntu.com/noble/current/noble-server-cloudimg-$debian_processor.img
images_directory=$vm_directory/images
run_directory=$vm_directory/run
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
mkdir -p "$images_directory" "$run_directory"

machine_index() {
    case $1 in
        fedora-base) echo 0 ;;
        sway) echo 1 ;;
        kde) echo 2 ;;
        gnome) echo 3 ;;
        x11) echo 4 ;;
        builder) echo 5 ;;
        hyprland) echo 6 ;;
        debian-base) echo 7 ;;
        labwc) echo 8 ;;
        river) echo 9 ;;
        wayfire) echo 10 ;;
        niri) echo 11 ;;
        cosmic) echo 12 ;;
        scroll) echo 13 ;;
        swayfx) echo 14 ;;
        mango) echo 15 ;;
        umbriel) echo 16 ;;
        budgie) echo 17 ;;
        *) echo "Unknown desktop $1" >&2; exit 2 ;;
    esac
}

ssh_vm() {
    local name=$1; shift
    ssh -q -i "$vm_directory/key" -p $((2200 + $(machine_index "$name"))) \
        -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o ConnectTimeout=3 \
        tester@127.0.0.1 "$@"
}

# After a crash of the computer, the process id can be the one of another program.
running() {
    local process
    process=$(cat "$run_directory/$1.pid" 2> /dev/null) || return 1
    ps -ww -o args= -p "$process" | grep -q -- "-name $1 "
}

# QEMU would lose the disk of a running machine if we made the disk again.
expect_stopped() {
    if running "$1"; then
        echo "$1 already runs" >&2
        exit 1
    fi
}

start_qemu() {
    local name=$1 disk=$2 index
    shift 2
    index=$(machine_index "$name")
    "${qemu[@]}" -name "$name" -cpu host \
        -smp "${CPUS:-4}" -m "${MEMORY:-3072}" \
        -drive "file=$disk,if=virtio,discard=unmap,cache=unsafe" \
        -netdev "user,id=net0,hostfwd=tcp:127.0.0.1:$((2200 + index))-:22" \
        -device virtio-net-pci,netdev=net0 -device virtio-rng-pci \
        -device "$gpu,id=gpu0,max_outputs=2,xres=1920,yres=1080" \
        -device qemu-xhci,id=usb -device usb-kbd,id=keyboard0,bus=usb.0 \
        -device usb-mouse,id=mouse0,bus=usb.0 \
        -vnc "127.0.0.1:$((20 + index)),websocket=$((5700 + index)),display=gpu0,head=0" \
        -vnc "127.0.0.1:$((40 + index)),display=gpu0,head=1" \
        -qmp "unix:$run_directory/$name.qmp,server=on,wait=off" \
        -serial "file:$run_directory/$name.serial.log" \
        -pidfile "$run_directory/$name.pid" -daemonize "$@"
}

wait_ssh() {
    local name=$1 deadline=$((SECONDS + 90))
    until ssh_vm "$name" true 2>/dev/null; do
        if ! running "$name"; then
            echo "$name stopped. The end of its serial log:" >&2
            tail -20 "$run_directory/$name.serial.log" >&2
            exit 1
        fi
        if [ $SECONDS -ge $deadline ]; then
            echo "$name gave no ssh in time. The end of its serial log:" >&2
            tail -20 "$run_directory/$name.serial.log" >&2
            exit 1
        fi
        sleep 0.5
    done
}

# Waits for the process of the panel, or for the process of the background, and for the end of the
# splash screen of KDE Plasma, which covers the windows.
wait_session() {
    ssh_vm "$1" 'for i in $(seq 150); do
        pgrep -u tester -x \
            "swaybg|hyprpaper|cosmic-panel|plasmashell|gnome-shell|xfce4-panel|budgie-panel" \
            >/dev/null && ! pgrep -u tester -x ksplashqml >/dev/null &&
            exit 0
        sleep 0.2
    done; echo "The desktop did not start" >&2; exit 1'
}

# GNOME Shell reads its extensions when its session starts, so the session starts again with the
# extension of the build. The extension is ready when it answers.
install_gnome_extension() {
    ssh_vm "$1" 'extensions=~/.local/share/gnome-shell/extensions &&
        mkdir -p "$extensions" && rm -rf "$extensions/mousemaster@petoncle.github.io" &&
        cp -r mousemaster/mousemaster@petoncle.github.io "$extensions/" &&
        shell=$(pgrep -u tester -x gnome-shell) && sudo systemctl restart gdm &&
        for i in $(seq 300); do kill -0 "$shell" 2>/dev/null || break; sleep 0.1; done &&
        export DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/$(id -u)/bus &&
        for i in $(seq 300); do
            gdbus call --session --dest org.gnome.Shell --object-path /mousemaster \
                --method mousemaster.GnomeExtension.placesOverlay >/dev/null 2>&1 && exit 0
            sleep 0.1
        done; echo "The GNOME extension did not start" >&2; exit 1'
}

qmp() {
    python3 "$here/machine.py" "$1" "$2"
}

power_off() {
    local name=$1 deadline=$((SECONDS + 60))
    ssh_vm "$name" sudo systemctl poweroff || true
    while running "$name"; do
        if [ $SECONDS -ge $deadline ]; then
            echo "$name did not power off" >&2
            exit 1
        fi
        sleep 0.5
    done
}

build_from_cloud() {
    local name=$1 cloud_image=$images_directory/cloud-$1.qcow2
    expect_stopped "$name"
    trap "stop $name" EXIT
    if [ ! -f "$cloud_image" ]; then
        curl -fL --progress-bar -o "$cloud_image.part" "$2"
        mv "$cloud_image.part" "$cloud_image"
    fi
    [ -f "$vm_directory/key" ] || ssh-keygen -q -t ed25519 -N '' -f "$vm_directory/key"
    local seed=$run_directory/$name-seed
    mkdir -p "$seed"
    printf 'instance-id: %s\nlocal-hostname: linux-vm\n' "$name" > "$seed/meta-data"
    cat > "$seed/user-data" <<EOF
#cloud-config
users:
  - name: tester
    groups: [wheel]
    shell: /bin/bash
    sudo: "ALL=(ALL) NOPASSWD:ALL"
    lock_passwd: false
    plain_text_passwd: tester
    ssh_authorized_keys:
      - $(cat "$vm_directory/key.pub")
growpart: {mode: auto, devices: ["/"]}
EOF
    if [ "$(uname)" = Darwin ]; then
        hdiutil makehybrid -quiet -ov -iso -joliet -default-volume-name cidata \
            -o "$run_directory/$name-seed.iso" "$seed"
    else
        xorriso -as mkisofs -quiet -V cidata -J -r -o "$run_directory/$name-seed.iso" "$seed"
    fi
    qemu-img create -q -f qcow2 -F qcow2 -b "$cloud_image" "$images_directory/$name.qcow2" 30G
    CPUS=8 start_qemu "$name" "$images_directory/$name.qcow2" -cdrom "$run_directory/$name-seed.iso"
    wait_ssh "$name"
    ssh_vm "$name" 'cloud-init status --wait >/dev/null; sudo bash -s' < "$here/guest-$name.sh"
    power_off "$name"
}

build_desktop() {
    local name=$1 base=fedora-base
    [ "$name" != hyprland ] || base=debian-base
    expect_stopped "$name"
    trap "stop $name" EXIT
    qemu-img create -q -f qcow2 -F qcow2 -b "$images_directory/$base.qcow2" \
        "$images_directory/$name.qcow2"
    start_qemu "$name" "$images_directory/$name.qcow2"
    wait_ssh "$name"
    tar -C "$here/../../../../main/release/linux" -cf - 70-mousemaster.rules gnome-extension |
        ssh_vm "$name" 'tar -xf - -C /tmp'
    cat "$here/guest-session.sh" "$here/guest-$name.sh" |
        ssh_vm "$name" 'sudo bash -euo pipefail -s'
    power_off "$name"
}

build_desktops() {
    local name pid pids=() failed=0
    for name in "$@"; do
        (
            if CPUS=2 bash "$here/vm.sh" build-one "$name" \
                > "$run_directory/build-$name.log" 2>&1; then
                echo "$name: built"
            else
                echo "$name: FAILED"
                tail -25 "$run_directory/build-$name.log"
                exit 1
            fi
        ) &
        pids+=($!)
    done
    for pid in "${pids[@]}"; do
        wait "$pid" || failed=1
    done
    return $failed
}

start() {
    local name=$1 disk=$run_directory/$1.qcow2
    expect_stopped "$name"
    if [ "$name" = builder ]; then
        disk=$images_directory/$name.qcow2
        local CPUS=8 MEMORY=8192
    else
        qemu-img create -q -f qcow2 -F qcow2 -b "$images_directory/$name.qcow2" "$disk"
    fi
    start_qemu "$name" "$disk"
    wait_ssh "$name"
    [ "$name" = builder ] || wait_session "$name"
}

compile() {
    [ $# -gt 0 ] || set -- compile
    running builder || start builder
    # Maven does not compile a source again when its class is newer.
    tar -C "$here/../../../../.." -cf - pom.xml mvnw .mvn src configuration docs |
        ssh_vm builder 'mkdir -p mousemaster && cd mousemaster &&
            rm -rf src configuration docs target/classes target/test-classes \
                target/mousemaster &&
            tar -xf -'
    # A Windows checkout has CRLF line ends. The builder has no git repository.
    ssh_vm builder "cd mousemaster && sed -i 's/\r$//' mvnw &&
        sh mvnw -q -DskipTests -Dmaven.gitcommitid.skip=true $*"
}

deploy_archive() {
    local archive=$1 name pid pids=() failed=0
    shift
    for name in "$@"; do
        (
            running "$name" || start "$name"
            ssh_vm "$name" 'rm -rf mousemaster && cat > /tmp/archive && tar -xf /tmp/archive' \
                < "$archive"
            [ "$name" != gnome ] || install_gnome_extension "$name"
        ) &
        pids+=($!)
    done
    for pid in "${pids[@]}"; do
        wait "$pid" || failed=1
    done
    return $failed
}

expect_builder() {
    if ! running builder; then
        echo "the builder does not run: run vm.sh compile first" >&2
        exit 1
    fi
}

deploy() {
    expect_builder
    ssh_vm builder 'cd mousemaster &&
        rm -rf target/lib &&
        sh mvnw -q dependency:copy-dependencies -DoutputDirectory=target/lib >&2 &&
        tar -czf - --transform "s,^gnome-extension,mousemaster@petoncle.github.io," \
            --transform "s,^,mousemaster/," -C target classes lib qt \
            -C ../src/main/release/linux gnome-extension' \
        > "$run_directory/classes.tar.gz"
    deploy_archive "$run_directory/classes.tar.gz" "$@"
}

deploy_native() {
    expect_builder
    ssh_vm builder 'cd mousemaster && src/main/release/linux/build-archive.sh >&2 &&
        cat target/mousemaster-linux-*.tar.xz' > "$run_directory/native.tar.xz"
    deploy_archive "$run_directory/native.tar.xz" "$@"
}

stop() {
    machine_index "$1" > /dev/null
    # Only the builder keeps its disk.
    if [ "$1" = builder ] && running builder; then
        (power_off builder) || true
    fi
    if running "$1"; then
        kill "$(cat "$run_directory/$1.pid")"
        while running "$1"; do sleep 0.1; done
    fi
}

view() {
    local name=$1 page=http://localhost:6080/vnc.html
    running "$name" || start "$name"
    # The browser gives absolute mouse positions, which a USB mouse cannot send.
    if ! qmp "$name" '{"execute":"human-monitor-command","arguments":
            {"command-line":"info usb"}}' | grep -q tablet0; then
        qmp "$name" '{"execute":"device_add","arguments":
            {"driver":"usb-tablet","id":"tablet0","bus":"usb.0"}}' >/dev/null
    fi
    if ! (exec 3<>/dev/tcp/127.0.0.1/6080) 2>/dev/null; then
        setsid python3 -m http.server 6080 --bind 127.0.0.1 --directory /usr/share/novnc \
            >/dev/null 2>&1 < /dev/null &
        sleep 0.5
    fi
    echo "$page?host=localhost&port=$((5700 + $(machine_index "$name")))&autoconnect=1&resize=scale"
}

command=${1:?a command}
shift
case $command in
    build-base)
        for name in fedora-base debian-base sway kde gnome x11 hyprland labwc river wayfire niri \
            cosmic scroll swayfx mango umbriel budgie; do
            expect_stopped "$name"
        done
        # The disk of a desktop has only its differences from the disk of its base.
        for name in sway kde gnome x11 hyprland labwc river wayfire niri cosmic scroll swayfx \
            mango umbriel budgie; do
            rm -f "${images_directory:?}/$name.qcow2"
        done
        build_from_cloud fedora-base "$fedora_url"
        build_from_cloud debian-base "$debian_url" ;;
    build-builder) build_from_cloud builder "$ubuntu_url" ;;
    build) build_desktops "$@" ;;
    build-one) build_desktop "${1:?a desktop}" ;;
    compile) compile "$@" ;;
    deploy) deploy "$@" ;;
    deploy-native) deploy_native "$@" ;;
    start) start "${1:?a desktop}" ;;
    stop) stop "${1:?a desktop}" ;;
    view) view "${1:?a desktop}" ;;
    ssh) ssh_vm "$@" ;;
    qmp) qmp "$1" "$2" ;;
    screenshot)
        qmp "$1" "{\"execute\":\"screendump\",\"arguments\":{\"filename\":\"$run_directory/$1.png\",
            \"format\":\"png\",\"device\":\"gpu0\",\"head\":${3:-0}}}" >/dev/null
        cp "$run_directory/$1.png" "$2" ;;
    second-screen) python3 "$here/second_screen.py" $((5940 + $(machine_index "$1"))) "$2" "$3" ;;
    *) echo "Unknown command $command" >&2; exit 2 ;;
esac
