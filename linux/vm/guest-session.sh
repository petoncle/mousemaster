# Runs before the script of each desktop, in the same shell, as root.
log_in_with() {
    cat > /etc/greetd/config.toml <<EOF
[terminal]
vt = 1

[default_session]
command = "agreety --cmd /bin/bash"
user = "greetd"

[initial_session]
command = "$1"
user = "tester"
EOF
    systemctl enable -q --force greetd
}

install() {
    dnf install -y -q --setopt=install_weak_deps=False --setopt=max_parallel_downloads=10 "$@" \
        >/tmp/dnf.log 2>&1 || { tail -20 /tmp/dnf.log; exit 1; }
}

cp /tmp/release/70-mousemaster.rules /etc/udev/rules.d/
