#!/usr/bin/env python3
"""Drive only the pinned disposable AOSP guest; independently reopen the actual saved XLSX."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import shlex
import uuid
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
FINGERPRINT = "Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys"
PACKAGE = "com.callcraftstudio.anything.pdfxlsx.fresh"
CONFIRM = "confirmed-disposable-xlsx-files-guest"
FOLDER = re.compile(r"anything-xlsx-qa-[0-9a-f]{32}")
XLSX_PARTS = {
    "[Content_Types].xml", "_rels/.rels", "xl/workbook.xml",
    "xl/_rels/workbook.xml.rels", "xl/worksheets/sheet1.xml",
}


def require(cond, message):
    if not cond:
        raise ValueError(message)


def sentinel(folder):
    return ("Synthetic Anything PDF workbook collision sentinel " + folder + "\n").encode("ascii")


def names(folder):
    require(FOLDER.fullmatch(folder), "expected a probe-created synthetic Downloads folder")
    stem = folder + " - page 2"
    return stem + ".xlsx", {stem + "(1).xlsx", stem + " (1).xlsx"}


def parse_entries(entries, folder):
    occupied, copies = names(folder)
    require(len(entries) == 2 and entries.count(occupied) == 1, "expected only the original and one saved copy")
    matches = copies.intersection(entries)
    require(len(matches) == 1, "system picker did not produce a collision-safe numbered copy")
    return occupied, matches.pop()


def verify(directory):
    folder = directory.name
    occupied, copy = parse_entries([item.name for item in directory.iterdir() if item.name != "instrumentation.txt"], folder)
    original = directory / occupied
    require(not original.is_symlink() and original.stat().st_size == len(sentinel(folder)),
            "same-name destination size changed")
    require(original.read_bytes() == sentinel(folder), "same-name destination bytes changed")
    workbook = directory / copy
    require(not workbook.is_symlink() and 0 < workbook.stat().st_size <= (1 << 20),
            "saved workbook is missing or outside the expected size")
    with ZipFile(workbook) as zipped:
        files = zipped.infolist()
        require(len(files) == len(XLSX_PARTS) and {info.filename for info in files} == XLSX_PARTS
                and sum(info.file_size for info in files) <= (2 << 20),
                "unexpected XLSX package entries")
        require(zipped.testzip() is None, "XLSX package failed CRC validation")
    expected = json.loads((ROOT / "app/src/androidTest/assets/pdf-workbook/expected.json").read_text(encoding="utf-8"))
    import openpyxl
    wb = openpyxl.load_workbook(workbook)
    try:
        require(wb.sheetnames == ["PDF table"], "expected only the intended sheet")
        sheet = wb["PDF table"]
        require((sheet.max_row, sheet.max_column) == (4, 3), "unexpected cell range")
        require([[cell.value for cell in row] for row in sheet] == expected["ruled_table_cell_text"],
                "exported workbook cells differ from original PDF page 2")
        require(all(cell.data_type == "s" and cell.hyperlink is None for row in sheet for cell in row),
                "source strings must not become formulas or hyperlinks")
        require(sheet["A2"].value == "0012" and sheet["B3"].value == "=1+2"
                and sheet["C3"].value == "−12.50", "important exact string cases are missing")
    finally:
        wb.close()
    print("PASS pulled Save Copy XLSX: 12 exact editable string cells, no formulas, original unchanged")
    print(f"XLSX SHA-256 {hashlib.sha256(workbook.read_bytes()).hexdigest()}: {workbook}")


def device(serial, destination, confirmation, app_sha, test_sha, port):
    require(confirmation == CONFIRM, "pass the explicit disposable-guest confirmation; never use a regular device")
    require(serial == "emulator-5564" and port == 5043, "choose the pinned disposable adb emulator and private port")

    def adb(*args, timeout=18):
        return subprocess.run(["adb", "-P", str(port), "-s", serial, *args], text=True, capture_output=True,
                              encoding="utf-8", errors="replace", check=True, timeout=timeout).stdout

    require(adb("get-state").strip() == "device"
            and adb("shell", "getprop", "ro.build.fingerprint").strip() == FINGERPRINT
            and adb("shell", "getprop", "ro.hardware").strip() == "ranchu"
            and adb("shell", "getprop", "ro.kernel.qemu").strip() == "1"
            and adb("shell", "settings", "get", "global", "airplane_mode_on").strip() == "1"
            and adb("shell", "settings", "get", "global", "wifi_on").strip() == "0",
            "guest must match the pinned offline Android 15 AOSP test image")
    for package, expected in ((PACKAGE, app_sha), (PACKAGE + ".test", test_sha)):
        require(expected and re.fullmatch(r"[a-f0-9]{64}", expected), "exact APK hashes required")
        apk = re.fullmatch(r"package:(/data/app/[a-zA-Z0-9_~./=+-]+/base\.apk)",
                           adb("shell", "pm", "path", package).strip())
        require(apk and adb("shell", "sha256sum", apk.group(1)).split()[0] == expected,
                "APK bytes on guest do not match exact manifest")
    require(not destination.exists(), "use a new local evidence directory")
    destination.mkdir()
    folder = "anything-xlsx-qa-" + uuid.uuid4().hex
    evidence = destination / folder
    evidence.mkdir()
    print(f"Saving synthetic evidence only in {evidence}", flush=True)
    remote_dir = "/storage/emulated/0/" + folder
    # mkdir (not -p) must fail if the synthetic directory somehow exists.
    adb("shell", "mkdir", remote_dir)
    occupied, _ = names(folder)
    original = evidence / occupied
    original.write_bytes(sentinel(folder))
    adb("push", str(original), remote_dir + "/" + occupied)
    sha = hashlib.sha256(original.read_bytes()).hexdigest()
    require(adb("shell", "sha256sum", shlex.quote(remote_dir + "/" + occupied)).split()[0] == sha
            and adb("shell", "ls", "-1", remote_dir).splitlines() == [occupied],
            "nonce folder's staged original bytes not confirmed")
    print("Confirmed single staged same-name XLSX sentinel on the guest, SHA-256:", sha, flush=True)
    log = adb("shell", "am", "instrument", "-w", "-r",
              "-e", "allowWorkbookSaveCopy", CONFIRM, "-e", "syntheticDownloadsFolder", folder,
              PACKAGE + ".test/dev.fastsearch.android.PdfWorkbookSaveCopyProbe", timeout=240)
    (evidence / "instrumentation.txt").write_text(log, encoding="utf-8")
    print(log)
    require(re.search(r"PASS [0-9]+ stock Files assertions", log) and "INSTRUMENTATION_CODE: -1" in log,
            "stock Files did not produce the expected app success; inspect instrumentation.txt")
    entries = adb("shell", "ls", "-1", remote_dir).splitlines()
    original_name, copy = parse_entries(entries, folder)
    # Pull both files explicitly. Never trust a host-side sentinel as proof of guest integrity.
    adb("pull", remote_dir + "/" + original_name, str(evidence / original_name))
    adb("pull", remote_dir + "/" + copy, str(evidence / copy))
    verify(evidence)



if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    choice = parser.add_mutually_exclusive_group(required=True)
    choice.add_argument("--serial")
    choice.add_argument("--verify-only", metavar="EVIDENCE_SUBDIRECTORY", type=Path)
    parser.add_argument("--evidence", type=Path, help="new local evidence directory for --serial")
    parser.add_argument("--confirm", help="explicit opt-in on the pinned disposable guest")
    parser.add_argument("--app-sha256")
    parser.add_argument("--test-sha256")
    parser.add_argument("--adb-port", type=int)
    args = parser.parse_args()
    if args.verify_only:
        if args.evidence or args.confirm:
            parser.error("--verify-only does not control a device")
        verify(args.verify_only)
    else:
        if not args.evidence:
            parser.error("--serial requires --evidence")
        device(args.serial, args.evidence, args.confirm, args.app_sha256, args.test_sha256, args.adb_port)
