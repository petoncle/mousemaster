add_terra
install swayfx swaybg foot xorg-x11-server-Xwayland wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-wlr xdg-desktop-portal-gtk
write_sway_config sway
log_in_with "env XDG_CURRENT_DESKTOP=sway XDG_SESSION_TYPE=wayland sway"
echo "swayfx is ready"
