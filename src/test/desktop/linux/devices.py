#!/usr/bin/python3
"""devices.py keyboard-with-mouse | headphones | game-controller | espanso | remapper |
starting-remapper | grab
Makes a device that is a keyboard and a mouse, the remote control of Bluetooth headphones, or a game
controller with arrow keys. Or types with the keyboard of Espanso. Or makes a keyboard, then takes
the next one that the user plugs in or the ones that are there, as kanata does. Or takes our virtual
device. A check tells the device to go on with a file: /tmp/device-go or /tmp/device-end."""
import os
import sys
import time

import evdev
from evdev import ecodes

# A program that makes a keyboard can be a remapper, so we then grab no keyboard for 3 seconds.
seconds_until_grab = 4


def wait_for(signal):
    path = f"/tmp/device-{signal}"
    end_time = time.monotonic() + 30
    while not os.path.exists(path):
        if time.monotonic() > end_time:
            sys.exit(f"no {signal} signal")
        time.sleep(0.05)


def keyboard_with_mouse():
    capabilities = {
        ecodes.EV_KEY: [*range(1, 128), ecodes.BTN_LEFT, ecodes.BTN_RIGHT, ecodes.BTN_MIDDLE],
        ecodes.EV_REL: [ecodes.REL_X, ecodes.REL_Y, ecodes.REL_WHEEL],
    }
    with evdev.UInput(capabilities, "test keyboard with mouse") as device:
        wait_for("go")
        for key in ecodes.KEY_F7, ecodes.BTN_LEFT:
            for pressed in 1, 0:
                device.write(ecodes.EV_KEY, key, pressed)
                device.syn()
                time.sleep(0.05)
        for _ in range(20):
            device.write(ecodes.EV_REL, ecodes.REL_X, 3)
            device.syn()
            time.sleep(0.01)
        wait_for("end")


def headphones():
    keys = [ecodes.KEY_ENTER, ecodes.KEY_UP, ecodes.KEY_DOWN, ecodes.KEY_PLAYPAUSE]
    # Long enough for us to see it.
    with evdev.UInput({ecodes.EV_KEY: keys}, "test headphones (AVRCP)"):
        time.sleep(1)


def game_controller():
    keys = [ecodes.KEY_LEFT, ecodes.KEY_RIGHT, ecodes.KEY_UP, ecodes.KEY_DOWN, ecodes.BTN_A]
    with evdev.UInput({ecodes.EV_KEY: keys}, "test game controller"):
        time.sleep(seconds_until_grab)


def espanso():
    with evdev.UInput({ecodes.EV_KEY: range(1, 128)}, "Espanso virtual device") as device:
        time.sleep(seconds_until_grab)
        for pressed in 1, 0:
            device.write(ecodes.EV_KEY, ecodes.KEY_F7, pressed)
            device.syn()
            time.sleep(0.05)
        wait_for("end")


def starting_remapper():
    # A remapper takes the keyboards a moment after it starts: we leave them to it for 3 seconds.
    with evdev.UInput({ecodes.EV_KEY: range(1, 128)}, "test remapper"):
        time.sleep(2.5)
        for path in evdev.list_devices():
            device = evdev.InputDevice(path)
            if "Keyboard" in device.name:
                device.grab()


def remapper():
    with evdev.UInput({ecodes.EV_KEY: range(1, 128)}, "test remapper"):
        known_paths = evdev.list_devices()
        end_time = time.monotonic() + 15
        while time.monotonic() < end_time:
            for path in evdev.list_devices():
                if path not in known_paths and "QEMU" in evdev.InputDevice(path).name:
                    # A remapper takes a new keyboard a moment after it shows.
                    time.sleep(0.2)
                    evdev.InputDevice(path).grab()
                    return
            time.sleep(0.01)
    sys.exit("no keyboard is plugged in")


def grab():
    for path in evdev.list_devices():
        device = evdev.InputDevice(path)
        if device.name == "mousemaster":
            device.grab()
            wait_for("end")


{
    "keyboard-with-mouse": keyboard_with_mouse,
    "headphones": headphones,
    "game-controller": game_controller,
    "espanso": espanso,
    "remapper": remapper,
    "starting-remapper": starting_remapper,
    "grab": grab,
}[sys.argv[1]]()
