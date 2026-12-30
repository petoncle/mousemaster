install labwc swaybg foot xorg-x11-server-Xwayland wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-wlr xdg-desktop-portal-gtk
write_session_programs
mkdir -p /home/tester/.config/labwc
echo "start-session-programs &" > /home/tester/.config/labwc/autostart
chown -R tester: /home/tester/.config
log_in_with "env XDG_SESSION_TYPE=wayland labwc"
echo "labwc is ready"
