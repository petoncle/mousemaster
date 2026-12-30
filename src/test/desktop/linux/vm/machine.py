"""Drives one virtual machine: commands over ssh, key presses on its USB keyboard through QEMU."""

import json
import os
import socket
import subprocess
import sys
import time

here = os.path.dirname(os.path.abspath(__file__))
vm_directory = os.path.expanduser("~/linux-vm") if sys.platform == "darwin" else "/vm"


class Machine:

    def __init__(self, name):
        self.name = name
        self.socket = socket.socket(socket.AF_UNIX)
        # QEMU answers one client at a time.
        self.socket.settimeout(20)
        self.socket.connect(f"{vm_directory}/run/{name}.qmp")
        self.lines = self.socket.makefile()
        self.lines.readline()
        self.qmp("qmp_capabilities")

    def qmp(self, command, **arguments):
        self.socket.sendall(
            json.dumps({"execute": command, "arguments": arguments}).encode() + b"\n"
        )
        while True:
            answer = json.loads(self.lines.readline())
            if "error" in answer:
                raise RuntimeError(f"{command}: {answer['error']['desc']}")
            if "return" in answer:
                return answer["return"]

    def ssh_command(self, command):
        return ["bash", os.path.join(here, "vm.sh"), "ssh", self.name, command]

    def ssh(self, command, check=True):
        result = subprocess.run(
            self.ssh_command(
                "export XDG_RUNTIME_DIR=/run/user/1000 "
                "DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/1000/bus; " + command
            ),
            capture_output=True,
            text=True,
            timeout=60,
        )
        if check and result.returncode:
            raise RuntimeError(
                f"{self.name}: {command[:120]}\n{result.stdout[-1500:]}{result.stderr[-1500:]}"
            )
        return result.stdout

    def copy(self, *files):
        for file in files:
            with open(file, "rb") as content:
                subprocess.run(
                    self.ssh_command(f"cat > /tmp/{os.path.basename(file)}"),
                    stdin=content,
                    check=True,
                    timeout=60,
                )

    def send_key(self, key, press):
        self.qmp(
            "input-send-event",
            events=[
                {"type": "key", "data": {"down": press, "key": {"type": "qcode", "data": key}}}
            ],
        )

    def tap(self, *keys):
        for key in keys:
            self.send_key(key, True)
            time.sleep(0.03)
        for key in reversed(keys):
            self.send_key(key, False)
            time.sleep(0.03)

    def take_screenshot(self, head=0):
        file = f"{vm_directory}/run/{self.name}.ppm"
        self.qmp("screendump", filename=file, device="gpu0", head=head)
        with open(file, "rb") as content:
            _, size, _, pixels = content.read().split(b"\n", 3)
        return int(size.split()[0]), pixels


if __name__ == "__main__":
    request = json.loads(sys.argv[2])
    print(json.dumps(Machine(sys.argv[1]).qmp(request["execute"], **request.get("arguments", {}))))
