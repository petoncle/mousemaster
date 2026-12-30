install cosmic-session cosmic-comp cosmic-panel cosmic-files cosmic-randr \
    xdg-desktop-portal-cosmic xorg-x11-server-Xwayland wl-clipboard wtype libglvnd-gles
# Without a graphics card, COSMIC draws the cursor into each screen capture, where a scan reads it
# as text. The theme "invisible" has one cursor, a transparent pixel.
mkdir -p /usr/share/icons/invisible/cursors
printf '[Icon Theme]\nName=invisible\n' > /usr/share/icons/invisible/index.theme
python3 - <<'END'
import struct
header = b"Xcur" + struct.pack("<3I", 16, 0x10000, 1)
table = struct.pack("<3I", 0xFFFD0002, 24, 28)
image = struct.pack("<9I", 36, 0xFFFD0002, 24, 1, 1, 1, 0, 0, 0)
open("/usr/share/icons/invisible/cursors/default", "wb").write(header + table + image + bytes(4))
END
log_in_with "env XCURSOR_THEME=invisible start-cosmic"
echo "cosmic is ready"
