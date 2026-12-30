#!/bin/bash
# Installs what every desktop on Debian needs. Runs in the Debian base virtual machine, as root.
set -euo pipefail

export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq --no-install-recommends \
    greetd libgl1-mesa-dri libegl1 libgl1 libgbm1 \
    pipewire wireplumber dbus-user-session at-spi2-core \
    libxkbcommon0 libxkbcommon-x11-0 libwayland-client0 libei1 libcairo2 fontconfig \
    fonts-dejavu-core fonts-noto-cjk \
    evtest libinput-tools kbd wayland-utils wev python3-evdev python3-gi python3-gi-cairo \
    gir1.2-gtk-4.0 libgtk-3-0t64 libgtk-4-bin openjdk-25-jre-headless > /tmp/apt.log 2>&1 ||
    { tail -20 /tmp/apt.log; exit 1; }

# No download of package lists and no cloud-init while a test runs.
systemctl disable -q --now apt-daily.timer apt-daily-upgrade.timer
touch /etc/cloud/cloud-init.disabled
# After it sleeps, the USB mouse of QEMU can send no more events.
ln -s /dev/null /etc/udev/rules.d/60-autosuspend.rules
systemctl set-default -q graphical.target
sed -i 's/^GRUB_TIMEOUT=.*/GRUB_TIMEOUT=0/' /etc/default/grub
update-grub
echo "debian-base is ready"
