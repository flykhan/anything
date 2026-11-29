#!/usr/bin/env python3
"""Generate the DEX compatibility fixture; it is never installed or executed."""
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

fixture = Path(__file__).resolve().parent
asset = fixture.parents[1] / "assets" / "dex-compat" / "large-literal.apk"
tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "36.0.0"
platform = Path(os.environ["ANDROID_HOME"]) / "platforms" / "android-36" / "android.jar"
javac = Path(os.environ["JAVA_HOME"]) / "bin" / "javac"
with tempfile.TemporaryDirectory() as d:
    root = Path(d)
    source = root / "LongLiterals.java"
    source.write_text(
        'package dev.anything.fixture.dexcompat;\n'
        'public final class LongLiterals {\n'
        '  public static String literal() { return "' + r"\n" * 50_000 + r'\u00e9\0' + '"; }\n'
        '}\n'
        'final class Normal { public static int answer() { return 42; } }\n',
        encoding="ascii",
    )
    subprocess.run([javac, "--release", "8", "-d", root, source], check=True)
    classes = sorted(root.rglob("*.class"))
    subprocess.run([tools / "d8", "--min-api", "26", "--output", root, *classes], check=True)
    linked = root / "manifest.apk"
    subprocess.run([tools / "aapt2", "link", "-I", platform, "--manifest",
                    fixture / "AndroidManifest.xml", "-o", linked], check=True)
    asset.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(linked) as binary, zipfile.ZipFile(asset, "w", zipfile.ZIP_DEFLATED) as out:
        for member, data in (("AndroidManifest.xml", binary.read("AndroidManifest.xml")),
                             ("classes.dex", (root / "classes.dex").read_bytes())):
            out.writestr(zipfile.ZipInfo(member), data, compress_type=zipfile.ZIP_DEFLATED)
