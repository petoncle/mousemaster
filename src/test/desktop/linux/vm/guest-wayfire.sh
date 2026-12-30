install wayfire swaybg foot xorg-x11-server-Xwayland wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-wlr xdg-desktop-portal-gtk
write_session_programs
mkdir -p /home/tester/.config
cat > /home/tester/.config/wayfire.ini <<'END'
[core]
plugins = autostart place move resize command wm-actions foreign-toplevel ipc ipc-rules

[autostart]
autostart_wf_shell = false
session = start-session-programs

[input]
mouse_natural_scroll = false
xkb_layout = us
xkb_options = grp:menu_toggle
END
chown -R tester: /home/tester/.config
log_in_with "env XDG_CURRENT_DESKTOP=wayfire XDG_SESSION_TYPE=wayland wayfire"
echo "wayfire is ready"
