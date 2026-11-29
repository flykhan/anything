#!/usr/bin/env python3
"""Drive only the pinned disposable API 35 guest, or verify already pulled fixture bytes."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
from unicodedata import normalize
import uuid
from xml.etree import ElementTree as ET
from zipfile import ZipFile

from docx import Document

ROOT = Path(__file__).resolve().parents[1]
IMAGE = "Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys"
PACKAGE = "com.callcraftstudio.anything.pdfdocx.fresh"
CONFIRM = "confirmed-disposable-docx-files-guest"
FIXTURE = ROOT / "app/src/androidTest/assets/pdf-word-range/Anything-PDF-Word-Selected-Range.pdf"
FIXTURE_HASH = "2f4909700720b3dd7d3155139e5d98a6b6f918d6660c5635bed5790df0cdab14"
COPY = "Converted PDF - pages 2-3.docx"
DOCX_PARTS = {
    "[Content_Types].xml", "_rels/.rels", "word/document.xml",
    "word/_rels/document.xml.rels", "word/styles.xml",
}
W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
BANGLA = normalize("NFC", "বাবা বাংলা গান গায়।")
ORDER = ["Q356", "Q361", "Q362", "Q363", "Q371", "Q372", "Q373", "Q381", "Q399"]


def require(cond, error):
    if not cond:
        raise ValueError(error)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify(source, docx):
    require(not source.is_symlink() and source.stat().st_size == FIXTURE.stat().st_size
            and digest(source) == FIXTURE_HASH, "source PDF changed")
    require(not docx.is_symlink() and 0 < docx.stat().st_size <= (2 << 20), "bad Word copy size")
    with ZipFile(docx) as zipped:
        entries = zipped.infolist()
        require(len(entries) == len(DOCX_PARTS) and set(zipped.namelist()) == DOCX_PARTS
                and sum(info.file_size for info in entries) <= (4 << 20)
                and zipped.testzip() is None, "unexpected or invalid DOCX package")
        body = ET.fromstring(zipped.read("word/document.xml")).find(W + "body")
    require(body is not None, "no Word document body")
    pages = [""]
    for paragraph in body.findall(W + "p"):
        pages[-1] += "\n"
        for child in paragraph.iter():
            if child.tag == W + "br" and child.get(W + "type") == "page":
                pages.append("")
            elif child.tag == W + "t":
                pages[-1] += child.text or ""
    require(len(pages) == 2, "expected exactly one Word page break")
    require(re.findall(r"Q[0-9]{3}", pages[0]) == ["Q248"],
            "first output page must be source page 2 only")
    require(re.findall(r"Q[0-9]{3}", pages[1]) == ORDER,
            "second output page must be source page 3 only, in the corrected order")
    require("The book is on the table." in pages[0] and BANGLA in normalize("NFC", pages[0]),
            "English or Bangla changed during export")
    doc = Document(docx)
    combined = "\n".join(p.text for p in doc.paragraphs)
    require("Q179" not in combined and "Q487" not in combined, "excluded source page leaked")
    correct = [p for p in doc.paragraphs if p.text == "CORRECTION Q399"]
    require(len(correct) == 1, "latest correction not in an editable paragraph")
    before = digest(docx)
    correct[0].add_run(" [independent reader edit]")
    with tempfile.TemporaryDirectory() as tmp:
        revised = Path(tmp) / "Edit.docx"
        doc.save(revised)
        reopened = Document(revised)
        require(any(p.text == "CORRECTION Q399 [independent reader edit]" for p in reopened.paragraphs),
                "independent editor could not round-trip the paragraph")
    require(digest(docx) == before and digest(source) == FIXTURE_HASH,
            "readback must not change the source or Android copy")
    print("PASS independent DOCX readback: pages 2–3 only, one page break, English and Bangla, "
          "corrected column order, editable paragraph and unchanged source")


def run_device(serial, destination, confirmation, app_sha256, test_sha256, private_port):
    require(confirmation == CONFIRM and re.fullmatch(r"emulator-[0-9]{4,5}", serial),
            "explicit confirmation required for the pinned disposable emulator")
    require(private_port is not None and 1024 <= private_port <= 65535 and private_port != 5037,
            "dedicated private ADB server required")
    require(FIXTURE.read_bytes().startswith(b"%PDF-") and digest(FIXTURE) == FIXTURE_HASH,
            "local synthetic PDF fixture differs from expected")
    def adb(*args, timeout=18):
        result = subprocess.run(["adb", "-P", str(private_port), "-s", serial, *args], capture_output=True,
                                encoding="utf-8", errors="replace", check=True, timeout=timeout)
        return result.stdout
    require(adb("get-state").strip() == "device" and adb("shell", "getprop", "ro.build.fingerprint").strip() == IMAGE
            and adb("shell", "getprop", "ro.kernel.qemu").strip() == "1"
            and adb("shell", "getprop", "ro.hardware").strip() == "ranchu"
            and adb("shell", "settings", "get", "global", "airplane_mode_on").strip() == "1"
            and adb("shell", "settings", "get", "global", "wifi_on").strip() == "0",
            "not the expected offline AOSP Android 15 ranchu guest")
    for package, expected in ((PACKAGE, app_sha256), (PACKAGE + ".test", test_sha256)):
        require(expected is not None and re.fullmatch(r"[0-9a-fA-F]{64}", expected),
                "supply the SHA-256 for each exact built APK")
        apk = adb("shell", "pm", "path", package).strip()
        match = re.fullmatch(r"package:(/data/app/[a-zA-Z0-9_~./=+-]+/base\.apk)", apk)
        require(match is not None, "install the dedicated unsplit package first")
        sha = adb("shell", "sha256sum", match.group(1)).split()
        require(sha and sha[0] == expected.lower(), "installed APK hash differs from expected " + package)
    windows = adb("shell", "dumpsys", "window", "windows")
    focus = [line for line in windows.splitlines() if "mCurrentFocus=" in line]
    require(bool(focus) and not any("Application Not Responding:" in line or "com.android.documentsui" in line for line in focus),
            "unexpected focused modal or stale Files picker; no fixture was staged")
    require(not destination.exists(), "choose a new evidence directory")
    destination.mkdir()
    folder = "anything-docx-qa-" + uuid.uuid4().hex
    remote = "/storage/emulated/0/" + folder
    adb("shell", "mkdir", remote)
    input_name = "sample-" + folder[-8:] + ".pdf"
    staged = remote + "/" + input_name
    adb("push", str(FIXTURE), staged)
    sha = adb("shell", "sha256sum", staged).split()
    require(sha and sha[0] == FIXTURE_HASH, "pinned PDF bytes not found in the exact guest nonce folder")
    require(adb("shell", "ls", "-1", remote).splitlines() == [input_name], "unexpected guest nonce folder contents")
    (destination / "staged-input.json").write_text(json.dumps({"folder": folder, "name": input_name,
         "sha256": sha[0], "open_request_type": "application/pdf", "route": "device storage / exact nonce directory"}, indent=2), encoding="utf-8")
    log = adb("shell", "am", "instrument", "-w", "-r",
              "-e", "allowPdfWordRangeFiles", CONFIRM, "-e", "syntheticDownloadsFolder", folder,
              PACKAGE + ".test/dev.fastsearch.android.PdfWordRangeFilesProbe", timeout=260)
    (destination / "instrumentation.txt").write_text(log, encoding="utf-8")
    print(log)
    require(re.search(r"PASS [0-9]+ stock DOCX Files assertions\. RAW_ORDER=(Q\d{3},){6}Q\d{3}", log)
            and "INSTRUMENTATION_CODE: -1" in log, "Android acceptance failed; see instrumentation.txt")
    entries = adb("shell", "ls", "-1", remote).splitlines()
    require(sorted(entries) == sorted([input_name, COPY]), "unexpected artifacts in synthetic directory")
    adb("pull", remote + "/" + input_name, str(destination / FIXTURE.name))
    adb("pull", remote + "/" + COPY, str(destination / COPY))
    verify(destination / FIXTURE.name, destination / COPY)
    print("Pulled PDF SHA-256:", digest(destination / FIXTURE.name))
    print("Pulled DOCX SHA-256:", digest(destination / COPY))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--serial")
    mode.add_argument("--verify-only", nargs=2, metavar=("SOURCE_PDF", "WORD_COPY"), type=Path)
    parser.add_argument("--evidence", type=Path)
    parser.add_argument("--confirm")
    parser.add_argument("--adb-port", type=int)
    parser.add_argument("--app-sha256")
    parser.add_argument("--test-sha256")
    args = parser.parse_args()
    if args.verify_only:
        if args.evidence or args.confirm or args.app_sha256 or args.test_sha256 or args.adb_port is not None:
            parser.error("--verify-only does not control a device")
        verify(*args.verify_only)
    elif args.evidence:
        run_device(args.serial, args.evidence, args.confirm, args.app_sha256, args.test_sha256, args.adb_port)
    else:
        parser.error("--serial requires --evidence")
