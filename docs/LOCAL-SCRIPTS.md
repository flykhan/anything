# Anything Local scripts: bounded debug subset

Open **Anything tools → Local scripts** only in a debug build. This is a bounded built-in interpreter, not Android/ADB shell, MT Manager parity, an external shell bridge or a root runner. No automation, background jobs, file writes, subprocesses, permission escalation or network API.

1. **Choose .sh** opens Android's single-document picker with local-only semantics. Select a regular .sh under Internal storage or a supported SD-card mount. For an item stored in Downloads use Internal storage → Download rather than the provider shortcut.
2. Anything verifies the trusted system external-storage provider and bounded primary/SD document ID. It reads one owned regular read-only seekable descriptor, checks its identity twice and requires UTF-8 and at most 64 KiB. The entire normalized source is previewed (leading BOM removed, CRLF normalized). Unsupported syntax is **Preview only**, with the failing line. No truncated preview is eligible to run.
3. **Run once** opens explicit confirmation. Only the exact already reviewed in-memory program runs; no reopen, persistence, Intent-supplied script, or execution on opening a file. Pausing the screen cancels an active run; leaving also cancels a pending read. Cancel, actual output, and exit/stop status are shown.

Built-ins: simple variable assignments and reference expansion, comments and quotes, echo, printf with limited formats, true, false, set -e/set +e, sleep up to 2s, exit. Full grammar preflight denies shell operators, substitution, redirection, external executables, inherited environment, filesystem commands and unsupported syntax. Each run has 256-command, 5-second and 16,384-output-character limits, plus source, line and expansion limits. Never runs normal app-UID shell, ADB shell or root. Full/native and root runners remain open pending proven boundaries; no script text is handed to another app.

82 actual host assertions cover output/status, UTF-8, whole-program rejection, newlines/quote semantics, source and output bounds, real timeout and cooperative cancellation, negative provider IDs. Android source and the private UI smoke probe compile against official API 36 stubs but have not run on hardware. Before promotion test API 26 and current Android, Internal storage and removable storage, picker cancellation and unsupported/provider URI rejection, actual confirmation/no auto-run, output/exit/timeout, rotation/leaving/screen lock. Keep production unchanged.

Primary sources: [Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files); [Intent local-only option](https://developer.android.com/reference/android/content/Intent#EXTRA_LOCAL_ONLY); [AOSP system provider](https://android.googlesource.com/platform/frameworks/base/+/0bfb405bd386/packages/ExternalStorageProvider/AndroidManifest.xml); [Android App Sandbox](https://source.android.com/docs/security/app-sandbox).

The separately documented [Terminal & command pad](TERMINAL-WORKBENCH.md)
uses the same pure built-in evaluator for reviewed typed text. The local
file picker described above remains debug-only.
