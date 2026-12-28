install xorg-x11-server-Xorg xorg-x11-xinit xorg-x11-drv-libinput xfce4-session xfwm4 xfdesktop \
    xfce4-panel xfce4-settings xfce4-terminal mousepad thunar xdotool xinput xprop xrandr xclip \
    setxkbmap
# By default, the X server turns the screen off after 10 minutes.
log_in_with "startxfce4 -- -s 0 -dpms"
echo "x11 is ready"
