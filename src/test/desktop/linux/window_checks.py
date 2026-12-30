import glob
import os
import time
from desktop import expect, here

probe_arguments = ["squares"]
min_color_difference = 60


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
        # The window can still show its closing animation.
        time.sleep(1)
        log_length = len(desktop.log())
        desktop.tap("f8")
        time.sleep(0.5)
        new_log = desktop.log()[log_length:]
        expect("Key +f8" in new_log, "we do not see the key")
        expect("Switching to probe-mode" not in new_log, "the closed app is still active")
    finally:
        desktop.open_probe(*probe_arguments)


def changed_count(pixels, other_pixels):
    return sum(
        abs(pixels[i] - other_pixels[i]) > min_color_difference for i in range(0, len(pixels), 31)
    )


def expect_magnified(width, before, zoomed):
    different = [
        (x, y)
        for x in range(4, 1920, 12)
        for y in range(4, 1080, 12)
        if max(
            abs(
                zoomed[3 * (y * width + x) + color]
                - before[3 * ((540 + (y - 540) // 2) * width + 960 + (x - 960) // 2) + color]
            )
            for color in range(3)
        )
        > min_color_difference
    ]
    # The cursor keeps its size, and the squares have soft edges.
    expect(
        len(different) < 200,
        f"{len(different)} of 14400 pixels are not magnified, such as {different[:5]}",
    )


def check_the_zoom_magnifies_the_screen(desktop):
    width, before = desktop.take_still_screenshot()
    desktop.tap("f9")
    time.sleep(0.8)
    _, zoomed = desktop.take_screenshot()
    desktop.tap("esc")
    time.sleep(0.3)
    _, after = desktop.take_screenshot()
    expect_magnified(width, before, zoomed)
    expect(changed_count(before, zoomed) > 20000, "the zoom changes nothing")
    expect(changed_count(before, after) < 100, "the screen is not the same after the zoom")


set_gnome_screen_command = "gdctl set --logical-monitor --primary --monitor Virtual-1"
rotation_commands_by_desktop = {
    "x11": (
        ["xrandr --output Virtual-1 --rotate left"],
        "xrandr --output Virtual-1 --rotate normal",
    ),
    "sway": (
        [
            "swaymsg output Virtual-1 transform 90",
            "swaymsg output Virtual-1 transform flipped-90",
            "swaymsg output Virtual-1 transform flipped-270",
        ],
        "swaymsg output Virtual-1 transform normal",
    ),
    "kde": (
        ["kscreen-doctor output.Virtual-1.rotation.left"],
        "kscreen-doctor output.Virtual-1.rotation.none",
    ),
    "gnome": (
        [f"{set_gnome_screen_command} --transform 90"],
        f"{set_gnome_screen_command} --transform normal",
    ),
}
scale_commands_by_desktop = {
    "sway": ("swaymsg output Virtual-1 scale 1.5", "swaymsg output Virtual-1 scale 1"),
    "kde": ("kscreen-doctor output.Virtual-1.scale.1.5", "kscreen-doctor output.Virtual-1.scale.1"),
    "gnome": (f"{set_gnome_screen_command} --scale 1.5", f"{set_gnome_screen_command} --scale 1"),
}


def set_screen(desktop, command):
    before = desktop.events("window-size")[-1]
    desktop.run_in_session(command)
    desktop.wait_until(
        "the window has a new size or scale", lambda: desktop.events("window-size")[-1] != before
    )
    time.sleep(1)


def check_the_zoom_magnifies_a_rotated_screen(desktop):
    rotate_commands, turn_back_command = rotation_commands_by_desktop[desktop.name]
    for rotate_command in rotate_commands:
        try:
            set_screen(desktop, rotate_command)
            check_the_zoom_magnifies_the_screen(desktop)
        finally:
            set_screen(desktop, turn_back_command)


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
        desktop.tap("f9")
        time.sleep(0.8)
    finally:
        set_screen(desktop, scale_back_command)
    _, zoomed = desktop.take_screenshot()
    desktop.tap("esc")
    expect_magnified(width, before, zoomed)


# On GNOME, the scale also changes the size of the screen in pixels, which ends the zoom.
check_the_zoom_stays_when_the_scale_changes.desktops = ["sway", "kde"]


def center_changed_count(pixels, other_pixels):
    return sum(
        abs(pixels[i] - other_pixels[i]) > min_color_difference
        for y in range(500, 580)
        for i in range(3 * (1920 * y + 920), 3 * (1920 * y + 1000))
    )


def take_screenshot_with_menu(desktop, *keys):
    since = desktop.now()
    for key in keys:
        desktop.tap(key)
    desktop.wait_until("the menu opens", lambda: desktop.events("menu", since) == [["True"]])
    time.sleep(1)
    _, pixels = desktop.take_screenshot()
    desktop.wait_until("the menu closes", lambda: desktop.events("menu", since)[-1] == ["False"])
    time.sleep(0.5)
    return pixels


def check_a_hint_shows_above_a_menu(desktop):
    menu = take_screenshot_with_menu(desktop, "f11")
    menu_and_hint = take_screenshot_with_menu(desktop, "f11", "f8")
    _, hint = desktop.take_screenshot()
    desktop.tap("esc")
    _, empty = desktop.take_still_screenshot()
    expect(center_changed_count(empty, menu) > 1000, "no menu shows")
    expect(center_changed_count(empty, hint) > 100, "no hint shows")
    expect(center_changed_count(menu, menu_and_hint) > 100, "the menu covers the hint")


def check_hints_come_back_with_the_screen(desktop):
    _, empty = desktop.take_still_screenshot()
    desktop.tap("f8")
    _, before = desktop.take_still_screenshot()
    expect(changed_count(empty, before) > 100, "no hint shows")
    # Sway ignores the first enabling of a virtual screen.
    desktop.run_in_session(
        "swaymsg output Virtual-1 disable; sleep 1; swaymsg output Virtual-1 enable; sleep 0.5; "
        "swaymsg output Virtual-1 enable"
    )
    time.sleep(2)
    _, after = desktop.take_still_screenshot()
    desktop.tap("esc")
    expect(changed_count(before, after) < 100, "the screen is not the same with the hint")
    desktop.tap("f8")
    _, again = desktop.take_still_screenshot()
    desktop.tap("esc")
    expect(changed_count(before, again) < 100, "a new hint does not show")


# The other desktops keep their only screen.
check_hints_come_back_with_the_screen.desktops = ["sway"]


def check_the_screen_shows_while_the_compositor_is_off(desktop):
    set_compositor_command = "xfconf-query -c xfwm4 -p /general/use_compositing -s"
    _, empty = desktop.take_still_screenshot()
    desktop.tap("f8")
    _, before = desktop.take_still_screenshot()
    expect(changed_count(empty, before) > 100, "no hint shows")
    try:
        desktop.run_in_session(f"{set_compositor_command} false")
        time.sleep(1)
        _, uncovered = desktop.take_still_screenshot()
    finally:
        desktop.run_in_session(f"{set_compositor_command} true")
    time.sleep(1)
    _, after = desktop.take_still_screenshot()
    desktop.tap("esc")
    expect(changed_count(empty, uncovered) < 100, "our windows cover the screen")
    expect(changed_count(before, after) < 100, "the hint does not come back")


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
            time.sleep(1)
            received = desktop.tap_and_receive_key("f10")
            expect(received == letter, f"after {command_by_letter[letter]} the app got {received}")
    finally:
        desktop.run_in_session(command_by_letter["l"] + " > /dev/null")


# The other two share no theme in the virtual machines.
check_the_theme_is_known.desktops = ["gnome", "kde"]


def check_a_keyboard_that_is_also_a_mouse_works(desktop):
    since = desktop.now()
    desktop.ssh("python3 /tmp/devices.py keyboard-with-mouse")
    keys = [event[0] for event in desktop.events("key", since)]
    expect(keys == ["k"], f"the app got the keys {keys}")
    expect(len(desktop.events("press", since)) == 1, "the app got no click")
    positions = [float(event[0]) for event in desktop.events("motion", since)]
    expect(
        len(positions) > 5 and positions[-1] - positions[0] > 20, f"the mouse was at {positions}"
    )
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
    desktop.ssh("python3 /tmp/devices.py espanso")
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
    desktop.ssh("nohup python3 /tmp/devices.py grab > /dev/null 2>&1 &")
    desktop.wait_until(
        "we see the other program",
        lambda: "another program takes the keys" in desktop.log()[log_length:],
    )
    key_while_taken = desktop.tap_and_receive_key("f7")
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
    # The emulated mouse makes a long move in many short ones.
    desktop.move_physical_mouse(-3000, -3000)
    time.sleep(0.6)
    desktop.move_physical_mouse(200, 200)
    time.sleep(0.4)
    desktop.tap("f6")
    time.sleep(0.4)
    width, pixels = desktop.take_screenshot()
    desktop.tap("esc")
    indicator_pixels = [
        (i % width, i // width)
        for i in range(width * 1080)
        if pixels[3 * i : 3 * i + 3] == b"\xff\x00\xff"
    ]
    expect(indicator_pixels, "no indicator shows")
    mouse_x, mouse_y = desktop.events("motion")[-1]
    x_distance = min(x for x, _ in indicator_pixels) - float(mouse_x)
    y_distance = min(y for _, y in indicator_pixels) - float(mouse_y)
    # The cursor is an arrow of 24 pixels, and the indicator starts at its bottom right.
    expect(
        5 <= x_distance <= 14 and 9 <= y_distance <= 22,
        f"the indicator is {x_distance, y_distance} from the mouse position",
    )


def check_the_start_does_not_wait_for_the_mouse(desktop):
    # The text field hides the cursor while the user types.
    desktop.open_probe("text")
    try:
        desktop.move_physical_mouse(300, 300)
        time.sleep(0.2)
        desktop.tap("a", "b")
        desktop.start_mousemaster("window.properties")
    finally:
        desktop.open_probe(*probe_arguments)


def take_window_screenshots(desktop):
    screenshots = []
    for key in "f6", "f8":
        desktop.tap(key)
        time.sleep(0.4)
        screenshots.append(desktop.take_still_screenshot()[1])
        desktop.tap("esc")
        time.sleep(0.4)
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
