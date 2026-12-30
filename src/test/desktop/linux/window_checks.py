import glob
import os
import time
from desktop import expect, here, sway_message_program_by_desktop, wlr_randr_desktops
from labels import (
    bytes_per_pixel,
    label_box_color,
    label_problems,
    move_mouse_out_of_the_boxes,
    take_label_screenshot,
)

probe_arguments = ["squares"]
min_color_difference = 60
bytes_per_pixel = 3


desktop_class_by_desktop = {
    **{name: "SwayDesktop" for name in sway_message_program_by_desktop},
    "kde": "KdeDesktop",
    "gnome": "GnomeDesktop",
    "x11": "X11Desktop",
    "hyprland": "HyprlandDesktop",
    **{
        name: "LayerShellDesktop"
        for name in wlr_randr_desktops
        if name not in ("wayfire", "umbriel")
    },
    "wayfire": "WayfireDesktop",
    "umbriel": "UmbrielDesktop",
    "niri": "NiriDesktop",
    "cosmic": "CosmicDesktop",
}


def check_the_desktop_is_known(desktop):
    # On GNOME, our windows are Wayland windows that the extension places.
    window_system = "X11WindowSystem" if desktop.name == "x11" else "WaylandWindowSystem"
    line = f"Desktop: {desktop_class_by_desktop[desktop.name]}, window system: {window_system}"
    expect(line in desktop.log(), f"the log does not say {line}")


def check_the_active_app_is_known(desktop):
    log_length = len(desktop.log())
    desktop.tap("f8")
    desktop.wait_until(
        "the mode of the app starts",
        lambda: "Switching to probe-mode" in desktop.log()[log_length:],
    )
    desktop.tap("esc")


def check_a_protected_app_is_known(desktop):
    try:
        for protection in "sandbox", "hidden-executable":
            desktop.open_probe(*probe_arguments, protection)
            check_the_active_app_is_known(desktop)
    finally:
        desktop.open_probe(*probe_arguments)


def check_an_app_in_wine_is_known(desktop):
    try:
        desktop.open_probe(*probe_arguments, "wine")
        check_the_active_app_is_known(desktop)
    finally:
        desktop.open_probe(*probe_arguments)


def check_a_closed_app_is_not_the_active_app(desktop):
    # The brackets keep pkill from finding the shell that runs this command.
    desktop.ssh("pkill -f [p]robe.py")
    try:

        def f8_finds_no_probe():
            log_length = len(desktop.log())
            desktop.tap("f8")
            # We are done with F8 once we read the next key: no combo uses F12.
            desktop.tap("f12")
            desktop.wait_until("we see the keys", lambda: "Key +f12" in desktop.log()[log_length:])
            if "Switching to probe-mode" not in desktop.log()[log_length:]:
                return True
            desktop.tap("esc")
            return False

        # The window can still show its closing animation.
        desktop.wait_until("the closed app is not active", f8_finds_no_probe)
    finally:
        desktop.open_probe(*probe_arguments)


def changed_count(pixels, other_pixels):
    return sum(
        abs(pixels[i] - other_pixels[i]) > min_color_difference for i in range(0, len(pixels), 31)
    )


def expect_magnified(width, before, zoomed):
    height = len(before) // (bytes_per_pixel * width)
    points = [(x, y) for x in range(4, width, 12) for y in range(4, height, 12)]
    different = [
        (x, y)
        for x, y in points
        if max(
            abs(
                zoomed[bytes_per_pixel * (y * width + x) + color]
                - before[
                    bytes_per_pixel * ((height // 2 + (y - height // 2) // 2) * width + width // 2
                    + (x - width // 2) // 2)
                    + color
                ]
            )
            for color in range(3)
        )
        > min_color_difference
    ]
    # The cursor keeps its size, and the squares have soft edges.
    expect(
        len(different) < 200,
        f"{len(different)} of {len(points)} pixels are not magnified, such as {different[:5]}",
    )


def check_the_zoom_magnifies_the_screen(desktop):
    width, before = desktop.take_still_screenshot()
    desktop.tap("f9")
    zoomed = desktop.wait_for_screenshot(
        "the zoom shows", lambda pixels: changed_count(before, pixels) > 20000
    )
    desktop.tap("esc")
    desktop.wait_for_screenshot(
        "the screen is the same after the zoom", lambda pixels: changed_count(before, pixels) < 100
    )
    expect_magnified(width, before, zoomed)


set_gnome_screen_command = "gdctl set --logical-monitor --primary --monitor Virtual-1"
set_cosmic_screen_command = "cosmic-randr mode Virtual-1 1920 1080 {}"
set_hyprland_screen_command = (
    'hyprctl eval \'hl.monitor({{ output = "Virtual-1", position = "0x0", {} }})\''
)
# niri has no rotation check: in cage, its screen starts flipped vertically.
rotation_commands_by_desktop = {
    "cosmic": (
        [
            set_cosmic_screen_command.format("--transform rotate90"),
            set_cosmic_screen_command.format("--transform flipped90"),
            set_cosmic_screen_command.format("--transform flipped270"),
        ],
        set_cosmic_screen_command.format("--transform normal"),
    ),
    "x11": (
        ["xrandr --output Virtual-1 --rotate left"],
        "xrandr --output Virtual-1 --rotate normal",
    ),
    **{
        name: (
            [
                f"{program} output Virtual-1 transform 90",
                f"{program} output Virtual-1 transform flipped-90",
                f"{program} output Virtual-1 transform flipped-270",
            ],
            f"{program} output Virtual-1 transform normal",
        )
        for name, program in sway_message_program_by_desktop.items()
    },
    "kde": (
        ["kscreen-doctor output.Virtual-1.rotation.left"],
        "kscreen-doctor output.Virtual-1.rotation.none",
    ),
    "gnome": (
        [f"{set_gnome_screen_command} --transform 90"],
        f"{set_gnome_screen_command} --transform normal",
    ),
    "hyprland": (
        [
            set_hyprland_screen_command.format("transform = 1"),
            set_hyprland_screen_command.format("transform = 5"),
            set_hyprland_screen_command.format("transform = 7"),
        ],
        set_hyprland_screen_command.format("transform = 0"),
    ),
    **{
        name: (
            [
                "wlr-randr --output Virtual-1 --transform 90",
                "wlr-randr --output Virtual-1 --transform flipped-90",
                "wlr-randr --output Virtual-1 --transform flipped-270",
            ],
            "wlr-randr --output Virtual-1 --transform normal",
        )
        for name in wlr_randr_desktops
    },
}
scale_commands_by_desktop = {
    **{
        name: (f"{program} output Virtual-1 scale 1.5", f"{program} output Virtual-1 scale 1")
        for name, program in sway_message_program_by_desktop.items()
    },
    "kde": ("kscreen-doctor output.Virtual-1.scale.1.5", "kscreen-doctor output.Virtual-1.scale.1"),
    "gnome": (f"{set_gnome_screen_command} --scale 1.5", f"{set_gnome_screen_command} --scale 1"),
    "hyprland": (
        set_hyprland_screen_command.format("scale = 1.5"),
        set_hyprland_screen_command.format("scale = 1"),
    ),
    **{
        name: ("wlr-randr --output Virtual-1 --scale 1.5", "wlr-randr --output Virtual-1 --scale 1")
        for name in wlr_randr_desktops
    },
    "niri": ("niri msg output winit scale 1.5", "niri msg output winit scale 1"),
    "cosmic": (
        set_cosmic_screen_command.format("--scale 1.5"),
        set_cosmic_screen_command.format("--scale 1"),
    ),
}


def set_screen(desktop, command):
    screens = desktop.screens()
    window_size = desktop.events("window-size")[-1]
    desktop.run_in_session(command)
    desktop.wait_until("we see the new screen", lambda: desktop.screens() != screens)
    if desktop.name in ("wayfire", "river", "cosmic"):
        # Wayfire gives a fullscreen window the wrong size when its screen turns and no new size
        # when its scale changes. River and COSMIC give it no new size when its screen turns.
        desktop.open_probe(*probe_arguments)
        return
    desktop.wait_until(
        "the window has a new size or scale",
        lambda: desktop.events("window-size")[-1] != window_size,
    )


def check_the_zoom_magnifies_a_rotated_screen(desktop):
    rotate_commands, turn_back_command = rotation_commands_by_desktop[desktop.name]
    for rotate_command in rotate_commands:
        try:
            set_screen(desktop, rotate_command)
            check_the_zoom_magnifies_the_screen(desktop)
        finally:
            set_screen(desktop, turn_back_command)


check_the_zoom_magnifies_a_rotated_screen.desktops = list(rotation_commands_by_desktop)


def check_the_zoom_magnifies_a_scaled_screen(desktop):
    scale_command, scale_back_command = scale_commands_by_desktop[desktop.name]
    try:
        set_screen(desktop, scale_command)
        check_the_zoom_magnifies_the_screen(desktop)
    finally:
        set_screen(desktop, scale_back_command)


check_the_zoom_magnifies_a_scaled_screen.desktops = list(scale_commands_by_desktop)


def check_the_zoom_stays_when_the_scale_changes(desktop):
    scale_command, scale_back_command = scale_commands_by_desktop[desktop.name]
    width, before = desktop.take_still_screenshot()
    try:
        set_screen(desktop, scale_command)
        _, scaled = desktop.take_still_screenshot()
        desktop.tap("f9")
        desktop.wait_for_screenshot("the zoom shows", lambda pixels: pixels != scaled)
    finally:
        set_screen(desktop, scale_back_command)
    # The zoom draws again for the new scale.
    _, zoomed = desktop.take_still_screenshot()
    desktop.tap("esc")
    expect_magnified(width, before, zoomed)


# On GNOME, the scale also changes the size of the screen in pixels, which ends the zoom. Hyprland
# animates the windows to their new size, and the zoom keeps a capture from that animation.
check_the_zoom_stays_when_the_scale_changes.desktops = [*sway_message_program_by_desktop, "kde"]


def center_changed_count(pixels, other_pixels):
    return sum(
        abs(pixels[i] - other_pixels[i]) > min_color_difference
        for y in range(500, 580)
        for i in range(3 * (1920 * y + 920), 3 * (1920 * y + 1000))
    )


def check_a_hint_shows_above_a_menu(desktop):
    _, empty = desktop.take_still_screenshot()
    desktop.tap("f5")
    desktop.wait_for_screenshot(
        "the hint shows", lambda pixels: center_changed_count(empty, pixels) > 100
    )
    desktop.tap("esc")
    desktop.wait_for_screenshot(
        "the hint hides", lambda pixels: center_changed_count(empty, pixels) < 100
    )
    since = desktop.now()
    desktop.tap("f11")
    desktop.wait_until("the menu opens", lambda: desktop.events("menu", since) == [["True"]])
    # The desktop shows a menu a moment after it opens, and it can fade it in.
    menu = desktop.wait_for_screenshot(
        "the menu shows", lambda pixels: center_changed_count(empty, pixels) > 1000
    )
    desktop.tap("f5")
    desktop.wait_for_screenshot(
        "the hint shows above the menu", lambda pixels: center_changed_count(menu, pixels) > 100
    )
    desktop.tap("esc")
    # Escape closes the menu once we are idle.
    desktop.tap("esc")
    desktop.wait_until("the menu closes", lambda: desktop.events("menu", since)[-1] == ["False"])


screen_off_command_by_desktop = {
    **{
        name: f"{program} output Virtual-1 disable"
        for name, program in sway_message_program_by_desktop.items()
    },
    "hyprland": "hyprctl eval 'hl.monitor({ output = \"Virtual-1\", disabled = true })'",
    **{name: "wlr-randr --output Virtual-1 --off" for name in wlr_randr_desktops},
}
screen_on_command_by_desktop = {
    **{
        name: f"{program} output Virtual-1 enable"
        for name, program in sway_message_program_by_desktop.items()
    },
    "hyprland": set_hyprland_screen_command.format("disabled = false"),
    **{name: "wlr-randr --output Virtual-1 --on" for name in wlr_randr_desktops},
}


def screen_enabled(desktop):
    return desktop.ssh("cat /sys/class/drm/card*-Virtual-1/enabled").strip() == "enabled"


def turn_screen_off_and_on(desktop):
    desktop.run_in_session(screen_off_command_by_desktop[desktop.name])
    desktop.wait_until("the screen is off", lambda: not screen_enabled(desktop))
    line_count = len(desktop.screen_lines())
    # Sway ignores the first enabling of a virtual screen.
    desktop.wait_until(
        "the screen is on",
        lambda: desktop.run_in_session(screen_on_command_by_desktop[desktop.name])
        or screen_enabled(desktop),
    )
    desktop.wait_until("we see the screen", lambda: len(desktop.screen_lines()) > line_count)


def check_hints_come_back_with_the_screen(desktop):
    _, empty = desktop.take_still_screenshot()
    desktop.tap("f5")
    before = desktop.wait_for_screenshot(
        "a hint shows", lambda pixels: changed_count(empty, pixels) > 100
    )
    turn_screen_off_and_on(desktop)
    desktop.wait_for_screenshot(
        "the screen is the same with the hint", lambda pixels: changed_count(before, pixels) < 100
    )
    desktop.tap("esc")
    desktop.wait_for_screenshot("the hint hides", lambda pixels: changed_count(empty, pixels) < 100)
    desktop.tap("f5")
    desktop.wait_for_screenshot(
        "a new hint shows", lambda pixels: changed_count(before, pixels) < 100
    )
    desktop.tap("esc")


# The other desktops keep their only screen. COSMIC refuses to turn it off.
check_hints_come_back_with_the_screen.desktops = list(screen_off_command_by_desktop)


def expect_labels_in_their_boxes(desktop, scale):
    move_mouse_out_of_the_boxes(desktop, (1920, 1080))
    desktop.tap("f4")
    width, pixels = take_label_screenshot(desktop, (6, 5))
    desktop.tap("esc")
    problems = label_problems(width, pixels, (6, 5))
    expect(not problems, f"at scale {scale}, " + "; ".join(problems[:4]))


def check_labels_are_centered_in_their_boxes(desktop):
    # The probe without squares has one color, around the boxes too.
    desktop.open_probe()
    try:
        expect_labels_in_their_boxes(desktop, 1)
        if desktop.name not in scale_commands_by_desktop:
            return
        scale_command, scale_back_command = scale_commands_by_desktop[desktop.name]
        try:
            set_screen(desktop, scale_command)
            desktop.open_probe()
            expect_labels_in_their_boxes(desktop, 1.5)
        finally:
            set_screen(desktop, scale_back_command)
    finally:
        desktop.open_probe(*probe_arguments)


def check_the_overlay_fades_in(desktop):
    # The probe without squares has one color. The corner of the box of the first cell has no
    # letter: the box covers the middle half of the cell, in a grid of 6 by 5.
    desktop.open_probe()
    try:
        # A desktop can fade in the probe that just opened.
        width, pixels = desktop.take_still_screenshot()
        height = len(pixels) // (bytes_per_pixel * width)
        start = bytes_per_pixel * ((height // 5 // 4 + 4) * width + width // 6 // 4 + 4)
        background = pixels[start : start + bytes_per_pixel]
        desktop.tap("f3")
        end = time.monotonic() + 5
        while (
            color := desktop.take_screenshot()[1][start : start + bytes_per_pixel]
        ) == background:
            expect(time.monotonic() < end, "the overlay does not show")
        desktop.tap("esc")
        expect(
            color != label_box_color
            and all(min(old, new) <= value <= max(old, new)
                    for old, new, value in zip(background, label_box_color, color)),
            f"the box shows first with {color.hex()}, not between {background.hex()} and "
            f"{label_box_color.hex()}",
        )
    finally:
        desktop.open_probe(*probe_arguments)


def check_the_screen_shows_while_the_compositor_is_off(desktop):
    set_compositor_command = "xfconf-query -c xfwm4 -p /general/use_compositing -s"
    _, empty = desktop.take_still_screenshot()
    desktop.tap("f5")
    before = desktop.wait_for_screenshot(
        "a hint shows", lambda pixels: changed_count(empty, pixels) > 100
    )
    try:
        desktop.run_in_session(f"{set_compositor_command} false")
        desktop.wait_for_screenshot(
            "our windows do not cover the screen", lambda pixels: changed_count(empty, pixels) < 100
        )
    finally:
        desktop.run_in_session(f"{set_compositor_command} true")
    desktop.wait_for_screenshot(
        "the hint comes back", lambda pixels: changed_count(before, pixels) < 100
    )
    desktop.tap("esc")


# The other desktops cannot run without their compositor.
check_the_screen_shows_while_the_compositor_is_off.desktops = ["x11"]


def check_the_theme_is_known(desktop):
    if desktop.name == "kde":
        command_by_letter = {
            "d": "plasma-apply-colorscheme BreezeDark",
            "l": "plasma-apply-colorscheme BreezeLight",
        }
    else:
        set_theme_command = "gsettings set org.gnome.desktop.interface color-scheme"
        command_by_letter = {
            "d": f"{set_theme_command} prefer-dark",
            "l": f"{set_theme_command} default",
        }
    try:
        for letter in "dl":
            desktop.run_in_session(command_by_letter[letter] + " > /dev/null")
            # We learn the theme a moment after the desktop.
            desktop.wait_until(
                f"after {command_by_letter[letter]} the app gets {letter}",
                lambda: desktop.tap_and_receive_key("f10") == letter,
            )
    finally:
        desktop.run_in_session(command_by_letter["l"] + " > /dev/null")


# The other two share no theme in the virtual machines.
check_the_theme_is_known.desktops = ["gnome", "kde"]


def check_a_keyboard_that_is_also_a_mouse_works(desktop):
    log_length = len(desktop.log())
    since = desktop.now()
    desktop.start_device("keyboard-with-mouse")
    # We leave a new keyboard of a program to it for 3 seconds: it can be a remapper.
    desktop.wait_until(
        "we grab the keyboard with a mouse",
        lambda: "Grabbed the keyboard test keyboard with mouse" in desktop.log()[log_length:],
        10,
    )
    desktop.signal_device("go")

    def mouse_moved():
        positions = [float(event[0]) for event in desktop.events("motion", since)]
        return len(positions) > 5 and positions[-1] - positions[0] > 20

    desktop.wait_until("the app gets the click and the move", mouse_moved)
    desktop.signal_device("end")
    keys = [event[0] for event in desktop.events("key", since)]
    expect(keys == ["k"], f"the app got the keys {keys}")
    expect(len(desktop.events("press", since)) == 1, "the app got no click")
    desktop.wait_until(
        "we grab the keyboard again",
        lambda: "Grabbed the keyboard"
        in desktop.log().partition("test keyboard with mouse is gone")[2],
    )


def check_headphones_do_not_release_the_keyboard(desktop):
    log_length = len(desktop.log())
    desktop.ssh("python3 /tmp/devices.py headphones")
    expect("Releas" not in desktop.log()[log_length:], "we release the keyboard")


def check_a_game_controller_keeps_its_buttons(desktop):
    log_length = len(desktop.log())
    desktop.ssh("python3 /tmp/devices.py game-controller")
    expect("Grabbed" not in desktop.log()[log_length:], "we take the game controller")


def check_the_text_of_espanso_does_not_come_from_our_keyboard(desktop):
    since = desktop.now()
    desktop.start_device("espanso")
    desktop.wait_until("the app gets a key", lambda: desktop.events("keyup", since), 10)
    desktop.signal_device("end")
    keys = [event[0] for event in desktop.events("key", since)]
    expect(keys == ["F7"], f"the app got the keys {keys}")


def check_a_remapper_that_just_started_gets_the_keyboards(desktop):
    desktop.ssh("nohup python3 /tmp/devices.py starting-remapper > /tmp/remapper.log 2>&1 &")
    desktop.start_mousemaster("window.properties")
    desktop.wait_until("the remapper ends", lambda: "test remapper is gone" in desktop.log(), 10)
    desktop.wait_until(
        "we grab the keyboard again",
        lambda: "Grabbed the keyboard" in desktop.log().rpartition("test remapper is gone")[2],
        10,
    )
    remapper_errors = desktop.ssh("cat /tmp/remapper.log")
    expect(not remapper_errors, f"the remapper does not get the keyboards: {remapper_errors}")


def check_a_remapper_gets_a_keyboard_that_the_user_plugs_in(desktop):
    log_length = len(desktop.log())
    desktop.ssh("nohup python3 /tmp/devices.py remapper > /tmp/remapper.log 2>&1 &")
    desktop.wait_until(
        "we grab the keyboard of the remapper",
        lambda: "Grabbed the keyboard test remapper" in desktop.log()[log_length:],
        10,
    )
    desktop.qmp("device_add", driver="usb-kbd", id="plugged-keyboard", bus="usb.0")
    try:
        desktop.wait_until(
            "the remapper ends", lambda: "test remapper is gone" in desktop.log()[log_length:], 10
        )
    finally:
        desktop.qmp("device_del", id="plugged-keyboard")
    remapper_errors = desktop.ssh("cat /tmp/remapper.log")
    desktop.wait_until(
        "we grab the keyboard again",
        lambda: "Grabbed the keyboard" in desktop.log().rpartition("test remapper is gone")[2],
        10,
    )
    expect(not remapper_errors, f"the remapper does not get the keyboard: {remapper_errors}")


def check_the_keyboard_is_released_while_a_program_takes_our_keys(desktop):
    log_length = len(desktop.log())
    desktop.start_device("grab")
    desktop.wait_until(
        "we see the other program",
        lambda: "another program takes the keys" in desktop.log()[log_length:],
    )
    key_while_taken = desktop.tap_and_receive_key("f7")
    desktop.signal_device("end")
    desktop.wait_until(
        "we grab the keyboard again",
        lambda: "Grabbed the keyboard" in desktop.log()[log_length:],
        10,
    )
    key_after = desktop.tap_and_receive_key("f7")
    expect(
        (key_while_taken, key_after) == ("F7", "k"),
        f"the app got {key_while_taken} while our keys were taken, then {key_after}",
    )


def check_the_indicator_is_beside_the_cursor(desktop):
    desktop.move_physical_mouse_and_locate(-3000, -3000)
    mouse_x, mouse_y = desktop.move_physical_mouse_and_locate(200, 200)
    width, _ = desktop.take_still_screenshot()
    desktop.tap("f6")
    pixels = desktop.wait_for_screenshot(
        "the indicator shows", lambda pixels: b"\xff\x00\xff" in pixels
    )
    desktop.tap("esc")
    indicator_pixels = [
        (i % width, i // width)
        for i in range(width * 1080)
        if pixels[3 * i : 3 * i + 3] == b"\xff\x00\xff"
    ]
    expect(indicator_pixels, "no indicator shows")
    x_distance = min(x for x, _ in indicator_pixels) - mouse_x
    y_distance = min(y for _, y in indicator_pixels) - mouse_y
    # The cursor is an arrow of 24 pixels, and the indicator starts at its bottom right.
    expect(
        5 <= x_distance <= 14 and 9 <= y_distance <= 22,
        f"the indicator is {x_distance, y_distance} from the mouse position",
    )


def check_the_start_does_not_wait_for_the_mouse(desktop):
    # The text field hides the cursor while the user types.
    desktop.open_probe("text")
    try:
        desktop.move_physical_mouse_and_locate(300, 300)
        desktop.tap("a", "b")
        desktop.start_mousemaster("window.properties")
    finally:
        desktop.open_probe(*probe_arguments)


def take_window_screenshots(desktop):
    _, empty = desktop.take_still_screenshot()
    screenshots = []
    for key in "f6", "f5":
        desktop.tap(key)
        screenshots.append(
            desktop.wait_for_screenshot("the window shows", lambda pixels: pixels != empty)
        )
        desktop.tap("esc")
        desktop.wait_for_screenshot("the window hides", lambda pixels: pixels == empty)
    return screenshots


def check_windows_look_the_same_with_a_scale_for_qt_apps(desktop):
    screenshots = take_window_screenshots(desktop)
    try:
        desktop.start_mousemaster(
            "window.properties",
            "QT_SCALE_FACTOR=2 QT_SCREEN_SCALE_FACTORS=2 QT_FONT_DPI=192",
        )
        scaled_screenshots = take_window_screenshots(desktop)
        errors = desktop.errors()
    finally:
        desktop.start_mousemaster("window.properties")
    expect(not errors, f"the log says {errors[:1]}")
    expect(scaled_screenshots == screenshots, "the windows do not look the same")


def check_windows_look_the_same_after_an_idle_time(desktop):
    def shared_image_kilobytes():
        return int(
            desktop.ssh(
                "awk '/^[0-9a-f]+-/ {ours = /memfd:mousemaster|SYSV/} "
                "/^Rss/ && ours {sum += $2} END {print sum + 0}' "
                "/proc/$(pgrep -f -- --configuration-file= | head -1)/smaps"
            )
        )

    screenshots = take_window_screenshots(desktop)
    expect(shared_image_kilobytes() > 1000, "our windows have no shared images")
    # We free the images of the hidden windows after 10 seconds without a key.
    time.sleep(12)
    kilobytes = shared_image_kilobytes()
    expect(kilobytes < 100, f"the hidden windows keep {kilobytes} kB of images")
    expect(take_window_screenshots(desktop) == screenshots, "the windows do not look the same")


def check_the_shipped_configurations_start(desktop):
    # At the start, we draw hints for later, and only then read the keys. A key that we read shows
    # that the start is over.
    def tap_key_and_find_it_in_the_log():
        desktop.tap("esc")
        return "Key +esc" in desktop.log()

    try:
        for configuration in glob.glob(
                os.path.join(here, "../../../../configuration/*.properties")):
            desktop.start_mousemaster(configuration)
            name = os.path.basename(configuration)
            desktop.wait_until(f"we read a key with {name}", tap_key_and_find_it_in_the_log, 20)
            errors = desktop.errors()
            expect(not errors, f"with {name} the log says {errors[:1]}")
    finally:
        desktop.start_mousemaster("window.properties")


def check_the_start_needs_no_mouse(desktop):
    read_devices_command = "cat /proc/bus/input/devices"
    desktop.qmp("device_del", id="mouse0")
    try:
        desktop.wait_until(
            "the mouse is gone", lambda: "USB Mouse" not in desktop.ssh(read_devices_command)
        )
        desktop.start_mousemaster("window.properties")
    finally:
        desktop.qmp("device_add", driver="usb-mouse", id="mouse0", bus="usb.0")
        desktop.wait_until(
            "the mouse is back", lambda: "USB Mouse" in desktop.ssh(read_devices_command)
        )
