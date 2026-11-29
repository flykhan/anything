# Local terminal (debug lab)

In a **debug** build use **Anything tools → Local terminal (lab)**. It is a
non-exported Activity in the debug source set and debug manifest. The
release build has no terminal Activity or visible entry. The lab does not
consume external intents/files, run scripts on open, schedule commands,
provide a network/SSH service, or accept remote inputs.

## App shell

**Open app shell** requires a separate confirmation every time.
The shell process starts at Anything's app UID and verifies that UID
before enabling input. It starts Android's `/system/bin/sh` with fresh
environment and app private-files working folder, not an inherited
privileged session. Enter one command line and tap **Send**. Pasting
never submits a command; multiline pasted input is refused as a unit.
Shell variables and working directory remain within that one shell.
The process uses pipes, **not a PTY**: fullscreen terminal editors,
job control, tab completion and terminal-only prompts are not provided.

This shell has the app's actual rights, including any storage and
internet rights the app already has. This is **not a sandbox for
untrusted commands** and not a guarantee that a user-entered program
cannot start another executable, request elevation from the owner's
root manager or make a connection. The terminal itself doesn't start
network/elevation tools in app mode. Only run local commands you
understand on a device you own or administer. Commands can change
files, launch independently running descendants or otherwise affect
the device. Ending the console doesn't undo those actions. It closes
the managed process and its pipes; it cannot promise to kill every child
that a deliberately entered command detached. Android's
[app sandbox](https://source.android.com/docs/security/app-sandbox) is tied
to the UID. A separate same-UID process would keep the app's authority.
A [manifest isolated service](https://developer.android.com/guide/topics/manifest/service-element)
has a different restricted identity, so it cannot truthfully provide an
ordinary Anything app-UID shell. A future restricted tool would be a
different scoped feature, not a security claim for this console.

## Root diagnostics

**Root diagnostics** requires a new confirmation and an already permitted
on-device root manager for this debug app. It invokes only a known existing
absolute system `su` path with a fixed shell launch. No PATH fallback,
installation, exploit, namespace switching, mount/writable remount,
preexisting shell reuse, or background retry. No input is accepted without
a fresh UID-0 handshake; denial, mismatch, missing binary or timeout fails
closed. An OS/root approval window that takes focus closes the pending
session; there is no reattachment on return. There is no claim every
OEM/root manager supports this setup.

The distinctly labeled **ROOT UID 0** mode accepts only a small fixed
read-only diagnostic vocabulary: `id`, `pwd`, `df`, `system dirs`,
`android version`, or `exit`. A typed command must exactly match a
diagnostic label and is replaced by a known local command, not passed to
the root shell as user input. Root does not accept fragments, redirects,
arguments, paths, pipelines, shell scripts or detached jobs. This is not
a general-purpose root terminal.

## Visibility and evidence

No auto-copy, file history, raw output logging, network calls, telemetry
or recording. Output is a bounded plain Unicode transcript; terminal
escape/control sequences are discarded rather than acted on. The window
disables capture where Android honors the flag. User explicitly selecting
and copying text is separate from the console. Leaving focus, Back, close,
or leaving the foreground ends the managed session and clears its visible
draft. The app stops accepting commands while the process is starting or
closing, but cannot undo already-dispatched commands.

- `bash scripts/test-local-terminal.sh` injects mocked subprocesses to check
  app-only startup, no auto-run or root fallback, UID mismatch denial,
  explicit read-only root input mapping, input/escape bounds and closure.
  It never launches an actual shell or runs real root.
- App and Android tests compile against SDK 36. Safe UI-only probe (no
  subprocess started): build an isolated debug package
  `./gradlew :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest -PfastsearchApplicationId=com.callcraftstudio.anything.terminal.fresh`
  then `adb shell am instrument -w com.callcraftstudio.anything.terminal.fresh.test/dev.fastsearch.android.LocalTerminalProbe`.
  Device lifecycle, real Android pipe I/O, root-manager grant/denial,
  window/focus loss and stable-APK exclusion remain unverified. Test them
  only on a separately approved disposable target, not a daily-use device.
- Android's [Process](https://developer.android.com/reference/java/lang/Process)
  API destroys the process represented by that handle, not arbitrary
  descendants or unrelated processes.

### Disposable Android acceptance: actual app-UID pipes only

`LocalTerminalAcceptanceProbe` is a separate test from the idle-screen
`LocalTerminalProbe`. It refuses all packages except the exact debuggable
`com.callcraftstudio.anything.terminal.fresh` / `.fresh.test` pair, refuses
UID 0, and requires explicit disposable-guest confirmation. First build
the pinned isolated package using the debug commands above. On that
separately authorized, unlocked disposable guest **only**, run:

```bash
adb shell am instrument -w -e allowLocalTerminalAcceptance confirmed-disposable-terminal-guest \
  com.callcraftstudio.anything.terminal.fresh.test/dev.fastsearch.android.LocalTerminalAcceptanceProbe
```

The probe only uses fixed local read-only `printf` markers and
`/system/bin/id -u`. It checks the real app confirmation before startup,
EditText insertion (no system clipboard injection or command on paste),
rejection of multiline input, real user UID, capped output, and process
termination when a test-owned modal takes focus. The root prompt is
always canceled; there is no positive root approval, `su`, external
network, content read, settings change, or personal data involved.
Reports contain only pass/fail and assertion descriptions, not a
transcript. The probe has been compiled only; it must be run on the
disposable target before claiming Android runtime verification.

The separate [native PTY lab](TERMINAL-PTY-LAB.md) uses a controlling terminal rather than pipes, with its own debug-only package and no root launcher.
