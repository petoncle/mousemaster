add_terra
install mangowm swaybg foot xorg-x11-server-Xwayland wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-wlr xdg-desktop-portal-gtk
write_session_programs
mkdir -p /home/tester/.config/mango
echo "exec_once=start-session-programs" > /home/tester/.config/mango/config.conf
chown -R tester: /home/tester/.config
log_in_with "env XDG_CURRENT_DESKTOP=mango XDG_SESSION_TYPE=wayland mango"
echo "mango is ready"
