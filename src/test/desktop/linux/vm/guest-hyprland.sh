install hyprland hyprland-guiutils hyprpaper foot xwayland wlr-randr wl-clipboard wtype grim \
    xdg-desktop-portal-hyprland xdg-desktop-portal-gtk
mkdir -p /home/tester/.config/hypr
cat > /home/tester/.config/hypr/hyprland.lua <<'EOF'
dofile("/usr/share/hypr/hyprland.lua")
-- Without a graphics card, Hyprland draws the cursor into the screen captures.
hl.config({ cursor = { invisible = true } })
hl.on("hyprland.start", function()
    hl.exec_cmd("dbus-update-activation-environment --systemd WAYLAND_DISPLAY DISPLAY " ..
        "HYPRLAND_INSTANCE_SIGNATURE XDG_CURRENT_DESKTOP XDG_SESSION_TYPE")
    hl.exec_cmd("hyprpaper")
end)
EOF
chown -R tester: /home/tester/.config
log_in_with "env XDG_CURRENT_DESKTOP=Hyprland XDG_SESSION_TYPE=wayland start-hyprland"
echo "hyprland is ready"
