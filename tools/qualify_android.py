"""Run Android qualification with synthetic data on an emulator or dedicated test install."""

import argparse
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "app.personalsupervisor"
COMPONENT = PACKAGE + "/.platform.MainActivity"


def qualify(serial, t0, app, tests, installed_physical):
    def adb(*args):
        return subprocess.check_output(
            ["adb", "-s", serial, *args], text=True, encoding="utf-8", timeout=120
        ).strip()

    def shell(*args):
        return adb("shell", *args)

    def launch():
        result = shell("am", "start", "-W", "-n", COMPONENT)
        assert "Status: ok" in result, result
        return result

    def bounds(node):
        return list(map(int, re.findall(r"\d+", node.attrib["bounds"])))

    def tree():
        for _ in range(4):
            path = "/data/local/tmp/supervisor-qualification.xml"
            if "dumped" in shell("uiautomator", "dump", path):
                root = ET.fromstring(shell("cat", path))
                wait = next((node for node in root.iter("node")
                             if node.get("text") == "Wait" and node.get("package") == "android"), None)
                if wait is None or installed_physical:
                    return root
                print("Emulator System UI watchdog dialog dismissed", flush=True)
                press(wait)
            time.sleep(1)
        raise AssertionError("Could not read emulator UI")

    def labels():
        return [node.get("text") for node in tree().iter("node") if node.get("text")]

    def expect(*values):
        visible = labels()
        assert all(value in visible for value in values), (values, visible)

    def press(node):
        left, top, right, bottom = bounds(node)
        shell("input", "tap", str((left + right) // 2), str((top + bottom) // 2))

    def tap(label, last=False, repeat=False):
        for _ in range(4):
            root = tree()
            matches = [
                node for node in root.iter("node")
                if label in (node.get("text"), node.get("content-desc"))
            ]
            if matches:
                node = matches[-1 if last else 0]
                if repeat:
                    left, top, right, bottom = bounds(node)
                    action = f"input tap {(left + right) // 2} {(top + bottom) // 2}"
                    shell(f"{action}; {action}; {action}")
                else:
                    press(node)
                return
            _, _, width, height = bounds(root.find("node"))
            shell("input", "swipe", str(width // 2), str(height * 4 // 5),
                  str(width // 2), str(height // 4), "350")
        raise AssertionError((label, labels()))

    def enter(value):
        shell("input", "text", value.replace(" ", "%s"))
        shell("input", "keyevent", "KEYCODE_BACK")

    if installed_physical:
        assert not serial.startswith("emulator-")
        assert "mIsShowing=false" in shell("dumpsys", "window", "policy")
        assert "Active default network: none" in shell("dumpsys", "connectivity")
        print("Physical API", shell("getprop", "ro.build.version.sdk"), flush=True)
    else:
        assert all((t0, app, tests)), "Supply the T0, app and test APKs"
        assert serial.startswith("emulator-") and shell("getprop", "ro.kernel.qemu") == "1"
        print("API", shell("getprop", "ro.build.version.sdk"), flush=True)
        shell("input", "keyevent", "KEYCODE_WAKEUP")
        shell("wm", "dismiss-keyguard")
        shell("cmd", "connectivity", "airplane-mode", "enable")
        shell("svc", "wifi", "disable")
        for _ in range(10):
            if "Active default network: none" in shell("dumpsys", "connectivity"):
                break
            time.sleep(1)
        else:
            raise AssertionError("Emulator still has an active network")
        shell("wm", "size", "1440x1100")
        shell("wm", "density", "200")
        assert "Success" in adb("install", "-r", t0)
        launch()
        expect("Dashboard ready")
        assert "Success" in adb("install", "-r", app)
        assert "Success" in adb("install", "-r", tests)
        results = shell("am", "instrument", "-w",
                        PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner")
        print(results, flush=True)
        assert "OK (5 tests)" in results, results
        print(shell("logcat", "-d", "-s", "SupervisorQualification:I"), flush=True)

    starts = []
    for _ in range(3):
        shell("am", "force-stop", PACKAGE)
        result = launch()
        starts.append(int(re.search(r"TotalTime:\s*(\d+)", result)[1]))
    expect("No tasks yet. Create a task to get started.")
    memory = shell("dumpsys", "meminfo", PACKAGE)
    print("Cold starts ms", starts, flush=True)
    print("\n".join(line.strip() for line in memory.splitlines()
                    if "TOTAL PSS:" in line or "TOTAL RSS:" in line), flush=True)

    tap("New task")
    tap("Title (required)")
    enter("Fictional practice")
    tap("Importance")
    tap("Estimated minutes")
    enter("0")
    tap("Save task", repeat=True)
    expect("Fictional practice", "Pending tasks: 1", "Estimate: 0 min", "Importance: 5/10")
    shell("am", "force-stop", PACKAGE)
    launch()
    expect("Fictional practice", "Pending tasks: 1")
    print("T0 upgrade, offline cold startup, rapid Save and force-stop persistence passed", flush=True)

    tap("Edit")
    tap("Title (required)")
    shell("input", "keyevent", "KEYCODE_MOVE_END")
    enter(" revised")
    tap("Choose deadline")
    tap("OK")
    tap("OK")
    tap("Save task")
    deadline = next(label for label in labels() if label.startswith("Deadline: "))
    revised_title = next(label for label in labels() if "revised" in label and " · " not in label)
    expect(revised_title)
    current = "Pending"
    for status in ("In progress", "Deferred", "Completed", "Cancelled", "Pending"):
        tap(current, last=True)
        tap(status, last=True)
        expect(status, deadline)
        if status == "Completed":
            expect("Completed today: 1")
        current = status
    tap("All statuses")
    tap("Cancelled")
    expect("No tasks match this status.")
    tap("Cancelled")
    tap("All statuses")
    tap("Sort by deadline")
    tap("importance")
    expect("Sort by importance", revised_title)
    tap("Delete")
    tap("Keep task")
    expect(revised_title)
    tap("Delete")
    tap("Delete task")
    expect("No tasks yet. Create a task to get started.")
    print("Edit, deadline, all status values, filter, sort and confirmed deletion passed", flush=True)

    tap("New task")
    tap("Title (required)")
    enter("Fictional draft")
    if not installed_physical:
        shell("wm", "size", "960x1500")
        time.sleep(2)
    expect("Fictional draft")
    tap("Estimated minutes")
    enter("2147483648")
    tap("Save task")
    expect("Enter a whole number of minutes.")
    shell("input", "keyevent", "KEYCODE_BACK")
    expect("Dashboard", "No tasks yet. Create a task to get started.")
    if not installed_physical:
        print("Draft survived display configuration change.", flush=True)
    print("Overflow validation and Back passed.", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    for argument in ("t0", "app", "tests"):
        parser.add_argument(argument, nargs="?")
    parser.add_argument("--installed-physical", action="store_true",
                        help="Exercise a dedicated, unlocked physical install already offline")
    qualify(**vars(parser.parse_args()))
