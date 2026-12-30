import os
import re
from desktop import expect, here, sway_message_program_by_desktop

probe_arguments = ["buttons"]
center_by_button = {
    "Garden": (380, 230),
    "Window": (1280, 330),
    "Kitchen": (580, 730),
    "Printer": (1580, 880),
}


def expect_text_hints_on_the_buttons(desktop):
    log_length = len(desktop.log())
    positions = []
    for label in "abcd":
        desktop.tap_and_wait_for_hints("f8")
        desktop.tap_and_wait_for_hints("f7")
        positions.append(desktop.select_hint(label))
    for name, (x, y) in center_by_button.items():
        near_count = sum(
            abs(hint_x - x) <= 25 and abs(hint_y - y) <= 15 for hint_x, hint_y in positions
        )
        expect(near_count == 1, f"{near_count} hints are on {name}: the hints are at {positions}")
    counts = re.findall(r"Read (\d+) text elements", desktop.log()[log_length:])
    expect(set(counts) == {"4"}, f"the scans found {counts} texts")


def check_a_scan_does_not_see_our_own_hints(desktop):
    expect_text_hints_on_the_buttons(desktop)


def check_a_scan_of_a_moving_picture_does_not_see_our_own_hints(desktop):
    desktop.open_probe("buttons", "moving")
    try:
        expect_text_hints_on_the_buttons(desktop)
    finally:
        desktop.open_probe(*probe_arguments)


def check_ui_hints_are_at_the_middle_of_the_buttons(desktop):
    for mode_key in ("f9", "f10"):
        positions = []
        for label in "abcd":
            desktop.tap_and_wait_for_hints(mode_key)
            positions.append(desktop.select_hint(label))
        expect(
            sorted(positions) == sorted(center_by_button.values()),
            f"with {mode_key} the hints are at {positions}",
        )


# labwc, River, mango and Budgie do not tell where a window is, and niri does not tell where a tiled
# window is.
check_ui_hints_are_at_the_middle_of_the_buttons.desktops = [
    "x11",
    "gnome",
    "kde",
    *sway_message_program_by_desktop,
    "hyprland",
    "umbriel",
    "wayfire",
    "cosmic",
]


def check_ui_hints_are_at_the_middle_of_the_buttons_of_a_web_page(desktop):
    # The buttons are at half of the centers in the page: the screen has a scale of 2.
    desktop.copy(os.path.join(here, "buttons.html"))
    desktop.run_in_session("swaymsg output '*' scale 2")
    log_length = len(desktop.log())
    try:
        desktop.run_in_session(
            "setsid chromium-browser --ozone-platform=wayland --force-renderer-accessibility "
            "--no-first-run --user-data-dir=/tmp/chromium --kiosk file:///tmp/buttons.html "
            "> /dev/null 2>&1 &"
        )
        desktop.wait_until(
            "chromium is the active app", lambda: "chromium" in desktop.log()[log_length:], 30
        )
        def page_has_its_buttons():
            count = desktop.tap_and_wait_for_hints("f9")
            desktop.tap("esc")
            return count >= len(center_by_button)

        # Chromium gives the accessibility its page a moment after it shows the page.
        desktop.wait_until("the page has its buttons", page_has_its_buttons, 30)
        positions = []
        for label in "abcd":
            desktop.tap_and_wait_for_hints("f9")
            positions.append(desktop.select_hint(label))
        expect(
            all(
                any(abs(x - center_x) <= 2 and abs(y - center_y) <= 2 for x, y in positions)
                for center_x, center_y in center_by_button.values()
            ),
            f"the hints are at {positions}",
        )
    finally:
        desktop.ssh("pkill -f [c]hromium", check=False)
        desktop.run_in_session("swaymsg output '*' scale 1")
        desktop.open_probe(*probe_arguments)


check_ui_hints_are_at_the_middle_of_the_buttons_of_a_web_page.desktops = ["sway"]


def check_the_app_gets_a_copied_word(desktop):
    since = desktop.now()
    desktop.tap_and_wait_for_hints("f8")
    desktop.tap("a")
    desktop.tap("y")
    desktop.tap("esc")
    words = [f"'{name}'" for name in center_by_button]
    desktop.wait_until(
        "the app gets one of the words",
        lambda: any(event[0] in words for event in desktop.events("clipboard", since)),
    )


def check_lines_in_the_clipboard_are_known(desktop):
    for key, typed in (("f3", "l"), ("f2", "w"), ("f4", "l")):
        since = desktop.now()
        desktop.tap(key)
        desktop.wait_until("the clipboard changes", lambda: desktop.events("clipboard", since))
        # We learn the new clipboard a moment after the change.
        desktop.wait_until(
            f"after {key} the app gets {typed}",
            lambda: desktop.tap_and_receive_key("f6") == typed,
        )
