import re
from desktop import expect, sway_message_program_by_desktop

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


# labwc and River do not tell where a window is, and niri does not tell where a tiled window is.
check_ui_hints_are_at_the_middle_of_the_buttons.desktops = [
    "x11",
    "gnome",
    "kde",
    *sway_message_program_by_desktop,
    "hyprland",
    "wayfire",
    "cosmic",
]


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
