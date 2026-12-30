add_terra
install umbriel swaybg foot wlr-randr wl-clipboard wtype grim xdg-desktop-portal-gtk
write_session_programs
mkdir -p /home/tester/.config/umbriel
cat > /home/tester/.config/umbriel/config.toml <<'END'
[general]
autostart = ["start-session-programs"]
# Its cheat sheet covers the windows until the first click.
show_cheatsheet = false
END
chown -R tester: /home/tester/.config
log_in_to_session umbriel
echo "umbriel is ready"
