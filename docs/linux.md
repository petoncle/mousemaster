# Linux

Linux support covers X11 with a compositor, such as picom, and most Wayland desktops. This page
tells what works on each desktop, the known issues, and how to set up other programs that read your
keys.

- [What each desktop supports](#what-each-desktop-supports)
- [Known issues](#known-issues)
- [Other programs](#other-programs)
- [Tested desktops](#tested-desktops)

## What each desktop supports

Some features need help from the desktop, so they work only on some desktops:

| Desktop | App conditions | `active-window` area and accessibility UI hints | Keyboard layout | Wheel commands |
|---------|----------------|-------------------------------------------------|-----------------|----------------|
| X11, with a compositor such as picom | Yes | Yes | Yes | Yes |
| GNOME, with the extension | Yes | Yes | Yes | Yes |
| KDE Plasma | Yes | Yes | Yes | Yes |
| Sway, SwayFX, scroll, Hyprland, Umbriel | Yes | Yes | Yes | Yes |
| Wayfire, with its `ipc` and `ipc-rules` plugins | Yes | Yes | Yes | Yes |
| COSMIC | App id | Yes | Yes | Yes |
| niri | Yes | Floating windows | Yes | Whole notches |
| labwc, River, mango, Budgie and the other compositors that support wlr-layer-shell | App id | No | First layout | Whole notches |

- **App id:** the desktop does not tell which process shows a window. An
  [app alias](configuration-reference.md#app-aliases) names the app id of the window. On labwc,
  River and the other compositors that support wlr-layer-shell, app conditions also need
  wlr-foreign-toplevel-management.
- **Floating windows:** niri 26.04 does not tell where a tiled window is.
- **First layout:** the desktop does not tell which keyboard layout is active. The keys work as in
  the first layout.
- **Whole notches:** the wheel commands scroll only whole notches.
- GNOME without the extension has no app conditions, no `active-window` area, no accessibility UI
  hints and no keyboard layout for each window.
- Wayfire without its plugins works as labwc.

## Known issues

- On GNOME, an orange sign shows in the top bar during a screen capture and for a few seconds after
  it. Zoom, UI hints, `nudge-wheel`, recordings and `settle` waits capture the screen.
- A move can start from an old position of the mouse while an app shows a menu: on niri, on GNOME
  without the extension, on Wayfire without its plugins, and on Sway with
  `WLR_NO_HARDWARE_CURSORS=1`.
- Without a hardware cursor, each screen capture shows the cursor, and a scan can read the text
  under the cursor wrongly. This happens on Sway with `WLR_NO_HARDWARE_CURSORS=1`, on Hyprland with
  `cursor:no_hardware_cursors`, and on COSMIC without a graphics card.
- niri and Wayfire show the windows of mousemaster without their fades.
- scroll 1.12 can stop when a screen goes away while mousemaster runs.
- On scroll, a zoom covers only a part of the screen after the scale of its screen changes.
- The hints are a little blurred on GNOME at a scale that is not whole, such as 150%: GNOME draws
  X11 apps at a whole scale and shrinks them. On Wayfire, the same happens on a screen whose size
  divided by its scale is not whole, such as 1280x1024 at 150%.
- On Wayfire, the hints do not show again after a screen turns off and on.
- `swaylock` and `i3lock` do not tell that the screen is locked. Leave the modes that use letters
  before you lock the screen.
- The keys for emojis, dictation and the assistant do not work while mousemaster runs.
- The keys of KDE Connect, Input Leap, most remote desktops and on-screen keyboards make no combo.
- When you fold a laptop into a tablet, its keyboard can stay on while mousemaster runs.

## Other programs

**A program that remaps your keys** must ignore the devices `mousemaster` and `mousemaster mouse`.
Otherwise, no combo works while that program runs.
- kanata: add `linux-dev-names-exclude ("mousemaster" "mousemaster mouse")` to `defcfg`.
- keyd 2.5: add `-0000:0000` to `[ids]`. keyd 2.6 already ignores them.
- input-remapper and interception-tools: start them before mousemaster.

**Your keyboard layout** must be a setting for all the keyboards: the settings of one keyboard do
not apply to the keys that mousemaster sends. On Sway, set it with `input type:keyboard`, and on
Hyprland in `input`.

**picom**, on X11:
- If picom fades the windows, add `{ match = "class_g = 'mousemaster'"; fade = false; }` to its
  `rules`. If its configuration has no `rules`, add `"class_g = 'mousemaster'"` to `fade-exclude`.
- Set `unredir-if-possible = false`. Otherwise, a video or a game in full screen can be black while
  a mode shows something.

**The touchpad:** if it moves the mouse while you type, add the text of
**local-overrides.quirks** to `/etc/libinput/local-overrides.quirks`, then log out and in. Do not
add it if you use the laptop with its lid closed: on KDE and Sway, the first key can then turn its
screen on.

## Tested desktops

- GNOME 50 and 51, KDE Plasma 6.6 and 6.8, COSMIC 1.12
- Sway 1.11 and 1.12, SwayFX 0.6, scroll 1.12, Hyprland 0.57, niri 26.04 (nested in another
  compositor), Wayfire 0.10, Umbriel 1.1
- labwc 0.20, River 0.3, mango 0.19, Budgie 10.10
- Xfce on X11
