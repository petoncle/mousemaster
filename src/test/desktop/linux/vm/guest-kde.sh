install libglvnd-gles plasma-desktop plasma-workspace kwin konsole kate kscreen \
    xdg-desktop-portal-kde xorg-x11-server-Xwayland wl-clipboard qt6-qttools
kwin_settings=/home/tester/.config/systemd/user/plasma-kwin_wayland.service.d
mkdir -p "$kwin_settings"
# Without a graphics card, KDE does not animate the windows that open and close.
printf '[Service]\nEnvironment=KWIN_EFFECTS_FORCE_ANIMATIONS=1\n' > "$kwin_settings/animations.conf"
printf '[Daemon]\nAutolock=false\nLockOnResume=false\n' > /home/tester/.config/kscreenlockerrc
printf '[AC][Display]\nTurnOffDisplayWhenIdle=false\n' > /home/tester/.config/powerdevilrc
chown -R tester: /home/tester/.config
log_in_with "startplasma-wayland"
echo "kde is ready"
