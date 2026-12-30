# Runs before the script of each desktop, in the same shell, as root.
log_in_with() {
    # The terminal and the user of the greeter stay the ones of its package.
    local vt user
    vt=$(sed -n 's/^vt = //p' /etc/greetd/config.toml)
    user=$(sed -n 's/^user = //p' /etc/greetd/config.toml)
    cat > /etc/greetd/config.toml <<EOF
[terminal]
vt = $vt

[default_session]
command = "agreety --cmd /bin/bash"
user = $user

[initial_session]
command = "$1"
user = "tester"
EOF
    systemctl enable -q --force greetd
}

install() {
    if command -v apt-get > /dev/null; then
        DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends "$@"
    else
        dnf install -y -q --setopt=install_weak_deps=False --setopt=max_parallel_downloads=10 "$@"
    fi > /tmp/install.log 2>&1 || { tail -20 /tmp/install.log; exit 1; }
}

# For a compositor that starts no background and gives the portals no environment.
write_session_programs() {
    cat > /usr/local/bin/start-session-programs <<'END'
#!/bin/sh
dbus-update-activation-environment --systemd WAYLAND_DISPLAY DISPLAY NIRI_SOCKET \
    XDG_CURRENT_DESKTOP XDG_SESSION_TYPE
exec swaybg -c '#3b4252'
END
    chmod 755 /usr/local/bin/start-session-programs
}

cp /tmp/70-mousemaster.rules /etc/udev/rules.d/
