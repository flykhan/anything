#!/usr/bin/env python3
"""Link the opt-in lab relay with the pinned Android NDK, without invoking a shell."""
import os
from pathlib import Path
import platform
import subprocess

NDK_REVISION = "28.2.13676358"
HOSTS = {
    "Linux": ("linux-x86_64", "clang"),
    "Windows": ("windows-x86_64", "clang.exe"),
    "Darwin": ("darwin-x86_64", "clang"),
}
TARGETS = (("arm64-v8a", "aarch64-linux-android"), ("armeabi-v7a", "armv7a-linux-androideabi"),
           ("x86_64", "x86_64-linux-android"), ("x86", "i686-linux-android"))

def compiler(ndk, system):
    if system not in HOSTS:
        raise ValueError("Unsupported Android NDK build host: " + system)
    host, executable = HOSTS[system]
    props = ndk / "source.properties"
    if not props.is_file():
        raise ValueError("Install Android NDK " + NDK_REVISION + " or set ANDROID_NDK_HOME.")
    revision = [value.strip() for line in props.read_text(encoding="utf-8").splitlines()
                if "=" in line for key, value in [line.split("=", 1)] if key.strip() == "Pkg.Revision"]
    if revision != [NDK_REVISION]:
        raise ValueError("Use the exact pinned Android NDK " + NDK_REVISION + ".")
    clang = ndk / "toolchains" / "llvm" / "prebuilt" / host / "bin" / executable
    if not clang.is_file():
        raise ValueError("The pinned NDK does not contain the compiler for " + host + ".")
    return clang

def arguments(clang, target, source, dest):
    return [str(clang), "--target=" + target + "26", "-std=c11", "-Oz", "-fPIE", "-pie",
            "-fstack-protector-strong", "-D_FORTIFY_SOURCE=2", "-Wall", "-Wextra", "-Werror",
            "-Wl,--no-undefined", "-Wl,-z,relro,-z,now", "-Wl,-z,max-page-size=16384",
            "-Wl,--build-id=sha1", "-Wl,-s", str(source), "-o", str(dest)]

def main():
    root = Path(__file__).resolve().parent.parent
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT", ""))
    ndk = Path(os.environ.get("ANDROID_NDK_HOME") or sdk / "ndk" / NDK_REVISION)
    try:
        clang = compiler(ndk, platform.system())
    except ValueError as error:
        raise SystemExit(str(error))
    output = root / "app/build/generated/terminalPtyJni"
    source = root / "app/src/debug/cpp/terminal_pty.c"
    for abi, target in TARGETS:
        dest = output / abi / "libterminalpty.so"
        dest.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(arguments(clang, target, source, dest), check=True)
        print(f"Built {abi}/libterminalpty.so (16 KiB ELF page alignment).")

if __name__ == "__main__":
    main()
