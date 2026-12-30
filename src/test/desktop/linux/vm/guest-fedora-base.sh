#!/bin/bash
# Installs what every desktop on Fedora needs. Runs in the Fedora base virtual machine, as root.
set -euo pipefail

dnf install -y -q --setopt=install_weak_deps=False --setopt=max_parallel_downloads=10 \
    greetd mesa-dri-drivers mesa-libEGL mesa-libGL mesa-libgbm \
    pipewire wireplumber dbus-daemon at-spi2-core \
    libxkbcommon libxkbcommon-x11 libwayland-client libei cairo fontconfig \
    dejavu-sans-fonts dejavu-sans-mono-fonts google-noto-sans-cjk-fonts \
    evtest libinput-utils wayland-utils wev python3-evdev python3-gobject gobject-introspection \
    gtk3 gtk4 gtk4-devel-tools java-25-openjdk-headless

# No download of package lists and no cloud-init while a test runs.
systemctl disable -q --now dnf5-makecache.timer dnf-makecache.timer 2>/dev/null || true
touch /etc/cloud/cloud-init.disabled
# After it sleeps, the USB mouse of QEMU can send no more events.
ln -s /dev/null /etc/udev/rules.d/60-autosuspend.rules
systemctl set-default -q graphical.target
sed -i 's/^GRUB_TIMEOUT=.*/GRUB_TIMEOUT=0/' /etc/default/grub
grub2-mkconfig -o /boot/grub2/grub.cfg
echo "fedora-base is ready"
