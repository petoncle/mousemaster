#!/usr/bin/python3
"""A fullscreen window that writes each mouse and key event that an app receives, one per line.
probe.py <log> [buttons] [text] [squares] [menu] [moving] [second-screen] [hidden-executable]
[wine]"""
import ctypes
import os
import sys
import time
import gi

gi.require_version("Gtk", "4.0")
from gi.repository import Gtk, Gdk, GLib

log = open(sys.argv[1], "w", buffering=1)
wine_argument = "C:\\probe.exe"
if "wine" in sys.argv:
    with open("/proc/self/cmdline") as command_line:
        if not command_line.read().startswith(wine_argument):
            os.execv(sys.executable, [wine_argument, *sys.argv])
    set_name_option = 15
    ctypes.CDLL(None).prctl(set_name_option, b"probe.exe")
if "hidden-executable" in sys.argv:
    make_dumpable_option = 4
    ctypes.CDLL(None).prctl(make_dumpable_option, 0)
buttons = (
    [("Garden", 300, 200), ("Window", 1200, 300), ("Kitchen", 500, 700), ("Printer", 1500, 850)]
    if "buttons" in sys.argv
    else []
)


def write(*words):
    log.write(" ".join([f"{time.monotonic():.4f}", *map(str, words)]) + "\n")


def activate(app):
    window = Gtk.ApplicationWindow(application=app, decorated=False)
    area = Gtk.DrawingArea(hexpand=True, vexpand=True)

    def draw_squares(_, context, width, height):
        for x in range(0, width, 60):
            for y in range(0, height, 60):
                context.set_source_rgb(x / width, y / height, (x + y) // 60 % 2)
                context.rectangle(x, y, 60, 60)
                context.fill()

    def draw_moving_line(_, context, width, height):
        context.rectangle(time.monotonic() * 400 % width, height / 2, 40, 10)
        context.fill()

    if "squares" in sys.argv:
        area.set_draw_func(draw_squares)
    if "moving" in sys.argv:
        area.set_draw_func(draw_moving_line)
        area.add_tick_callback(lambda *_: area.queue_draw() or True)
    motion = Gtk.EventControllerMotion()
    motion.connect("enter", lambda _, x, y: write("motion", round(x, 2), round(y, 2)))
    motion.connect("motion", lambda _, x, y: write("motion", round(x, 2), round(y, 2)))
    motion.connect("leave", lambda _: write("leave"))
    window.add_controller(motion)
    menu_area = Gtk.DrawingArea(width_request=1400, height_request=600)
    menu = Gtk.Popover(has_arrow=False, child=menu_area)
    menu.set_parent(area)
    # The menu takes the mouse while it is open, and covers the moves of the checks.
    menu_click = Gtk.GestureClick(button=0)
    menu_click.connect(
        "pressed",
        lambda gesture, _, x, y: write(
            "press", gesture.get_current_button(), round(x, 2), round(y, 2)
        ),
    )
    menu_area.add_controller(menu_click)
    # The menu shows at the end of the frame that draws it, a moment after it maps.
    menu_drawn = False

    def draw_menu(*_):
        nonlocal menu_drawn
        menu_drawn = True

    def menu_frame_painted(_):
        nonlocal menu_drawn
        if menu_drawn:
            menu_drawn = False
            write("menu", True)

    menu_area.set_draw_func(draw_menu)
    menu.connect(
        "realize", lambda _: menu.get_frame_clock().connect("after-paint", menu_frame_painted)
    )
    menu.connect("map", lambda _: menu_area.queue_draw())
    menu.connect("unmap", lambda _: write("menu", False))

    def pressed(gesture, _, x, y):
        button = gesture.get_current_button()
        write("press", button, round(x, 2), round(y, 2))
        if button == 3 and ("squares" in sys.argv or "menu" in sys.argv):
            above_middle = Gdk.Rectangle()
            above_middle.x, above_middle.y = area.get_width() // 2, area.get_height() // 2 - 300
            menu.set_pointing_to(above_middle)
            # An app needs a moment to open its menu.
            GLib.timeout_add(300, menu.popup)

    click = Gtk.GestureClick(button=0)
    click.connect("pressed", pressed)
    click.connect("released", lambda gesture, *_: write("release", gesture.get_current_button()))
    # The events on a button reach the window too, except the presses that the button takes.
    window.add_controller(click)
    scroll = Gtk.EventControllerScroll(flags=Gtk.EventControllerScrollFlags.BOTH_AXES)

    def scrolled(_, horizontal, vertical):
        write("scroll", round(horizontal, 3), round(vertical, 3))
        return True

    scroll.connect("scroll", scrolled)
    window.add_controller(scroll)
    key = Gtk.EventControllerKey(propagation_phase=Gtk.PropagationPhase.CAPTURE)
    text_by_key = {"F2": "one word", "F3": "a line\n", "F4": "long " * 100000 + "\n"}

    def key_pressed(_, value, *__):
        name = Gdk.keyval_name(value)
        write("key", name)
        if name in text_by_key:
            clipboard.set(text_by_key[name])
        return "text" not in sys.argv

    key.connect("key-pressed", key_pressed)
    key.connect("key-released", lambda _, value, *__: write("keyup", Gdk.keyval_name(value)))
    window.add_controller(key)
    page = Gtk.Fixed()
    page.put(area, 0, 0)
    area.set_size_request(1920, 1080)
    for name, x, y in buttons:
        page.put(Gtk.Button(label=name, width_request=160, height_request=60), x, y)
    # The text of dead keys comes from the input method, which needs a text field.
    if "text" in sys.argv:
        entry = Gtk.Text(width_request=400)
        entry.get_buffer().connect(
            "inserted-text",
            lambda _, position, text, count: [write("text", ord(character)) for character in text],
        )
        page.put(entry, 0, 1000)
        entry.grab_focus()
    window.set_child(page)
    if "second-screen" in sys.argv:
        page.remove(area)
        area.set_size_request(-1, -1)
        window.set_child(area)

    clipboard = window.get_clipboard()

    def clipboard_read(_, result):
        try:
            write("clipboard", repr(clipboard.read_text_finish(result)))
        except GLib.Error as error:
            write("clipboard", "error", error.message)

    clipboard.connect("changed", lambda _: clipboard.read_text_async(None, clipboard_read))

    window.present()
    if "second-screen" in sys.argv:
        monitors = window.get_display().get_monitors()
        window.fullscreen_on_monitor(max(monitors, key=lambda monitor: monitor.get_geometry().x))
    else:
        window.fullscreen()
    window.connect("notify::is-active", lambda *_: write("active", window.is_active()))
    surface = window.get_surface()
    for change in "layout", "notify::scale":
        surface.connect(
            change,
            lambda *_: write(
                "window-size", surface.get_width(), surface.get_height(), surface.get_scale()
            ),
        )


app = Gtk.Application(application_id="mousemaster.probe")
app.connect("activate", activate)
app.run([])
