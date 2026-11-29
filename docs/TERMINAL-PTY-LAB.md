# Native app-UID PTY lab
**Tools → Local terminal · lab → Open local PTY** opens a new foreground
session only after the explicit permission warning. This is an actual
controlling pseudoterminal for Android's system shell, shown in a plain-text
console. Type or paste a single command and press **Send**. Pasting does not
run anything. **Ctrl+C** explicitly interrupts the terminal's foreground job.
The PTY row and column count follows the visible transcript area within fixed
bounds. A command is limited to 4,094 UTF-8 bytes before its Enter keystroke.
If the helper cannot start or verify the app UID, no shell is enabled and
the app does not fall back to pipes. No root launcher is accessible in this
lab. The older pipe experiment and the stable command workbench are unchanged.

This is not a terminal emulator. It advertises `TERM=dumb`, does not implement
cursor-addressed or full-screen programs, and strips control output rather
than interpreting it. Password prompts, ssh workflows, job reattachment, and
hardware-terminal key sequences are not provided. Avoid entering secrets.
The app UID retains its existing storage and internet permissions; commands
are not sandboxed from that UID. The relay has no network, script file,
external intent or auto-run entry point and does not add permissions. The
child gets a fresh explicit environment, not credentials or app state passed
as environment variables. The app does not auto-save or send commands or output.

Closing, backgrounding, or losing window focus clears the UI and discards the
session. A native relay owns the PTY descriptors and reaps its direct child;
closing hangs up the session, signals an identifiable foreground process
group in that same session, and has bounded graceful shutdown and a forced
fallback. The app cannot undo file changes, guarantee disposal of deliberately
detached or background processes, or repair actions done from a shell.
No root, device settings, or privileged APIs are involved.

## Lab build and verification
Requires the project's pinned Android NDK `28.2.13676358`. Only explicit
`fastsearchTerminalPtyLab=true` with the exact debug package enables the native
helper. The release variants are disabled when this flag is set; default
debug/release APKs do not package this executable.

```sh
./gradlew -PfastsearchApplicationId=com.callcraftstudio.anything.terminal.pty.fresh \
  -PfastsearchTerminalPtyLab=true :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest
```

Host-only, non-root checks: `python3 scripts/test-terminal-pty.py` builds and
exercises the real Linux POSIX relay using fixed synthetic commands. It
verifies stdin/stdout/stderr are terminal descriptors, the controlling
session is distinct, the line cap, window resizing, interrupt, output
backpressure, safe closure/reaping and protocol rejection.
`bash scripts/test-local-terminal.sh` separately verifies the original mock
pipe lifecycle, output sanitization and UID/command boundaries. Host Linux
success is not proof the Android app sandbox or ABI supports this relay.

On an unlocked, disposable AOSP x86_64 Android 15 emulator matching the
fingerprint in the probe, install the separately named two debug artifacts.
Use the authorized disposable adb serial only:

```sh
adb -s <disposable-emulator> shell am instrument -w \
  -e allowLocalPtyAcceptance confirmed-disposable-pty-guest \
  com.callcraftstudio.anything.terminal.pty.fresh.test/dev.fastsearch.android.LocalTerminalAcceptanceProbe
```

The pinned probe never invokes su. It checks opt-in, normal UID, all three
real tty descriptors, paste behavior, bounded transcript, and foreground
release. Real Bionic native compilation, executable extraction, on-Android
startup and resize/interrupt behavior remain runtime gates; host tests and
Android API 36 Java compilation do not substitute for them.

Primary references: [AOSP Bionic PTY implementation](https://android.googlesource.com/platform/bionic/+/refs/heads/main/libc/bionic/pty.cpp)
and [AOSP Bionic public declarations](https://android.googlesource.com/platform/bionic/+/refs/heads/main/libc/include/stdlib.h).

Linux, Windows, and macOS hosts select their official NDK Clang executable.
The build uses explicit API 26 target triples without invoking a shell or
Windows batch wrapper. See [Android's NDK toolchain guidance](https://developer.android.com/ndk/guides/other_build_systems).
