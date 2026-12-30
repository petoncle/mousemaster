add_terra
install scroll swaybg foot xorg-x11-server-Xwayland wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-wlr xdg-desktop-portal-gtk
write_sway_config scroll
# scroll shows its overview on the side button, which the checks press after a move.
echo "unbindsym --whole-window button8" >> /home/tester/.config/scroll/config
log_in_with "env XDG_CURRENT_DESKTOP=scroll XDG_SESSION_TYPE=wayland scroll"
echo "scroll is ready"
