install xorg-x11-server-Xorg xorg-x11-xinit xorg-x11-drv-libinput xfce4-session xfwm4 xfdesktop \
    xfce4-panel xfce4-settings xfce4-terminal mousepad thunar xdotool xinput xprop xrandr xclip \
    setxkbmap
# Xfce asks in a dialog what to do with a new screen, and applies the profile that the dialog saved.
# The checks place the screens themselves.
mkdir -p /home/tester/.config/xfce4/xfconf/xfce-perchannel-xml
cat > /home/tester/.config/xfce4/xfconf/xfce-perchannel-xml/displays.xml <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<channel name="displays" version="1.0">
  <property name="Notify" type="int" value="0"/>
  <property name="AutoEnableProfiles" type="bool" value="false"/>
</channel>
EOF
chown -R tester: /home/tester/.config
# By default, the X server turns the screen off after 10 minutes.
log_in_with "startxfce4 -- -s 0 -dpms"
echo "x11 is ready"
