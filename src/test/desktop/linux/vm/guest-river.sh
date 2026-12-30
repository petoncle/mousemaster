install river-classic swaybg foot xorg-x11-server-Xwayland wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-wlr xdg-desktop-portal-gtk
write_session_programs
mkdir -p /home/tester/.config/river
cat > /home/tester/.config/river/init <<'END'
#!/bin/sh
riverctl default-layout rivertile
rivertile &
start-session-programs &
END
chmod 755 /home/tester/.config/river/init
chown -R tester: /home/tester/.config
log_in_with "env XDG_CURRENT_DESKTOP=river XDG_SESSION_TYPE=wayland river"
echo "river is ready"
