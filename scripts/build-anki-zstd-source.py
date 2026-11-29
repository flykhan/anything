#!/usr/bin/env python3
"""Build the pinned unmodified upstream decoder for the project's Android SDK, without overriding AAR metadata."""
import argparse
import hashlib
import os
from pathlib import Path
import platform
import shutil
import subprocess
import tarfile
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

VERSION = "1.6.0-1"
SOURCE_SHA = "6399e98d9c3cb5359ffd41f39b57113d6ed145a674bf12f8a6961820f02b5db9"
ANNOTATIONS_SHA = "ebc7aec252ed0c7d2d04c039d7f00e69f7b86b1f493c741d67b3ef31b986b054"
ABI = {"arm64-v8a": "aarch64-linux-android", "armeabi-v7a": "armv7a-linux-androideabi",
       "x86_64": "x86_64-linux-android", "x86": "i686-linux-android"}
NDK_VERSION = "28.2.13676358"

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", required=True, type=Path)
    parser.add_argument("--annotations", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if hashlib.sha256(args.source.read_bytes()).hexdigest() != SOURCE_SHA:
        raise SystemExit("Pinned Zstd JNI source archive checksum mismatch.")
    if hashlib.sha256(args.annotations.read_bytes()).hexdigest() != ANNOTATIONS_SHA:
        raise SystemExit("Pinned compile-only JetBrains annotations checksum mismatch.")
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "")
    ndk = Path(os.environ.get("ANDROID_NDK_HOME") or (sdk / "ndk" / NDK_VERSION))
    if not (ndk / "source.properties").is_file() or NDK_VERSION not in (ndk / "source.properties").read_text():
        raise SystemExit("Pinned Android NDK required.")
    android = sdk / "platforms/android-36/android.jar"
    if not android.is_file():
        raise SystemExit("Android SDK 36 required.")
    system = platform.system()
    host = {"Linux": "linux-x86_64", "Darwin": "darwin-x86_64", "Windows": "windows-x86_64"}.get(system)
    if host is None:
        raise SystemExit("Unsupported NDK host.")
    bin_dir = ndk / "toolchains/llvm/prebuilt" / host / "bin"
    javac = shutil.which("javac")
    compiler = [javac] if javac else ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main"]
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=args.output.parent) as temp:
        work = Path(temp)
        with tarfile.open(args.source) as archive:
            archive.extractall(work, filter="data")
        source = work / ("zstd-jni-" + VERSION)
        if (source / "version").read_text().strip() != VERSION:
            raise SystemExit("Unexpected upstream source version.")
        native = source / "src/main/native"
        java = source / "src/main/java"
        generated = work / "ZstdVersion.java"
        generated.write_text('package com.github.luben.zstd.util; public class ZstdVersion { public static final String VERSION = "' + VERSION + '"; }')
        classes = work / "classes"
        classes.mkdir()
        sources = [*sorted(java.rglob("*.java")), generated]
        argfile = work / "javac.args"
        # javac argument files escape backslashes in quoted paths on Windows.
        argfile.write_text("\n".join('"' + path.as_posix() + '"' for path in sources))
        subprocess.run([*compiler, "-source", "8", "-target", "8", "-Xlint:-options", "-bootclasspath", str(android),
                        "-classpath", str(args.annotations), "-d", str(classes), "@" + str(argfile)], check=True)
        jar = work / "classes.jar"
        with ZipFile(jar, "w") as output:
            for file in sorted(classes.rglob("*.class")):
                add(output, file.relative_to(classes).as_posix(), file.read_bytes())
        libraries = {}
        srcs = [*sorted(native.rglob("*.c")), *sorted(native.rglob("*.S"))]
        includes = ["-I" + str(native if not sub else native / sub)
                    for sub in ["", "common", "compress", "decompress", "dictBuilder"]]
        for abi, triple in ABI.items():
            library = work / abi / ("libzstd-jni-" + VERSION + ".so")
            library.parent.mkdir()
            clang = bin_dir / ("clang.exe" if system == "Windows" else "clang")
            subprocess.run([str(clang), "--target=" + triple + "26", "-shared", "-fPIC", "-Oz",
                            "-DZSTD_MULTITHREAD=1", *includes,
                            "-Wl,--no-undefined,-z,max-page-size=16384,-z,common-page-size=16384,-z,relro,-z,now,-s",
                            "-Wl,-soname," + library.name, *map(str, srcs), "-o", str(library)], check=True)
            libraries["jni/" + abi + "/" + library.name] = library
        staged = work / "verified.aar"
        with ZipFile(staged, "w") as output:
            add(output, "AndroidManifest.xml", b'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.github.luben.zstd"><uses-sdk android:minSdkVersion="26"/></manifest>')
            add(output, "META-INF/com/android/build/gradle/aar-metadata.properties",
                b'aarFormatVersion=1.0\naarMetadataVersion=1.0\nminCompileSdk=36\nminCompileSdkExtension=0\n')
            add(output, "R.txt", b"")
            add(output, "classes.jar", jar.read_bytes())
            add(output, "proguard.txt", (source / "consumer-rules.pro").read_bytes())
            for name, library in libraries.items():
                add(output, name, library.read_bytes())
        staged.replace(args.output)
    print(f"Built {VERSION} from verified upstream source against Android API36 for {', '.join(ABI)}.")

def add(target, name, data):
    item = ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
    item.compress_type = ZIP_DEFLATED
    target.writestr(item, data)

if __name__ == "__main__":
    main()
