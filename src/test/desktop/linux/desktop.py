"""One virtual machine, with a window that writes down what an app receives."""

import os
import re
import shlex
import subprocess
import sys
import time

here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(here, "vm"))
from machine import Machine


# The desktops whose screens wlr-randr changes.
wlr_randr_desktops = ("labwc", "river", "wayfire", "mango", "umbriel", "budgie")
# Sway and the compositors made from it, with the program that sends them commands.
sway_message_program_by_desktop = {"sway": "swaymsg", "swayfx": "swaymsg", "scroll": "scrollmsg"}


class Failure(Exception):
    pass


class Desktop(Machine):

    def __init__(self, name):
        super().__init__(name)
        self.copy(*[os.path.join(here, file) for file in ("probe.py", "start.sh", "devices.py")])

    def start_mousemaster(self, configuration, environment_variables=""):
        self.copy(os.path.join(here, configuration))
        self.ssh(
            f"{environment_variables} bash /tmp/start.sh mousemaster "
            f"/tmp/{os.path.basename(configuration)}"
        )
        for _ in range(100):
            log = self.log()
            if "Grabbed the keyboard" in log:
                return
            if " ERROR " in log:
                break
            time.sleep(0.1)
        raise Failure("mousemaster does not start:\n" + log[-2500:])

    def run_in_session(self, command):
        self.ssh(f"bash /tmp/start.sh session {shlex.quote(command)}")

    def stop_programs(self):
        self.ssh("bash /tmp/start.sh stop")

    def log(self):
        return self.ssh("cat /tmp/mousemaster.log")

    def errors(self):
        words = [" ERROR ", "Exception", "fatal error", "Fatal error", "Segfault"]
        return [line for line in self.log().splitlines() if any(word in line for word in words)]

    def open_probe(self, *arguments):
        if self.name == "gnome":
            # GNOME starts in its overview, which takes the keys.
            self.run_in_session(
                "busctl --user set-property org.gnome.Shell /org/gnome/Shell org.gnome.Shell "
                "OverviewActive b false"
            )
        self.ssh(f"bash /tmp/start.sh probe {' '.join(arguments)}")
        self.wait_until(
            "the probe window is active", lambda: self.events("active")[-1:] == [["True"]], 10
        )

    def events(self, kind, since=0.0):
        lines = [line.split() for line in self.ssh("cat /tmp/probe.log").splitlines()]
        return [line[2:] for line in lines if line[1] == kind and float(line[0]) >= since]

    def now(self):
        return float(self.ssh("python3 -c 'import time; print(time.monotonic())'"))

    def moves(self):
        return [
            (int(x), int(y))
            for x, y in re.findall(r"Moving mouse to \((-?\d+), (-?\d+)\)", self.log())
        ]

    def wait_until(self, what, condition, timeout=5):
        end = time.monotonic() + timeout
        while not condition():
            if time.monotonic() > end:
                raise Failure(f"not reached in {timeout} s: {what}")
            time.sleep(0.05)

    def take_screenshot(self, head=0):
        if self.name != "wayfire":
            return super().take_screenshot(head)
        # The copy of the screen that QEMU keeps does not follow every frame of Wayfire.
        result = subprocess.run(
            self.ssh_command(f"bash /tmp/start.sh session 'grim -o Virtual-{head + 1} -t ppm -'"),
            capture_output=True,
            check=True,
            timeout=60,
        )
        _, size, _, pixels = result.stdout.split(b"\n", 3)
        return int(size.split()[0]), pixels

    def take_still_screenshot(self, head=0):
        """Waits until two screenshots in a row are equal. A window fades in when it opens."""
        end = time.monotonic() + 10
        width, pixels = self.take_screenshot(head)
        while time.monotonic() < end:
            time.sleep(0.2)
            _, later = self.take_screenshot(head)
            if later == pixels:
                return width, pixels
            pixels = later
        raise Failure("the screen does not stop changing")

    def wait_for_screenshot(self, what, expected, head=0, timeout=5):
        """The pixels of the screen, once it is still and expected."""
        pixels = []

        def still_and_expected():
            pixels[:] = [self.take_still_screenshot(head)[1]]
            return expected(pixels[0])

        self.wait_until(what, still_and_expected, timeout)
        return pixels[0]

    def move_physical_mouse(self, x_distance, y_distance):
        self.qmp(
            "input-send-event",
            events=[
                {"type": "rel", "data": {"axis": "x", "value": x_distance}},
                {"type": "rel", "data": {"axis": "y", "value": y_distance}},
            ],
        )

    def set_second_screen_size(self, width, height):
        subprocess.run(
            [
                "bash",
                os.path.join(here, "vm", "vm.sh"),
                "second-screen",
                self.name,
                str(width),
                str(height),
            ],
            check=True,
            stdout=subprocess.DEVNULL,
        )

    def center_mouse(self):
        # Most desktops double the distance of a fast move, and the labwc of Budgie does not: each
        # move measures the factor for the next one.
        x, y = self.move_physical_mouse_and_locate(0, 0)
        factor = 2
        for _ in range(5):
            if abs(x - 960) < 50 and abs(y - 540) < 50:
                return
            move = (round((960 - x) / factor), round((540 - y) / factor))
            new_x, new_y = self.move_physical_mouse_and_locate(*move)
            if move[0] and (new_x - x) / move[0] > 0:
                factor = (new_x - x) / move[0]
            x, y = new_x, new_y
        raise Failure("the mouse does not reach the middle of the screen")

    def move_physical_mouse_and_locate(self, x_distance, y_distance):
        """The position in the probe where the move ends. The emulated mouse sends a long move as
        many short moves, and it merges the next events into them, but not a press: a press of
        the side button comes after them all, and the probe tells where it is. Hyprland gives a
        click to no window until the mouse moves after a menu, so the mouse always moves: one
        point back, then the distance and one point."""
        press_count = len(self.side_button_presses())
        self.move_physical_mouse(-1, -1)
        self.move_physical_mouse(x_distance + 1, y_distance + 1)
        for down in True, False:
            self.qmp(
                "input-send-event",
                events=[{"type": "btn", "data": {"down": down, "button": "side"}}],
            )
        self.wait_until(
            "the probe gets the press of the side button",
            lambda: len(self.side_button_presses()) > press_count,
        )
        _, x, y = self.side_button_presses()[-1]
        return float(x), float(y)

    def side_button_presses(self):
        # The side button is button 8 for GTK, and another one on niri in cage.
        return [press for press in self.events("press") if press[0] not in ("1", "2", "3")]

    def screen_lines(self):
        """The lines of the log that tell the screens of our windows. On GNOME, the window system
        of X11 also tells its own."""
        window_system = "X11WindowSystem" if self.name == "x11" else "WaylandWindowSystem"
        return re.findall(rf"{window_system}\s+Screens \[(.*)\]\n", self.log())

    def screens(self):
        """The screens of our windows: x, y, width and height in pixels, and scale."""
        lines = self.screen_lines()
        return [
            (int(x), int(y), int(width), int(height), float(scale))
            for x, y, width, height, scale in re.findall(
                r"x=(-?\d+), y=(-?\d+), width=(\d+), height=(\d+)\], dpi=\d+, scale=([\d.]+)",
                lines[-1] if lines else "",
            )
        ]

    def tap_and_wait_for_hints(self, key):
        """Taps the key of a scan or of UI hints. Returns the number of elements that the hints
        show, once they show them. The first scan loads the models."""
        count = len(self.hint_element_counts())
        self.tap(key)
        self.wait_until("the hints show", lambda: len(self.hint_element_counts()) > count, 10)
        return self.hint_element_counts()[-1]

    def hint_element_counts(self):
        return [int(count) for count in re.findall(r"Hints of (\d+) UI elements", self.log())]

    def start_device(self, name):
        """Runs devices.py, which waits for the files of its signals."""
        self.ssh("python3 -c 'import os; [os.remove(p) for p in (\"/tmp/device-go\", "
                 "\"/tmp/device-end\") if os.path.exists(p)]'")
        self.ssh(f"nohup python3 /tmp/devices.py {name} > /tmp/device.log 2>&1 &")

    def signal_device(self, signal):
        self.ssh(f"touch /tmp/device-{signal}")

    def select_hint(self, label):
        move_count = len(self.moves())
        self.tap(label)
        self.wait_until(
            f"the label {label} moves the mouse", lambda: len(self.moves()) > move_count
        )
        self.tap("esc")
        moves = self.moves()
        expect(
            len(moves) == move_count + 1,
            f"the label {label} moved the mouse {len(moves) - move_count} times",
        )
        return moves[-1]

    def tap_and_receive_key(self, key):
        since = self.now()
        self.tap(key)
        self.wait_until("the app gets a key", lambda: self.events("key", since))
        return self.events("key", since)[0][0]

    def hold(self, key, duration):
        self.send_key(key, True)
        time.sleep(duration)
        self.send_key(key, False)


def expect(condition, message):
    if not condition:
        raise Failure(message)
