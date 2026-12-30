import time
from contextlib import contextmanager
from desktop import expect


def click(desktop, key):
    since = desktop.now()
    desktop.tap(key)
    desktop.wait_until(f"{key} clicks", lambda: desktop.events("release", since))
    button, x, y = desktop.events("press", since)[-1]
    return int(button), float(x), float(y)


def check_typing_reaches_the_app(desktop):
    since = desktop.now()
    desktop.tap("a")
    desktop.tap("shift", "b")
    desktop.tap("f8")
    desktop.tap("esc")
    desktop.tap("c")
    time.sleep(0.5)
    keys = [event[0] for event in desktop.events("key", since)]
    expect(keys == ["a", "Shift_L", "B", "c"], f"the app got the keys {keys}")
    released = [event[0] for event in desktop.events("keyup", since)]
    expect(len(released) == 4, f"the app got the releases {released}")


def check_a_hint_moves_to_its_pixel(desktop):
    desktop.tap("f8")
    for key, x, y in ("a", 1 / 4, 1 / 4), ("d", 3 / 4, 3 / 4):
        desktop.tap("f9")
        move = desktop.select_hint(key)
        expect(
            abs(move[0] - 1920 * x) <= 1 and abs(move[1] - 1080 * y) <= 1, f"{key} moves to {move}"
        )
        for button_key, button in ("f", 1), ("g", 3), ("h", 2):
            pressed_button, *position = click(desktop, button_key)
            expect(pressed_button == button, f"{button_key} pressed the button {pressed_button}")
            expect(
                all(abs(got - pixel - 0.5) < 0.51 for got, pixel in zip(position, move)),
                f"{button_key} after the hint {key}: the app got {position}, expected {move}",
            )
    desktop.tap("esc")


def check_moves_follow_the_held_key(desktop):
    desktop.tap("f8")
    for key, axis, sign in ("l", 0, 1), ("j", 0, -1), ("k", 1, 1), ("i", 1, -1):
        _, *before = click(desktop, "f")
        desktop.hold(key, 0.5)
        time.sleep(0.1)
        _, *after = click(desktop, "f")
        moved, drifted = (after[axis] - before[axis]) * sign, after[1 - axis] - before[1 - axis]
        expect(
            160 <= moved <= 240 and abs(drifted) < 1,
            f"{key} moved {moved} and {drifted} on the other axis",
        )
    desktop.tap("esc")


def expect_right_wheel_directions(desktop):
    desktop.tap("f8")
    for key, axis, sign in ("s", 1, 1), ("w", 1, -1), ("d", 0, 1), ("a", 0, -1):
        since = desktop.now()
        desktop.hold(key, 0.5)
        time.sleep(0.2)
        turned = [float(event[axis]) for event in desktop.events("scroll", since)]
        other = [float(event[1 - axis]) for event in desktop.events("scroll", since)]
        # 1200 units each second, 120 units in a notch.
        expect(
            3.5 <= sum(turned) * sign <= 6.5 and not any(other),
            f"{key} turned {sum(turned)} notches and {sum(other)} on the other axis",
        )
    desktop.tap("esc")


def check_the_wheel_turns_the_right_way(desktop):
    expect_right_wheel_directions(desktop)


natural_scrolling_commands_by_desktop = {
    "sway": (
        "swaymsg input type:pointer natural_scroll enabled",
        "swaymsg input type:pointer natural_scroll disabled",
    ),
    "gnome": (
        "gsettings set org.gnome.desktop.peripherals.mouse natural-scroll true",
        "gsettings set org.gnome.desktop.peripherals.mouse natural-scroll false",
    ),
    "x11": (
        "xinput set-prop pointer:mousemaster 'libinput Natural Scrolling Enabled' 1",
        "xinput set-prop pointer:mousemaster 'libinput Natural Scrolling Enabled' 0",
    ),
}


def check_natural_scrolling_does_not_reverse_the_wheel_commands(desktop):
    command, back_command = natural_scrolling_commands_by_desktop[desktop.name]
    desktop.run_in_session(command)
    try:
        time.sleep(0.5)
        expect_right_wheel_directions(desktop)
    finally:
        desktop.run_in_session(back_command)
        time.sleep(0.5)


check_natural_scrolling_does_not_reverse_the_wheel_commands.desktops = list(
    natural_scrolling_commands_by_desktop
)


def move_physical_mouse_in_steps(desktop):
    for _ in range(20):
        desktop.move_physical_mouse(-10, -5)
        time.sleep(0.01)
    time.sleep(0.3)


def check_a_move_starts_where_the_physical_mouse_is(desktop):
    desktop.tap("f8")
    _, x, y = click(desktop, "f")
    move_physical_mouse_in_steps(desktop)
    _, physical_x, physical_y = click(desktop, "f")
    expect(
        physical_x < x - 50 and physical_y < y - 20,
        f"the physical mouse went from {x, y} to {physical_x, physical_y}",
    )
    desktop.hold("k", 0.1)
    time.sleep(0.1)
    _, moved_x, moved_y = click(desktop, "f")
    expect(
        abs(moved_x - physical_x) <= 1 and 10 <= moved_y - physical_y <= 80,
        f"the move went from {physical_x, physical_y} to {moved_x, moved_y}",
    )
    desktop.tap("esc")


def check_a_move_starts_where_the_physical_mouse_is_while_a_menu_is_open(desktop):
    desktop.open_probe("menu")
    try:
        desktop.center_mouse()
        desktop.tap("f8")
        since = desktop.now()
        desktop.tap("g")
        desktop.wait_until("the menu opens", lambda: desktop.events("menu", since) == [["True"]])
        move_physical_mouse_in_steps(desktop)
        desktop.hold("k", 0.1)
        desktop.wait_until(
            "the menu closes", lambda: desktop.events("menu", since)[-1] == ["False"]
        )
        # The window sees no motion while the menu is open.
        since = desktop.now()
        desktop.hold("k", 0.1)
        desktop.wait_until("the mouse moves", lambda: desktop.events("motion", since))
        x = float(desktop.events("motion", since)[-1][0])
        expect(x < 960 - 50, f"the move started at {x}, the middle of the screen")
        desktop.tap("esc")
    finally:
        desktop.open_probe()


def check_an_eaten_key_with_the_windows_key_opens_no_launcher(desktop):
    desktop.send_key("meta_l", True)
    desktop.tap("f8")
    desktop.send_key("meta_l", False)
    time.sleep(1.5)
    expect(desktop.events("active")[-1] == ["True"], "the launcher took the focus")
    desktop.tap("esc")


# The other desktops have no launcher on the Windows key.
check_an_eaten_key_with_the_windows_key_opens_no_launcher.desktops = ["gnome", "kde"]


def set_screen_locked(desktop, locked):
    session = desktop.ssh("loginctl show-user tester -p Display --value").strip()
    desktop.ssh(
        f"busctl call org.freedesktop.login1 /org/freedesktop/login1/session/_3{session} "
        f"org.freedesktop.login1.Session SetLockedHint b {str(locked).lower()}"
    )
    time.sleep(0.5)


def check_the_keyboard_is_released_while_the_screen_is_locked(desktop):
    desktop.tap("f8")
    since = desktop.now()
    desktop.send_key("f", True)
    try:
        desktop.wait_until("f presses the button", lambda: desktop.events("press", since))
        set_screen_locked(desktop, True)
        desktop.wait_until("the button is released", lambda: desktop.events("release", since))
        desktop.send_key("f", False)
        since = desktop.now()
        desktop.tap("f8")
        desktop.tap("k")
        time.sleep(0.3)
        keys = [event[0] for event in desktop.events("key", since)]
        expect(keys == ["F8", "k"], f"the app got {keys} while the screen was locked")
    finally:
        desktop.send_key("f", False)
        set_screen_locked(desktop, False)
    since = desktop.now()
    desktop.tap("esc")
    time.sleep(0.3)
    expect(not desktop.events("key", since), "the app got an eaten key after the unlock")


second_screen_command_by_desktop = {
    "sway": "swaymsg output Virtual-1 pos 0 0; swaymsg output Virtual-2 pos 1920 0 scale 1.5",
    "kde": "kscreen-doctor output.Virtual-1.position.0,0 output.Virtual-2.position.1920,0 "
    "output.Virtual-2.scale.1.5",
    "gnome": "gdctl set --logical-monitor --primary --monitor Virtual-1 "
    "--logical-monitor --monitor Virtual-2 --scale 1.5 --right-of Virtual-1",
    "x11": "xrandr --output Virtual-2 --auto --right-of Virtual-1",
}


def second_screen_size(desktop):
    # 1280 / 1.5 is no whole number. GNOME refuses a scale that gives such a size.
    return (1440, 900) if desktop.name == "gnome" else (1280, 1024)


@contextmanager
def second_screen(desktop):
    desktop.set_second_screen_size(*second_screen_size(desktop))
    try:
        time.sleep(3)
        desktop.run_in_session(second_screen_command_by_desktop[desktop.name])
        time.sleep(2)
        yield
    finally:
        desktop.set_second_screen_size(0, 0)
        time.sleep(2)
        desktop.open_probe()


# Without the minimum distance to the edge, the last pixel is on the second screen at these scales.
first_screen_scale_by_desktop = {"sway": 1.3, "kde": 2}


def first_screen_scale_command(desktop, scale):
    logical_width = int(1920 / scale)
    return {
        "sway": f"swaymsg output Virtual-1 scale {scale}; "
        f"swaymsg output Virtual-2 pos {logical_width} 0",
        "kde": f"kscreen-doctor output.Virtual-1.scale.{scale} "
        f"output.Virtual-2.position.{logical_width},0",
    }[desktop.name]


def check_the_last_pixel_is_not_on_the_second_screen(desktop):
    with second_screen(desktop):
        # Sway opens an active window only on the screen that has the mouse.
        desktop.move_physical_mouse(1500, 0)
        time.sleep(0.5)
        desktop.open_probe("second-screen")
        try:
            desktop.run_in_session(
                first_screen_scale_command(desktop, first_screen_scale_by_desktop[desktop.name])
            )
            time.sleep(2)
            # The hints show on the screen that has the mouse.
            desktop.move_physical_mouse(-3000, 0)
            time.sleep(0.5)
            since = desktop.now()
            desktop.tap("f8")
            desktop.tap("f9")
            desktop.select_hint("b")
            desktop.tap("f9")
            desktop.tap("e")
            time.sleep(0.5)
            desktop.tap("esc")
            desktop.tap("esc")
            expect(desktop.moves()[-1][0] == 1919, f"the mouse moves to {desktop.moves()[-1]}")
            expect(not desktop.events("motion", since), "the mouse is on the second screen")
        finally:
            desktop.run_in_session(first_screen_scale_command(desktop, 1))


check_the_last_pixel_is_not_on_the_second_screen.desktops = list(first_screen_scale_by_desktop)


def check_an_app_stays_active_when_hints_on_two_screens_hide(desktop):
    with second_screen(desktop):
        desktop.open_probe()
        desktop.tap("f8")
        log_length = len(desktop.log())
        desktop.tap("f10")
        desktop.wait_until(
            "the hints show",
            lambda: "Switching to all-screens-mode" in desktop.log()[log_length:],
        )
        time.sleep(1)
        since = desktop.now()
        desktop.tap("esc")
        time.sleep(0.5)
        desktop.tap("esc")
        expect(not desktop.events("active", since), "the app loses the keyboard for a moment")


def check_a_hint_reaches_the_second_screen(desktop):
    with second_screen(desktop):
        # The hints show on the screen that has the mouse.
        desktop.move_physical_mouse(1500, 0)
        time.sleep(0.5)
        desktop.open_probe("second-screen")
        desktop.tap("f8")
        scale = 1 if desktop.name == "x11" else 1.5
        width, height = second_screen_size(desktop)
        for key, x, y in ("a", 1 / 4, 1 / 4), ("d", 3 / 4, 3 / 4):
            desktop.tap("f9")
            desktop.select_hint(key)
            _, *position = click(desktop, "f")
            expect(
                abs(position[0] * scale - width * x) <= 2
                and abs(position[1] * scale - height * y) <= 2,
                f"the hint {key} is at {position} of the second screen",
            )
        desktop.tap("esc")
