install sway foot xorg-x11-server-Xwayland wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-wlr xdg-desktop-portal-gtk chromium
mkdir -p /home/tester/.config/sway
cat > /home/tester/.config/sway/config <<'EOF'
include /etc/sway/config
bar bar-0 mode invisible
exec dbus-update-activation-environment --systemd WAYLAND_DISPLAY DISPLAY SWAYSOCK \
    XDG_CURRENT_DESKTOP XDG_SESSION_TYPE
EOF
chown -R tester: /home/tester/.config
log_in_with "env XDG_CURRENT_DESKTOP=sway XDG_SESSION_TYPE=wayland sway"
echo "sway is ready"
