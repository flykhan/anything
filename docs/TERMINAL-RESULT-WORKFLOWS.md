# Local tool workflows

## Command pad

Start in the local editor, not the independent Termux launcher. **Load example**
only fills an empty draft. Review the exact draft; nothing runs until **Run
reviewed commands** is confirmed. An output card appears below the status after a
non-canceled run. **Go to output** scrolls to the result and copy action without
taking editor focus. **Copy output** copies the result, not the command or review
draft. An empty result is visibly labeled **No output**, with no copy action.

## Local scripts (debug tools)

**Choose .sh** still uses the existing local Android document flow, and picking
never runs a script. **Go to source** scrolls to the preview when one is
available. Once a supported reviewed run completes, **Go to output** provides
a short path to the separate result panel. No copy control is shown for empty,
unavailable or canceled output. The preview, trust checks, script subset and
one-time run approval have not changed. This does not implement a generic shell
script runner, cloud provider, input handoff, or permissions expansion.

## Local terminal (debug tools)

The terminal follows fresh output only if already near the end, without grabbing
focus from the keyboard. Older scrollback can be read or selected without
immediately replacing that text. **Latest output** jumps to the tail; if the
session ends during selection, the final bounded snapshot can be shown by that
button rather than silently replacing the selected text. **Copy output** copies
the window’s current displayed transcript, not hidden data or typed commands.
Leaving the terminal still ends sessions under the existing lifecycle rules.

## Scope and references

- [Termux](https://github.com/termux/termux-app) remains the full independent
  terminal; Anything deliberately does not imitate its package manager, full
  interactive screen, shell history/sessions, extra keys or process facilities.
  Opening Termux remains a separate app launch with no draft or command passed.
- Explicit in-app copy writes plain text to the Android system clipboard and
  marks the preview sensitive; it is **not** a protected vault. Apps/keyboard
  features with normal clipboard access may still read a copy. Android 13+
  supplies its own success notice, so the app does not duplicate it.
  [Android clipboard guidance](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste).
- Host regression: `bash scripts/test-workbench-output.sh`.
- The existing pinned-disposable `ToolWorkbenchUiProbe` now tests idle controls,
  loading without running, explicit safe built-in review, result navigation,
  exact synthetic clipboard text/flag, and canceling native shell approval.
  It does not start a shell or open a file/Termux, and it does not take screenshots.
