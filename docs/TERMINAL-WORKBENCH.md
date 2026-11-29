# Terminal & command pad

This is a production-capable owner-device path, not a promotion of the debug
pipe shell or root console. Open **Anything tools → Terminal & command pad**.

## Full terminal, owned by the user

**Open Termux** opens a separately installed Termux in its own Android task
only after a separate confirmation. Termux provides its own terminal emulator
and session management. Anything sends a freshly built normal
`ACTION_MAIN/CATEGORY_LAUNCHER` intent to the installed Termux launcher
component. No command, script, URI, selected folder, draft, environment,
grant, result callback or credentials are supplied. The launcher is resolved
again at confirmation; a changed/missing/disabled launcher does not open.
Anything does not install Termux, decide whether its installed package is an
official build, or control its configured startup/session behavior.

Any root operation is a separate deliberate action in the user's terminal,
with whatever permission that app's device owner and root manager have
already configured. Anything does not request root, send a command, enable
external apps, add `RUN_COMMAND`, create a network client, or automate another
terminal. This does not add first-party PTY/ANSI/SSH support to Anything.
The only additional manifest visibility is the exact `com.termux` package.

## Built-ins in Anything

The **Local command pad** works without Termux. Type or paste up to 4,096
UTF-16 units, then tap **Review commands** and confirm the exact in-memory
draft. The same bounded interpreter used in the debug script reviewer runs
only known built-ins: assignments/variable expansion, echo, limited printf,
true/false, set -e/+e, sleep up to two seconds and exit. It does not access
files, start OS processes, use root, inherit shell environment, run
substitution/redirection/pipelines or use the network. It has the established
256-command, 5-second and 16,384-output-character limits, cancellation, and no
saved script or output. Opening the screen, editing/pasting, and inbound
intent extras never execute anything. The pending run is canceled on leaving
the foreground. No new permission or dependency is required.

The actual app-UID shell, fixed root diagnostics and file-based script
reviewer remain **debug source set only**. These stable source additions
do not make a full native script runner, arbitrary root launcher or
a terminal daemon available.

## Evidence and acceptance

- `bash scripts/test-terminal-workbench.sh` runs the existing interpreter
  corpus (82 checks), existing mocked terminal tests (25 checks), and a source
  packaging boundary check. It does not run Termux or a native shell.
- `TerminalWorkbenchProbe` tests a harmless synthetic launcher object
  (no grants/extras/data) and exercises inert incoming extras, rejected shell
  operators, and explicit review/run of a fixed built-in. It never launches
  Termux, invokes su or starts a subprocess. Compiles with SDK 36; Android
  runtime not yet executed. For the already documented disposable
  `com.callcraftstudio.anything.terminal.fresh` debug test package, run
  `adb shell am instrument -w com.callcraftstudio.anything.terminal.fresh.test/dev.fastsearch.android.TerminalWorkbenchProbe`.
- Before release, independently check debug and release APK manifests and
  Android 8/current click flows: without Termux, with an already installed
  Termux (including cancel), work-profile and disabled cases, under screen
  lock/background, and ordinary Workbench review/exit. Real external-app
  launch and Termux itself are not covered by the synthetic intent test.

Primary sources: [Termux project](https://github.com/termux/termux-app),
[Termux external command requirements, deliberately not used](https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent),
[Android normal launcher Intent](https://developer.android.com/reference/android/content/Intent#makeMainActivity(android.content.ComponentName)),
and [Android package visibility](https://developer.android.com/training/package-visibility/declaring).
