install niri cage xwayland-satellite swaybg foot wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-gnome xdg-desktop-portal-gtk
write_session_programs
mkdir -p /home/tester/.config/niri
cat > /home/tester/.config/niri/config.kdl <<'END'
spawn-at-startup "start-session-programs"
input {
    keyboard {
        xkb {
            layout "us"
            options "grp:menu_toggle"
        }
    }
    mouse { }
}
hotkey-overlay {
    skip-at-startup
}
END
chown -R tester: /home/tester/.config
# Without a graphics card, niri draws nothing on a screen of its own, but it draws as a window,
# which cage shows on the whole screen.
log_in_with "env XDG_CURRENT_DESKTOP=niri XDG_SESSION_TYPE=wayland cage -d -- niri"
echo "niri is ready"
