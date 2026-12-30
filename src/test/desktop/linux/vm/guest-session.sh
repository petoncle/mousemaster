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

# With the command and the desktop names of the session file of the desktop.
log_in_to_session() {
    local file=/usr/share/wayland-sessions/$1.desktop names command
    names=$(sed -n 's/^DesktopNames=//p' "$file" | sed 's/;$//; s/;/:/g')
    command=$(sed -n 's/^Exec=//p' "$file")
    log_in_with "env XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=$names $command"
}

install() {
    if command -v apt-get > /dev/null; then
        DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends "$@"
    else
        dnf install -y -q --setopt=install_weak_deps=False --setopt=max_parallel_downloads=10 "$@"
    fi > /tmp/install.log 2>&1 || { tail -20 /tmp/install.log; exit 1; }
}

# Terra has compositors that Fedora does not.
add_terra() {
    cat > /etc/yum.repos.d/terra.repo <<'END'
[terra]
name=Terra
baseurl=https://repos.fyralabs.com/terra$releasever
gpgkey=https://repos.fyralabs.com/terra$releasever/key.asc
gpgcheck=1
END
}

# For a compositor that starts no background and gives the portals no environment.
write_session_programs() {
    cat > /usr/local/bin/start-session-programs <<'END'
#!/bin/sh
dbus-update-activation-environment --systemd WAYLAND_DISPLAY DISPLAY NIRI_SOCKET \
    UMBRIEL_SOCKET XDG_CURRENT_DESKTOP XDG_SESSION_TYPE
exec swaybg -c '#3b4252'
END
    chmod 755 /usr/local/bin/start-session-programs
}

# For Sway and the compositors made from it.
write_sway_config() {
    mkdir -p "/home/tester/.config/$1"
    cat > "/home/tester/.config/$1/config" <<END
include /etc/$1/config
bar bar-0 mode invisible
exec dbus-update-activation-environment --systemd WAYLAND_DISPLAY DISPLAY SWAYSOCK \
    XDG_CURRENT_DESKTOP XDG_SESSION_TYPE
END
    chown -R tester: /home/tester/.config
}

cp /tmp/70-mousemaster.rules /etc/udev/rules.d/
