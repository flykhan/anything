# Local tool appearance

Terminal & command pad, Local scripts, and Local terminal use Anything’s app palette,
Inter, the same compact Back control, rounded surfaces, and distinct primary and
secondary actions. Action text can wrap and buttons keep a 48dp minimum. Scroll the
command pad and script-review pages if the display or text size needs more room.
The local terminal keeps the entry field and session actions under the transcript.

This is a presentation change. Android’s existing confirmation dialogs remain the
gate for the same commands; they use the app’s existing alert theme with styled action
labels. Existing native terminal and script lab gating, filesystem scope, approvals
and command semantics have not changed.

## Review an existing local script

In a build that already includes Local scripts, open the tool then tap **Choose .sh**.
Pick a compatible file in the Android system picker under **Internal storage** (for
example, **Download**) or the SD card. Selection previews only, and supported built-ins
can run only after the existing confirmation. The current picker remains the only
import entry. The separate Termux action intentionally forwards no script, draft,
command, access grant, or result channel.

## Disposable layout check

`ToolWorkbenchUiProbe` targets only the exact pinned Android 15 disposable emulator
and a `com.callcraftstudio.anything.terminalstyle.fresh` debug test app, with
`-e emulatorShared true` and a 350–370dp portrait screen. It opens the three real tool
activities, checks the visual action size and idle states, and cancels the local
shell confirmation. It does not start a shell, execute any command, open files or
another app, grant permissions or capture secure-window screenshots.
