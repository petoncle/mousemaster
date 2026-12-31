import time
from contextlib import contextmanager
from desktop import expect, sway_message_program_by_desktop, wlr_randr_desktops
from labels import label_problems, move_mouse_out_of_the_boxes, take_label_screenshot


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
    desktop.wait_until("the app gets c", lambda: ["c"] in desktop.events("keyup", since))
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
        _, *after = click(desktop, "f")
        moved, drifted = (after[axis] - before[axis]) * sign, after[1 - axis] - before[1 - axis]
        expect(
            160 <= moved <= 240 and abs(drifted) < 1,
            f"{key} moved {moved} and {drifted} on the other axis",
        )
    desktop.tap("esc")


def wheel_direction_problems(desktop):
    desktop.tap("f8")
    problems = []
    for key, axis, sign in ("s", 1, 1), ("w", 1, -1), ("d", 0, 1), ("a", 0, -1):
        since = desktop.now()
        desktop.hold(key, 0.5)

        def notches():
            return [float(event[axis]) for event in desktop.events("scroll", since)]

        # 1200 units each second, 120 units in a notch. Our device sends the click after the wheel,
        # but a desktop that takes whole notches gets them another way.
        desktop.wait_until(f"{key} turns the wheel", lambda: abs(sum(notches())) >= 3.5)
        click(desktop, "f")
        scrolls = desktop.events("scroll", since)
        turned = [float(event[axis]) for event in scrolls]
        other = [float(event[1 - axis]) for event in scrolls]
        if not (3.5 <= sum(turned) * sign <= 6.5 and not any(other)):
            problems.append(
                f"{key} turned {sum(turned)} notches and {sum(other)} on the other axis"
            )
    desktop.tap("esc")
    return problems


def check_the_wheel_turns_the_right_way(desktop):
    problems = wheel_direction_problems(desktop)
    expect(not problems, "; ".join(problems))


# The setting of a person reverses each mouse, ours too. The other devices refuse it.
x11_natural_scrolling_command = (
    "for device in $(xinput list --id-only); do "
    "xinput set-prop $device 'libinput Natural Scrolling Enabled' {} 2> /dev/null; done; true"
)
labwc_natural_scrolling_command = (
    "echo '<labwc_config><libinput><device category=\"default\"><naturalScroll>{}"
    "</naturalScroll></device></libinput></labwc_config>' > ~/.config/labwc/rc.xml; "
    "pkill -HUP -x labwc"
)
cosmic_natural_scrolling_command = (
    "mkdir -p ~/.config/cosmic/com.system76.CosmicComp/v1; echo '(state: Enabled, scroll_config: "
    "Some((method: None, natural_scroll: Some({}), scroll_button: None, scroll_factor: None)))' "
    "> ~/.config/cosmic/com.system76.CosmicComp/v1/input_default"
)
mango_natural_scrolling_command = (
    "printf 'exec_once=start-session-programs\\nmouse_natural_scrolling={}\\n' "
    "> ~/.config/mango/config.conf; mmsg -d reload_config"
)
# Budgie keeps the configuration of its labwc in a folder of its own.
budgie_natural_scrolling_command = (
    "sed -i 's|<naturalScroll>[a-z]*</naturalScroll>|<naturalScroll>{}</naturalScroll>|' "
    "~/.config/budgie-desktop/labwc/rc.xml; pkill -HUP -x labwc"
)
natural_scrolling_commands_by_desktop = {
    **{
        name: (
            f"{program} input type:pointer natural_scroll enabled",
            f"{program} input type:pointer natural_scroll disabled",
        )
        for name, program in sway_message_program_by_desktop.items()
    },
    "gnome": (
        "gsettings set org.gnome.desktop.peripherals.mouse natural-scroll true",
        "gsettings set org.gnome.desktop.peripherals.mouse natural-scroll false",
    ),
    "x11": (x11_natural_scrolling_command.format(1), x11_natural_scrolling_command.format(0)),
    "hyprland": (
        "hyprctl eval 'hl.config({ input = { natural_scroll = true } })'",
        "hyprctl eval 'hl.config({ input = { natural_scroll = false } })'",
    ),
    "labwc": (
        labwc_natural_scrolling_command.format("yes"),
        labwc_natural_scrolling_command.format("no"),
    ),
    "river": (
        "riverctl input '*' natural-scroll enabled",
        "riverctl input '*' natural-scroll disabled",
    ),
    "wayfire": (
        "sed -i 's/^mouse_natural_scroll = .*/mouse_natural_scroll = true/' ~/.config/wayfire.ini",
        "sed -i 's/^mouse_natural_scroll = .*/mouse_natural_scroll = false/' ~/.config/wayfire.ini",
    ),
    "cosmic": (
        cosmic_natural_scrolling_command.format("true"),
        cosmic_natural_scrolling_command.format("false"),
    ),
    "mango": (
        mango_natural_scrolling_command.format(1),
        mango_natural_scrolling_command.format(0),
    ),
    "umbriel": (
        "umbriel config set input.mouse.natural_scroll true",
        "umbriel config unset input.mouse.natural_scroll",
    ),
    "budgie": (
        budgie_natural_scrolling_command.format("yes"),
        budgie_natural_scrolling_command.format("no"),
    ),
}


def physical_notch_scrolls_down(desktop):
    since = desktop.now()

    def app_gets_a_notch():
        for down in True, False:
            desktop.qmp(
                "input-send-event",
                events=[{"type": "btn", "data": {"down": down, "button": "wheel-down"}}],
            )
        return desktop.events("scroll", since)

    # On X11, the app gets no event for the first notch.
    desktop.wait_until("the app gets a notch", app_gets_a_notch)
    return float(desktop.events("scroll", since)[-1][1]) > 0


def check_natural_scrolling_does_not_reverse_the_wheel_commands(desktop):
    command, back_command = natural_scrolling_commands_by_desktop[desktop.name]
    desktop.run_in_session(command)
    try:
        desktop.wait_until(
            "the desktop reverses the wheel", lambda: not physical_notch_scrolls_down(desktop), 20
        )
        # We read the setting a moment after the desktop.
        desktop.wait_until(
            "the wheel commands turn the right way",
            lambda: not wheel_direction_problems(desktop),
            20,
        )
    finally:
        desktop.run_in_session(back_command)
        desktop.wait_until(
            "the desktop turns the wheel back", lambda: physical_notch_scrolls_down(desktop), 20
        )


# niri runs in cage in the test machine: its setting does not reverse the wheel of the mouse.
check_natural_scrolling_does_not_reverse_the_wheel_commands.desktops = list(
    natural_scrolling_commands_by_desktop
)


def move_physical_mouse_in_steps(desktop):
    # A slow move.
    for _ in range(20):
        desktop.move_physical_mouse(-10, -5)
        time.sleep(0.01)


def check_a_move_starts_where_the_physical_mouse_is(desktop):
    desktop.tap("f8")
    _, x, y = click(desktop, "f")
    move_physical_mouse_in_steps(desktop)
    desktop.move_physical_mouse_and_locate(0, 0)
    _, physical_x, physical_y = click(desktop, "f")
    expect(
        physical_x < x - 50 and physical_y < y - 20,
        f"the physical mouse went from {x, y} to {physical_x, physical_y}",
    )
    desktop.hold("k", 0.1)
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
        # A press in the menu keeps it open, and tells that the steps are over.
        desktop.move_physical_mouse_and_locate(0, 0)
        desktop.hold("k", 0.1)
        desktop.tap("esc")
        # Escape closes the menu once we are idle.
        desktop.tap("esc")
        desktop.wait_until(
            "the menu closes", lambda: desktop.events("menu", since)[-1] == ["False"]
        )
        x, _ = desktop.move_physical_mouse_and_locate(0, 0)
        expect(x < 960 - 50, f"the move ended at {x}: it started at the middle of the screen")
    finally:
        desktop.open_probe()


# On niri, a move can start from an old position of the mouse while an app shows a menu.
check_a_move_starts_where_the_physical_mouse_is_while_a_menu_is_open.desktops = [
    "x11",
    "gnome",
    "kde",
    *sway_message_program_by_desktop,
    "hyprland",
    "cosmic",
    *wlr_randr_desktops,
]


def check_an_eaten_key_with_the_windows_key_opens_no_launcher(desktop):
    desktop.send_key("meta_l", True)
    desktop.tap("f8")
    desktop.send_key("meta_l", False)
    # A launcher would show by then.
    time.sleep(1.5)
    expect(desktop.events("active")[-1] == ["True"], "the launcher took the focus")
    desktop.tap("esc")


# The other desktops have no launcher on the Windows key.
check_an_eaten_key_with_the_windows_key_opens_no_launcher.desktops = ["gnome", "kde"]


def set_screen_locked(desktop, locked):
    session = desktop.ssh("loginctl show-user tester -p Display --value").strip()
    path = desktop.ssh(
        "busctl call org.freedesktop.login1 /org/freedesktop/login1 "
        f"org.freedesktop.login1.Manager GetSession s {session}"
    ).split('"')[1]
    old_hint = desktop.ssh(
        f"busctl get-property org.freedesktop.login1 {path} "
        "org.freedesktop.login1.Session LockedHint"
    ).split()[-1]
    if old_hint == str(locked).lower():
        return
    log_length = len(desktop.log())
    desktop.ssh(
        f"busctl call org.freedesktop.login1 {path} "
        f"org.freedesktop.login1.Session SetLockedHint b {str(locked).lower()}"
    )
    line = "Released the keyboards" if locked else "Grabbed the keyboard"
    desktop.wait_until(f"the log says {line}", lambda: line in desktop.log()[log_length:])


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
        desktop.wait_until("the app gets k", lambda: ["k"] in desktop.events("keyup", since))
        keys = [event[0] for event in desktop.events("key", since)]
        expect(keys == ["F8", "k"], f"the app got {keys} while the screen was locked")
    finally:
        desktop.send_key("f", False)
        set_screen_locked(desktop, False)
    since = desktop.now()
    desktop.tap("esc")
    desktop.tap("x")
    desktop.wait_until("the app gets x", lambda: ["x"] in desktop.events("keyup", since))
    keys = [event[0] for event in desktop.events("key", since)]
    expect(keys == ["x"], f"the app got {keys} after the unlock")


second_screen_command_by_desktop = {
    **{
        name: f"{program} output Virtual-1 pos 0 0; {program} output Virtual-2 pos 1920 0 scale 1.5"
        for name, program in sway_message_program_by_desktop.items()
    },
    "kde": "kscreen-doctor output.Virtual-1.position.0,0 output.Virtual-2.position.1920,0 "
    "output.Virtual-2.scale.1.5",
    "gnome": "gdctl set --logical-monitor --primary --monitor Virtual-1 "
    "--logical-monitor --monitor Virtual-2 --scale 1.5 --right-of Virtual-1",
    "x11": "xrandr --output Virtual-2 --auto --right-of Virtual-1",
    "hyprland": 'hyprctl eval \'hl.monitor({ output = "Virtual-1", position = "0x0" }); '
    'hl.monitor({ output = "Virtual-2", position = "1920x0", scale = 1.5 })\'',
    **{
        name: "wlr-randr --output Virtual-1 --pos 0,0 --output Virtual-2 --pos 1920,0 --scale 1.5"
        for name in wlr_randr_desktops
    },
    "cosmic": "cosmic-randr position Virtual-1 0 0; "
    "cosmic-randr mode Virtual-2 1280 1024 --pos-x 1920 --pos-y 0 --scale 1.5",
}


def second_screen_size(desktop):
    # 1280 / 1.5 is no whole number. GNOME and Hyprland refuse a scale that gives such a size, and
    # Wayfire drops the fraction.
    return (1440, 900) if desktop.name in ("gnome", "hyprland", "wayfire") else (1280, 1024)


def desktop_has_the_second_screen(desktop):
    # X11 turns on no new screen by itself.
    if desktop.name == "x11":
        return "Virtual-2 connected" in desktop.ssh("bash /tmp/start.sh session xrandr")
    return len(desktop.screens()) == 2


def second_screen_is_right_of_the_first(desktop):
    # scroll makes a scale of 1.5 into 1.6, for a whole size in points.
    width, height = second_screen_size(desktop)
    screens = desktop.screens()
    return len(screens) == 2 and any(
        x > 0
        and (screen_width, screen_height) == (width, height)
        and (screen_scale == 1 if desktop.name == "x11" else screen_scale > 1)
        for x, _, screen_width, screen_height, screen_scale in screens
    )


@contextmanager
def second_screen(desktop):
    desktop.set_second_screen_size(*second_screen_size(desktop))
    try:
        desktop.wait_until(
            "the desktop has the second screen", lambda: desktop_has_the_second_screen(desktop), 10
        )
        desktop.run_in_session(second_screen_command_by_desktop[desktop.name])
        desktop.wait_until(
            "the second screen is right of the first",
            lambda: second_screen_is_right_of_the_first(desktop),
            10,
        )
        yield
    finally:
        desktop.set_second_screen_size(0, 0)
        desktop.wait_until("we see one screen", lambda: len(desktop.screens()) == 1, 10)
        desktop.open_probe()


# Without the minimum distance to the edge, the last pixel of Sway, KDE, labwc, River and Wayfire is
# on the second screen at these scales. Hyprland makes the size of a screen in points whole. scroll
# stops when the second screen goes away after these changes.
first_screen_scale_by_desktop = {
    **{name: 1.3 for name in sway_message_program_by_desktop if name != "scroll"},
    "kde": 2,
    "hyprland": 1.6,
    **{name: 1.3 for name in wlr_randr_desktops},
    "cosmic": 1.3,
}


def first_screen_scale_command(desktop, scale):
    logical_width = int(1920 / scale)
    wlr_randr_command = (
        f"wlr-randr --output Virtual-1 --scale {scale} --output Virtual-2 --pos {logical_width},0"
    )
    return {
        **{
            name: f"{program} output Virtual-1 scale {scale}; "
            f"{program} output Virtual-2 pos {logical_width} 0"
            for name, program in sway_message_program_by_desktop.items()
        },
        "kde": f"kscreen-doctor output.Virtual-1.scale.{scale} "
        f"output.Virtual-2.position.{logical_width},0",
        "hyprland": 'hyprctl eval \'hl.monitor({ output = "Virtual-1", position = "0x0", '
        f'scale = {scale} }}); hl.monitor({{ output = "Virtual-2", '
        f'position = "{logical_width}x0", scale = 1.5 }})\'',
        **{name: wlr_randr_command for name in wlr_randr_desktops},
        "cosmic": f"cosmic-randr mode Virtual-1 1920 1080 --scale {scale}; "
        f"cosmic-randr position Virtual-2 {logical_width} 0",
    }[desktop.name]


def move_physical_mouse_out_of_the_probe(desktop, x_distance):
    since = desktop.now()
    desktop.move_physical_mouse(x_distance, 0)
    desktop.wait_until("the mouse leaves the probe", lambda: desktop.events("leave", since))


def open_probe_on_the_second_screen(desktop):
    # Sway opens an active window on the screen that has the mouse, and River on its focused screen.
    move_physical_mouse_out_of_the_probe(desktop, 1500)
    if desktop.name == "river":
        desktop.run_in_session("riverctl focus-output next")
    desktop.open_probe("second-screen")


def check_the_last_pixel_is_not_on_the_second_screen(desktop):
    with second_screen(desktop):
        open_probe_on_the_second_screen(desktop)
        try:
            scale = first_screen_scale_by_desktop[desktop.name]
            desktop.run_in_session(first_screen_scale_command(desktop, scale))
            desktop.wait_until(
                "the first screen has its scale",
                lambda: any(screen[0] == 0 and screen[4] == scale for screen in desktop.screens()),
            )
            # The hints show on the screen that has the mouse.
            move_physical_mouse_out_of_the_probe(desktop, -3000)
            since = desktop.now()
            desktop.tap("f8")
            desktop.tap("f9")
            desktop.select_hint("b")
            desktop.tap("f9")
            move_count = len(desktop.moves())
            desktop.tap("e")
            desktop.wait_until("e moves the mouse", lambda: len(desktop.moves()) > move_count)
            # A move to the second screen would reach the probe by then.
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
        empty_screens = [desktop.take_still_screenshot(head)[1] for head in (0, 1)]
        desktop.tap("f10")
        for head, empty in enumerate(empty_screens):
            desktop.wait_for_screenshot(
                f"the hints show on the screen {head + 1}", lambda pixels: pixels != empty, head
            )
        since = desktop.now()
        desktop.tap("esc")
        for head, empty in enumerate(empty_screens):
            desktop.wait_for_screenshot(
                f"the hints hide on the screen {head + 1}", lambda pixels: pixels == empty, head
            )
        desktop.tap("esc")
        expect(not desktop.events("active", since), "the app loses the keyboard for a moment")


check_an_app_stays_active_when_hints_on_two_screens_hide.desktops = list(
    second_screen_command_by_desktop
)


def check_a_hint_reaches_the_second_screen(desktop):
    with second_screen(desktop):
        # The hints show on the screen that has the mouse.
        open_probe_on_the_second_screen(desktop)
        desktop.tap("f8")
        scale = next(screen[4] for screen in desktop.screens() if screen[0] > 0)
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


check_a_hint_reaches_the_second_screen.desktops = list(second_screen_command_by_desktop)


def check_labels_are_centered_in_their_boxes_on_the_second_screen(desktop):
    # The cells of the grid of 5 by 4 have whole sizes on the second screen.
    with second_screen(desktop):
        open_probe_on_the_second_screen(desktop)
        move_mouse_out_of_the_boxes(desktop, second_screen_size(desktop))
        desktop.tap("f4")
        width, pixels = take_label_screenshot(desktop, (5, 4), head=1)
        desktop.tap("esc")
        problems = label_problems(width, pixels, (5, 4))
        expect(not problems, "; ".join(problems[:4]))


check_labels_are_centered_in_their_boxes_on_the_second_screen.desktops = list(
    second_screen_command_by_desktop
)
