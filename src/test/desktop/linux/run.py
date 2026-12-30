"""run.py <desktop>... [--only <word>,<word>]
Runs the checks on all the desktops at the same time."""

import argparse
import subprocess
import sys
import time
import traceback
import element_checks
import input_checks
import layout_checks
import window_checks
from desktop import Desktop, Failure, expect

suite_by_configuration = {
    "input.properties": input_checks,
    "layout.properties": layout_checks,
    "window.properties": window_checks,
    "element.properties": element_checks,
}


def run(name, only):
    desktop = Desktop(name)
    failure_count = 0
    check_count = 0
    for configuration, suite in suite_by_configuration.items():
        checks = [
            check
            for check_name, check in vars(suite).items()
            if check_name.startswith("check_")
            and any(word in check_name for word in only.split(","))
            and name in getattr(check, "desktops", [name])
        ]
        if not checks:
            continue
        check_count += len(checks)
        try:
            desktop.start_mousemaster(configuration)
            desktop.open_probe(*getattr(suite, "probe_arguments", []))
        except Exception as error:
            failure_count += 1
            print(f"{name:5} FAIL {configuration}: {error}", flush=True)
            continue
        known_errors = []
        for check in checks:
            start_time = time.monotonic()
            try:
                desktop.center_mouse()
                check(desktop)
                errors = [line for line in desktop.errors() if line not in known_errors]
                expect(not errors, f"the log says {errors[:1]}")
                result = "ok  "
            except Exception as error:
                failure_count += 1
                result = "FAIL"
                # The JVM writes its threads to the log, and ends with its global references.
                dump_count = desktop.log().count("JNI global refs")
                if "signaled" in desktop.ssh("pkill -QUIT -x java && echo signaled", check=False):
                    desktop.wait_until(
                        "the threads are in the log",
                        lambda: desktop.log().count("JNI global refs") > dump_count,
                    )
                desktop.ssh(f"cp /tmp/mousemaster.log /tmp/{check.__name__}.log")
                message = str(error) if isinstance(error, Failure) else traceback.format_exc()
                desktop.tap("esc")
                desktop.tap("esc")
                known_errors = desktop.errors()
            description = check.__name__.removeprefix("check_").replace("_", " ")
            print(
                f"{name:5} {result} {description} ({time.monotonic() - start_time:.1f} s)"
                + (f"\n      {message}" if result == "FAIL" else ""),
                flush=True,
            )
        desktop.stop_programs()
    if not check_count:
        print(f"{name:5} FAIL no check of this desktop has one of the words {only}")
    return failure_count or not check_count


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("desktops", nargs="+")
    parser.add_argument("--only", default="")
    arguments = parser.parse_args()
    if len(arguments.desktops) == 1:
        sys.exit(bool(run(arguments.desktops[0], arguments.only)))
    processes = [
        subprocess.Popen([sys.executable, __file__, name, "--only", arguments.only])
        for name in arguments.desktops
    ]
    sys.exit(any([process.wait() for process in processes]))
