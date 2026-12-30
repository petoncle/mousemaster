# mousemaster

- Control your mouse from the keyboard and remap your keys, on Windows, macOS and Linux
- Heavily inspired by [warpd](https://github.com/rvaiya/warpd), [mouseable](https://github.com/wirekang/mouseable/), [neru](https://github.com/y3owk1n/neru) and [kanata](https://github.com/jtroo/kanata)

<div align="center">
  <a href="#windows">
    <img src="https://img.shields.io/badge/Windows-supported-2ea043?style=for-the-badge&logo=data:image/svg%2Bxml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI+PHBhdGggZmlsbD0iI2ZmZiIgZD0iTTAgMy40NDlMOS43NSAyLjF2OS40NTFIMG0xMC45NDktOS42MDJMMjQgMHYxMS40SDEwLjk0OU0wIDEyLjZoOS43NXY5LjQ1MUwwIDIwLjY5OU0xMC45NDkgMTIuNkgyNFYyNGwtMTIuOS0xLjgwMSIvPjwvc3ZnPg==" alt="Windows: supported"/>
  </a>
  <a href="#macos">
    <img src="https://img.shields.io/badge/macOS-supported-2ea043?style=for-the-badge&logo=apple&logoColor=white" alt="macOS: supported"/>
  </a>
  <a href="#linux">
    <img src="https://img.shields.io/badge/Linux-supported-2ea043?style=for-the-badge&logo=linux&logoColor=white" alt="Linux: supported"/>
  </a>
</div>

<div align="center">
  <a href="https://discord.gg/GSB6MaKb2R">
    <img src="https://img.shields.io/badge/Join%20%20The%20%20Discord%20%20Server-5865F2?style=for-the-badge&logo=discord&logoColor=white" alt="Join the mousemaster Discord Server"/>
  </a>
</div>

<p align="center">
<a href="#demo">Demo</a> •
<a href="#overlay-styling">Overlay styling</a> •
<a href="#windows">Install on Windows</a> •
<a href="#macos">Install on macOS</a> •
<a href="#linux">Install on Linux</a> •
<a href="#features">Features</a> •
<a href="#contributing">Contributing</a>
</p>

## Demo

### Hint grid
https://github.com/user-attachments/assets/c54ec2fc-e8b3-4617-9968-f60f7967f2db

### UI hints
https://github.com/user-attachments/assets/ec6c7d45-da1e-43d1-82ba-76cef25dad6f

### Vim mode
https://github.com/user-attachments/assets/02415326-afbf-4822-a16f-72cc660652b3

### Recursive hint grid
https://github.com/user-attachments/assets/9140b3be-6109-4a90-a842-0a22c7e0e562

### Recursive grid
https://github.com/user-attachments/assets/1ab2164b-e41f-418a-a5b5-46a5f51f0806

## Overlay styling

Here are a few examples of overlay styles. Each color, font, box, border, glow and shadow is a
property (see [Hint appearance](docs/configuration-reference.md#hint-appearance)).

To use one of these styles, find it in [Overlay styles](docs/overlay-styles.md).

### Hint grid
https://github.com/user-attachments/assets/8c3d6c52-e81b-4ad5-a36b-c8f036d950c8

### UI hints
https://github.com/user-attachments/assets/2ce13ff4-7a32-4abe-9599-45eb021e2ea6

### Recursive hint grid
https://github.com/user-attachments/assets/08dd3c6a-939f-4204-98a8-0f02233e4991

## Installation

### Windows

1. Download **mousemaster.exe** (a portable executable) from the [Release page](https://github.com/petoncle/mousemaster/releases/latest), or build it from source.
2. In the same Release page, choose and download one of the existing configuration files:
   - **neo-mousekeys-ijkl.properties**: IJKL moves the mouse, with grids, hints, UI hints, text search and Vim mode ([see documentation](docs/neo-mousekeys-ijkl.md))
   - **neverclick.properties**: vision hints on every screen to click, select text and drag ([see documentation](docs/neverclick.md))
   - **neru.properties**: recursive hints, each key narrows the area to one cell, and Vim mode ([see documentation](docs/neru.md))
   - **neo-mousekeys-wasd.properties**: neo-mousekeys-ijkl with WASD ([see documentation](docs/neo-mousekeys-wasd.md))
   - **warpd.properties**: the keys and modes of warpd (HJKL), and Vim mode ([see documentation](docs/warpd.md))
   - **mouseable.properties**: the keys and modes of mouseable (HJKL), and Vim mode ([see documentation](docs/mouseable.md))
   - **author.properties**: my playground, not recommended for production use: everything with the right hand only ([see documentation](docs/author.md))
3. Place the executable and the configuration file of your choice in the same directory.
4. Rename the configuration file to **mousemaster.properties**.
5. Run **mousemaster.exe**: make sure to run it as administrator if you want
   mousemaster to draw on top of everything else.
6. Feel free to open a [GitHub Issue](https://github.com/petoncle/mousemaster/issues)
   or join the [Discord](https://discord.gg/GSB6MaKb2R) if you need help creating your own
   configuration. If you have ideas for a better configuration that
   you would like to share, I'd love to hear from you.

### macOS

macOS support is new and testers are wanted: if you try it, please report what does and does not
work in an [issue](https://github.com/petoncle/mousemaster/issues).

The setup below is more involved than it should be. mousemaster is not signed or notarized, which
needs an Apple developer account I do not have, so macOS treats the app as unidentified and it
has to be allowed by hand.

mousemaster reads the keyboard through the Karabiner virtual HID device, so that driver and a few
permissions are needed. The driver needs macOS 13 or later.

1. Install [Karabiner-Elements](https://karabiner-elements.pqrs.org), which installs the virtual HID
   device, and allow its system extension when macOS asks.
2. Download **mousemaster-macos-arm64.zip** (Apple processor) or **mousemaster-macos-x86_64.zip**
   (Intel processor), and unzip it into **/Applications**. These commands choose the right one:
   ```
   curl -L -o mousemaster-macos.zip https://github.com/petoncle/mousemaster/releases/latest/download/mousemaster-macos-$(uname -m).zip
   unzip mousemaster-macos.zip -d /Applications
   ```
   Downloading it in a browser instead marks the app as quarantined, and macOS refuses to start a
   quarantined app that is not notarized. Clear it before the first run:
   ```
   xattr -dr com.apple.quarantine /Applications/mousemaster.app
   ```
   Or let macOS refuse it once, then allow it under **System Settings > Privacy & Security >
   Security**, where an **Open Anyway** button appears for it.
3. In the [Release page](https://github.com/petoncle/mousemaster/releases/latest), choose and
   download one of the configuration files listed above, place it in **/Applications** next to
   **mousemaster.app**, and rename it to **mousemaster.properties**.
4. Run it from a terminal, as root, which the virtual HID device requires. The configuration is
   read from the working directory, so start it from where you put it:
   ```
   cd /Applications && sudo mousemaster.app/Contents/MacOS/mousemaster
   ```
5. Grant the permissions macOS asks for, under **System Settings > Privacy & Security**. They are
   granted to the terminal you run mousemaster from rather than to mousemaster itself, so they
   survive replacing mousemaster.app with a new build. Quit and reopen that terminal after
   granting, then run mousemaster again.
   - **Input Monitoring**, to read the keys you press. Always needed.
   - **Accessibility**, only for UI hints (`overlay.type=ui-accessibility`) and for the keys
     that other apps send, like a software KVM or a remote desktop.
   - **Screen Recording** for zoom, vision hints (`ui-vision`), text recognition (`ui-ocr`)
     and commands that measure scrolling from screen captures.

### Linux

Linux support is new and testers are wanted: if you try it, please report what does and does not
work in an [issue](https://github.com/petoncle/mousemaster/issues).

It works on X11, and in the Wayland sessions of GNOME, KDE Plasma, Sway and Hyprland. It is tested
on GNOME 50 and 51, KDE Plasma 6.6 and 6.8, Sway 1.11 and 1.12, Hyprland 0.57, and Xfce on X11. On
X11, a compositor must run, for example picom.

1. Download and unpack the archive for your processor:
   ```
   curl -L https://github.com/petoncle/mousemaster/releases/latest/download/mousemaster-linux-$(uname -m).tar.xz | tar xJ
   cd mousemaster
   ```
2. Let your user read the keyboards and make a virtual one:
   ```
   sudo cp 70-mousemaster.rules /etc/udev/rules.d/
   sudo udevadm control --reload
   sudo modprobe uinput
   sudo udevadm trigger
   ```
   Each program that you run can then read all your keys, also in other apps.
3. In the [Release page](https://github.com/petoncle/mousemaster/releases/latest), choose and
   download one of the configuration files listed above, place it next to **mousemaster**, and rename
   it to **mousemaster.properties**.
4. Run `./mousemaster` in a terminal, as your own user and not as root.
5. On KDE Plasma before 6.8, let mousemaster capture the screen. Zoom, vision hints (`ui-vision`),
   text recognition (`ui-ocr`), `nudge-wheel`, recordings and `settle` waits need it. Do it again
   when you move the directory.
   ```
   mkdir -p ~/.local/share/applications
   sed "s|^Exec=.*|Exec=\"$PWD/mousemaster\"|" mousemaster.desktop > \
       ~/.local/share/applications/mousemaster.desktop
   ```
6. On GNOME, install the extension that tells which app and which keyboard layout are active, and
   where the windows and the mouse are. App conditions, the `active-window` area, accessibility UI
   hints and a keyboard layout for each window need it. Without it, a move can start from an old
   position of the mouse while an app shows a menu.
   ```
   mkdir -p ~/.local/share/gnome-shell/extensions
   cp -r mousemaster@petoncle.github.io ~/.local/share/gnome-shell/extensions
   ```
   Log out and in, then run `gnome-extensions enable mousemaster@petoncle.github.io`.

- On GNOME, an orange sign shows in the top bar during a screen capture and for a few seconds after
  it. Zoom, UI hints, `nudge-wheel`, recordings and `settle` waits capture the screen.
- With `WLR_NO_HARDWARE_CURSORS=1`, Sway draws the cursor in each screen capture. A scan can then
  read the text under the cursor wrongly. Also, a move can start from an old position of the mouse
  while an app shows a menu.
- When Hyprland cannot use a hardware cursor, for example with `cursor:no_hardware_cursors`, each
  screen capture shows the cursor. A scan can then read the text under the cursor wrongly.
- If another program remaps your keys, configure it to ignore the devices `mousemaster` and
  `mousemaster mouse`. Otherwise, no combo works while that program runs. In kanata, add
  `linux-dev-names-exclude ("mousemaster" "mousemaster mouse")` to `defcfg`. For keyd 2.5, add
  `-0000:0000` to `[ids]`. keyd 2.6 already ignores them.
- If your remapper is input-remapper or interception-tools, start it before mousemaster.
- On Sway, set your keyboard layout with `input type:keyboard`, and on Hyprland in `input`. The
  settings of one keyboard do not apply to the keys that mousemaster sends.
- On X11, if picom fades the windows, add `{ match = "class_g = 'mousemaster'"; fade = false; }` to
  its `rules`. If its configuration has no `rules`, add `"class_g = 'mousemaster'"` to
  `fade-exclude`.
- On X11, set `unredir-if-possible = false` in picom. Otherwise, a video or a game in full screen
  can be black while a mode shows something.
- `swaylock` and `i3lock` do not tell mousemaster that the screen is locked. Leave the modes that
  use letters before you lock the screen.
- The keys for emojis, dictation and the assistant do not work while mousemaster runs.
- If the touchpad moves the mouse while you type, add the text of **local-overrides.quirks** to
  `/etc/libinput/local-overrides.quirks`, then log out and in. Do not add it if you use the laptop
  with its lid closed: on KDE and Sway, the first key can then turn its screen on.
- When you fold a laptop into a tablet, its keyboard can stay on while mousemaster runs.
- The keys of KDE Connect, Input Leap, most remote desktops and on-screen keyboards make no combo.

## Features

Combine these features in your configuration file. It reloads each time you save it.
See the [configuration reference](docs/configuration-reference.md) for all settings.

### Mouse and hints

- **[Mouse commands](docs/configuration-reference.md#mouse-commands)** move, click, drag and scroll, smoothly or in steps.
- **[Grids](docs/configuration-reference.md#overlay-types)** cover the screen. Type a label to jump to a cell, or narrow the grid key by key.
- **[UI hints](docs/configuration-reference.md#ui-hints)** label buttons, links and other controls.
- **[Position history](docs/configuration-reference.md#position-history)** saves places to return to, for each app or each key.
- **[Zoom](docs/configuration-reference.md#zoom-properties)** helps you reach small targets.

### Text on the screen

- **[Vim mode](docs/vim-mode.md)** finds, selects, copies and clicks any text on the screen, with vim keys.
- **[OCR](docs/configuration-reference.md#ocr-ui-hints)** reads the text of any app, so that you can label it and search it.
- **[Patterns](docs/configuration-reference.md#patterns)** find plain text, word starts or regular expressions.
- **[Text ranges](docs/configuration-reference.md#the-range)** select words, lines, rectangles or the text inside brackets, quotes and tags.

### Keys and commands

- **[Combos](docs/combo-reference.md)** bind commands to keys, chords, sequences, taps and holds.
- **[Modes](docs/configuration-reference.md#modes)** give each set of keys its own overlay, indicators and zoom.
- **[Conditions](docs/configuration-reference.md#mode-property-mutation)** change settings by app, screen, held key or [state](docs/combo-reference.md#built-in-virtual-keys), such as a move that fails.
- **[Indicators](docs/configuration-reference.md#indicator-properties)** show the mode, the typed keys or the matches, with [animations](docs/configuration-reference.md#animations).

### Macros and recordings

- **[Macros](docs/configuration-reference.md#macros)** send the keys, text, waits and commands that you write in the configuration, when their combo completes.
- **[Recordings](docs/configuration-reference.md#record-and-play)** make a macro from the keys that you type, with their timing, while mousemaster runs. Play it with a key or edit it as text.
- **[Registers](docs/configuration-reference.md#registers)** store text by name. Build your own search box or macro editor with [input fields](docs/configuration-reference.md#input-fields).

## Contributing

Contributions to mousemaster are welcome! 

- **Share a configuration**: If you have ideas for a new or improved configuration that you would like to share, open an issue or join the [Discord](https://discord.gg/GSB6MaKb2R).

If you enjoy mousemaster, consider making a [donation](https://ko-fi.com/petoncle) or stop by the Discord to show your support!
