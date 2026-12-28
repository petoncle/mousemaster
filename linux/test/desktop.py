"""One virtual machine, with a window that writes down what an app receives."""

import os
import re
import shlex
import subprocess
import sys
import time

here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(here, "..", "vm"))
from machine import Machine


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

    def take_still_screenshot(self):
        """Waits until two screenshots in a row are equal. A window fades in when it opens."""
        end = time.monotonic() + 10
        width, pixels = self.take_screenshot()
        while time.monotonic() < end:
            time.sleep(0.2)
            _, later = self.take_screenshot()
            if later == pixels:
                return width, pixels
            pixels = later
        raise Failure("the screen does not stop changing")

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
                os.path.join(here, "..", "vm", "vm.sh"),
                "second-screen",
                self.name,
                str(width),
                str(height),
            ],
            check=True,
            stdout=subprocess.DEVNULL,
        )

    def center_mouse(self):
        for _ in range(5):
            since = self.now()
            # The desktops double the distance of a fast move, so the second move ends in the
            # middle. The emulated mouse sends a long move as many short moves, which takes a
            # moment.
            for move in (1000, 1000), (-480, -270):
                self.move_physical_mouse(*move)
                time.sleep(0.1)
            positions = self.events("motion", since)
            if (
                positions
                and abs(float(positions[-1][0]) - 960) < 50
                and abs(float(positions[-1][1]) - 540) < 50
            ):
                return
        raise Failure("the mouse does not reach the middle of the screen")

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
