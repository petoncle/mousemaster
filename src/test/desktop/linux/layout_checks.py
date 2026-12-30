import re
import time
from contextlib import contextmanager
from desktop import Failure, expect, sway_message_program_by_desktop, wlr_randr_desktops

probe_arguments = ["text"]
set_sources_command = "gsettings set org.gnome.desktop.input-sources sources"
# setxkbmap keeps the active layout.
activate_first_x11_layout_command = (
    "python3 -c \"from ctypes import *; x11 = CDLL('libX11.so.6'); "
    "x11.XOpenDisplay.restype = c_void_p; display = c_void_p(x11.XOpenDisplay(None)); "
    'x11.XkbLockGroup(display, 0x100, 0); x11.XCloseDisplay(display)"'
)
set_cosmic_layouts_command = (
    "mkdir -p ~/.config/cosmic/com.system76.CosmicComp/v1; echo '(rules: \"\", model: \"pc105\", "
    "layout: \"{}\", variant: \"\", options: Some(\"grp:menu_toggle\"), repeat_delay: 600, "
    "repeat_rate: 25)' > ~/.config/cosmic/com.system76.CosmicComp/v1/xkb_config"
)
set_niri_layouts_command = (
    "sed -i 's/^            layout .*/            layout \"{}\"/' ~/.config/niri/config.kdl"
)
set_wayfire_layouts_command = "sed -i 's/^xkb_layout = .*/xkb_layout = {}/' ~/.config/wayfire.ini"
set_umbriel_layouts_command = "umbriel config set input.keyboard.layout '\"{}\"'"
set_two_layouts_command_by_desktop = {
    **{
        name: f"{program} 'input type:keyboard xkb_layout \"us,fr\"'; "
        f"{program} input type:keyboard xkb_switch_layout 0"
        for name, program in sway_message_program_by_desktop.items()
    },
    "kde": "kwriteconfig6 --notify --file kxkbrc --group Layout --key Use --type bool true; "
    "kwriteconfig6 --notify --file kxkbrc --group Layout --key LayoutList us,fr; "
    "busctl --user call org.kde.keyboard /Layouts org.kde.KeyboardLayouts setLayout u 0",
    "gnome": f"{set_sources_command} \"[('xkb', 'us'), ('xkb', 'fr')]\"",
    "x11": "setxkbmap -layout us,fr -option grp:menu_toggle; " + activate_first_x11_layout_command,
    "hyprland": "hyprctl eval 'hl.config({ input = { kb_layout = \"us,fr\" } })'; "
    "hyprctl switchxkblayout all 0",
    "cosmic": set_cosmic_layouts_command.format("us,fr"),
    "niri": set_niri_layouts_command.format("us,fr"),
    "wayfire": set_wayfire_layouts_command.format("us,fr"),
    "umbriel": set_umbriel_layouts_command.format("us,fr"),
}
switch_to_next_layout_by_desktop = {
    **{
        name: lambda desktop, program=program: desktop.run_in_session(
            f"{program} input type:keyboard xkb_switch_layout next"
        )
        for name, program in sway_message_program_by_desktop.items()
    },
    "kde": lambda desktop: desktop.run_in_session(
        "busctl --user call org.kde.keyboard /Layouts org.kde.KeyboardLayouts switchToNextLayout"
    ),
    "gnome": lambda desktop: desktop.tap("meta_l", "spc"),
    "x11": lambda desktop: desktop.tap("compose"),
    "hyprland": lambda desktop: desktop.run_in_session("hyprctl switchxkblayout all next"),
    "cosmic": lambda desktop: desktop.tap("compose"),
    "niri": lambda desktop: desktop.run_in_session("niri msg action switch-layout next"),
    "wayfire": lambda desktop: desktop.tap("compose"),
    "umbriel": lambda desktop: desktop.run_in_session("umbriel msg keyboard-layout-next"),
}


def active_layouts(desktop):
    return [
        line.split("displayName=")[1].split(",")[0]
        for line in desktop.log().splitlines()
        if "with active keyboard layout" in line
    ]


def wait_for_layout(desktop, layout):
    desktop.wait_until(f"the layout is {layout}", lambda: active_layouts(desktop)[-1] == layout)


def keymap_layouts(desktop):
    """The layouts of the last keymap that we got from the desktop."""
    keymaps = re.findall(r"Keymap of the layouts \[(.*)\]", desktop.log())
    return keymaps[-1].split(", ") if keymaps else []


def set_layouts(desktop, command, layouts):
    # X11 changes its keymap at once.
    if desktop.name == "x11":
        desktop.run_in_session(command)
        return
    if keymap_layouts(desktop) == layouts:
        return
    desktop.run_in_session(command)
    desktop.wait_until(f"the keymap has {layouts}", lambda: keymap_layouts(desktop) == layouts)


def set_two_layouts(desktop):
    # A desktop keeps the active layout when the same layouts come again. After one layout, the
    # first layout is active.
    if desktop.name != "x11":
        set_layouts(desktop, set_one_layout_command_by_desktop[desktop.name], ["English (US)"])
    set_layouts(
        desktop, set_two_layouts_command_by_desktop[desktop.name], ["English (US)", "French"]
    )


@contextmanager
def fr_azerty(desktop):
    set_two_layouts(desktop)
    try:
        switch_to_next_layout_by_desktop[desktop.name](desktop)
        wait_for_layout(desktop, "French")
        yield
    finally:
        set_two_layouts(desktop)
        wait_for_layout(desktop, "English (US)")


def expect_keys(desktop, layout, keys):
    since = desktop.now()
    log_length = len(desktop.log())
    for key, seen, received in keys:
        desktop.tap(key)
        desktop.wait_until(
            f"the app gets {received} in {layout}",
            lambda: received in [event[0] for event in desktop.events("key", since)],
        )
        expect(
            f"Key +{seen}," in desktop.log()[log_length:],
            f"mousemaster does not see {seen} in {layout}",
        )


def typed_text(desktop, since):
    return "".join(chr(int(event[0])) for event in desktop.events("text", since))


def expect_typed_text(desktop, text, key="f7"):
    desktop.tap("f8")
    since = desktop.now()
    desktop.tap(key)
    try:
        desktop.wait_until("the app gets the text", lambda: typed_text(desktop, since) == text)
    except Failure:
        raise Failure(f"the app got {typed_text(desktop, since)!r}")
    desktop.tap("esc")


def check_a_long_text_reaches_the_app(desktop):
    long_text = "0123456789abcdefghij" * 25
    expect_typed_text(desktop, long_text, "f6")
    # The digits need shift.
    with fr_azerty(desktop):
        expect_typed_text(desktop, long_text, "f6")


check_a_long_text_reaches_the_app.desktops = list(
    set_two_layouts_command_by_desktop
)


def check_a_letter_missing_from_the_layout_is_left_out(desktop):
    with fr_azerty(desktop):
        # The layout has the dead key of the accent, but not the letter.
        expect_typed_text(desktop, "ab", "f9")


check_a_letter_missing_from_the_layout_is_left_out.desktops = list(
    set_two_layouts_command_by_desktop
)


def check_the_layout_follows_the_desktop(desktop):
    with fr_azerty(desktop):
        expect_keys(desktop, "fr", [("q", "a", "a"), ("2", "é", "eacute"), ("semicolon", "m", "m")])
    expect_keys(desktop, "us", [("q", "q", "q"), ("2", "2", "2")])


check_the_layout_follows_the_desktop.desktops = list(
    set_two_layouts_command_by_desktop
)


def check_the_layout_of_the_user_stays_after_a_restart(desktop):
    desktop.run_in_session("setxkbmap fr")
    try:
        desktop.start_mousemaster("layout.properties")
        expect_keys(desktop, "fr", [("q", "a", "a"), ("2", "é", "eacute")])
    finally:
        desktop.run_in_session("setxkbmap us")
        desktop.start_mousemaster("layout.properties")


check_the_layout_of_the_user_stays_after_a_restart.desktops = ["x11"]


def check_accents_reach_the_app(desktop):
    with fr_azerty(desktop):
        # The text needs plain keys, shift, alt gr and dead keys. An app can read a letter with an
        # accent before the keys that it did not handle yet. This does not happen each time, so we
        # type the text 5 times.
        for _ in range(5):
            expect_typed_text(desktop, '(été) #1: "où" Âne; €')


check_accents_reach_the_app.desktops = list(
    set_two_layouts_command_by_desktop
)


# wtype and xdotool do not work on KDE and GNOME. The second run types a letter that the layout does
# not have.
type_command_by_desktop = {
    "x11": "xdotool type xyz; xdotool type xyῶ",
    **{
        name: "wtype xyz; wtype xyῶ"
        for name in (
            *sway_message_program_by_desktop,
            *wlr_randr_desktops,
            "hyprland",
            "niri",
            "cosmic",
        )
    },
}


def check_a_program_that_types_does_not_change_the_layout(desktop):
    layouts = active_layouts(desktop)
    since = desktop.now()
    desktop.run_in_session(type_command_by_desktop[desktop.name])
    desktop.wait_until("the app gets the text", lambda: len(desktop.events("key", since)) >= 6)
    # A reload would show by then.
    time.sleep(0.5)
    expect(active_layouts(desktop) == layouts, "we load the configuration again")
    expect_typed_text(desktop, "ab", "f9")


check_a_program_that_types_does_not_change_the_layout.desktops = list(type_command_by_desktop)


set_one_layout_command_by_desktop = {
    **{
        name: f"{program} input type:keyboard xkb_layout us"
        for name, program in sway_message_program_by_desktop.items()
    },
    "kde": "kwriteconfig6 --notify --file kxkbrc --group Layout --key LayoutList us",
    "gnome": f"{set_sources_command} \"[('xkb', 'us')]\"",
    "hyprland": "hyprctl eval 'hl.config({ input = { kb_layout = \"us\" } })'",
    "cosmic": set_cosmic_layouts_command.format("us"),
    "niri": set_niri_layouts_command.format("us"),
    "wayfire": set_wayfire_layouts_command.format("us"),
    "umbriel": set_umbriel_layouts_command.format("us"),
}


def check_the_layout_is_known_after_a_visit_to_another_console(desktop):
    # The earlier checks leave two layouts. The keymap from before the visit must not have French.
    set_layouts(desktop, set_one_layout_command_by_desktop[desktop.name], ["English (US)"])
    session = desktop.ssh("loginctl show-user tester -p Display --value").strip()

    def session_active():
        return desktop.ssh(f"loginctl show-session {session} -p Active --value").strip() == "yes"

    console = desktop.ssh("cat /sys/class/tty/tty0/active").strip()
    since = desktop.now()
    desktop.ssh("sudo chvt 6")
    desktop.wait_until("the session is in the background", lambda: not session_active())
    # A person stays a moment on the other console.
    time.sleep(1)
    desktop.ssh(f"sudo chvt {console.removeprefix('tty')}")
    desktop.wait_until("the session is back", session_active)
    # The desktop activates the window again a moment after the visit.
    desktop.wait_until(
        "the probe is active again",
        lambda: desktop.events("active", since)[-1:] in ([], [["True"]]),
    )
    if desktop.name == "wayfire":
        # After the visit, Wayfire moves the screen by the width of the second screen of the
        # input checks.
        desktop.run_in_session("wlr-randr --output Virtual-1 --pos 0,0")
    with fr_azerty(desktop):
        expect_keys(desktop, "fr", [("q", "a", "a")])


# The X server of the virtual machine loses its keyboard and its mouse after such a visit.
check_the_layout_is_known_after_a_visit_to_another_console.desktops = list(
    set_one_layout_command_by_desktop
)
