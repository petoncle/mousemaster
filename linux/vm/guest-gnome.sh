install gdm libglvnd-gles gnome-shell gnome-session gnome-session-wayland-session \
    gnome-text-editor gnome-calculator ibus nautilus ptyxis xdg-desktop-portal-gnome \
    xorg-x11-server-Xwayland wl-clipboard dconf
mkdir -p /etc/dconf/db/local.d /etc/dconf/profile
printf 'user-db:user\nsystem-db:local\n' > /etc/dconf/profile/user
cat > /etc/dconf/db/local.d/00-tests <<'EOF'
[org/gnome/desktop/session]
idle-delay=uint32 0
[org/gnome/desktop/screensaver]
lock-enabled=false
[org/gnome/shell]
welcome-dialog-last-shown-version='999'
enabled-extensions=['mousemaster@petoncle.github.io']
EOF
cp -r /tmp/gnome-extension /usr/share/gnome-shell/extensions/mousemaster@petoncle.github.io
dconf update
# GNOME Shell needs the login session that its own login manager starts.
printf "[daemon]\nAutomaticLoginEnable=True\nAutomaticLogin=tester\n" > /etc/gdm/custom.conf
systemctl enable -q --force gdm
echo "gnome is ready"
