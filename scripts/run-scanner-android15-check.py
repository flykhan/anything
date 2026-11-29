#!/usr/bin/env python3
"""Run the synthetic four-corner scanner check only on the pinned offline guest."""
import argparse
import datetime as dt
from pathlib import Path
import re
import subprocess
import sys

PACKAGE = "com.callcraftstudio.anything.scanner.fresh"
RUNNER = "dev.fastsearch.android.ScannerPerspectiveProbe"
IMAGE = "Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys"
CONFIRMATION = "confirmed-disposable-scanner-guest"


def require(check, message):
    if not check:
        raise ValueError(message)


def run(args):
    require(args.confirm == CONFIRMATION, "explicit disposable scanner guest consent required")
    require(re.fullmatch(r"emulator-[0-9]{4,5}", args.serial), "emulator serial required")
    require(1024 <= args.adb_port <= 65535 and args.adb_port != 5037, "private ADB server required")
    pairs = ((PACKAGE, args.app_sha256), (PACKAGE + ".test", args.test_sha256))
    for _, sha in pairs:
        require(re.fullmatch(r"[0-9a-f]{64}", sha), "normalized expected SHA-256 required")

    def adb(*command, timeout=12):
        result = subprocess.run(
            [args.adb, "-P", str(args.adb_port), "-s", args.serial, *command],
            capture_output=True, text=True, encoding="utf-8", errors="replace", check=True, timeout=timeout,
        )
        return result.stdout.strip()

    def shell(*command, timeout=12):
        return adb("shell", *command, timeout=timeout)

    def focused_windows():
        data = shell("dumpsys", "window", "windows", timeout=18)
        return "\n".join(row.strip() for row in data.splitlines() if "mCurrentFocus=" in row or "mFocusedApp=" in row)

    require(adb("get-state") == "device", "private ADB target unavailable")
    expected = {
        "ro.build.fingerprint": IMAGE, "ro.kernel.qemu": "1", "ro.hardware": "ranchu",
        "ro.build.version.sdk": "35", "sys.boot_completed": "1",
    }
    require(all(shell("getprop", k) == v for k, v in expected.items()), "unexpected Android guest")
    require(shell("settings", "get", "global", "airplane_mode_on") == "1"
            and shell("settings", "get", "global", "wifi_on") == "0", "guest must be offline")
    for package, sha in pairs:
        package_path = shell("pm", "path", package)
        match = re.fullmatch(r"package:(/data/app/[a-zA-Z0-9_~./=+-]+/base\.apk)", package_path)
        require(match is not None, "dedicated installed unsplit app and runner required")
        actual = shell("sha256sum", match.group(1)).split()
        require(bool(actual) and actual[0] == sha, "installed APK hash changed for " + package)

    initial = focused_windows()
    require("mCurrentFocus=" in initial and "Application Not Responding:" not in initial
            and "com.android.documentsui" not in initial, "unexpected modal or stale Files picker; no probe started")
    args.evidence.mkdir(parents=False, exist_ok=False)
    log = args.evidence / "scanner-corners-android15.txt"
    header = "\n".join([dt.datetime.now(dt.timezone.utc).isoformat(), args.serial, IMAGE,
                        *[f"{pkg} SHA256 {sha}" for pkg, sha in pairs], "Initial focus:", initial])+"\n"
    log.write_text(header, encoding="utf-8")
    try:
        output = shell(
            "am", "instrument", "-r", "-w", "-e", "emulatorShared", "true",
            f"{PACKAGE}.test/{RUNNER}", timeout=100,
        )
    except subprocess.TimeoutExpired as exc:
        part = exc.stdout or ""
        output = part.decode("utf-8", errors="replace") if isinstance(part, bytes) else part
        output += "\nTIMEOUT; do not claim a pass. The guest owner must verify next action."
    with log.open("a", encoding="utf-8") as stream:
        stream.write(output+"\n")
        try:
            stream.write("\nFinal focus:\n"+focused_windows()+"\n")
        except (subprocess.SubprocessError, ValueError) as problem:
            stream.write("\nCould not capture final focus: "+type(problem).__name__+"\n")
    print(output)
    require(re.search(r"PASS [0-9]+ synthetic scanner perspective checks", output) is not None
            and "INSTRUMENTATION_CODE: -1" in output, "no completed Android scanner pass; see evidence")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--adb", default="adb")
    for name in ("serial", "confirm", "app-sha256", "test-sha256"):
        cli.add_argument("--"+name, required=True)
    cli.add_argument("--adb-port", required=True, type=int)
    cli.add_argument("--evidence", required=True, type=Path)
    try:
        run(cli.parse_args())
    except (ValueError, OSError, subprocess.SubprocessError) as problem:
        sys.exit(str(problem))
