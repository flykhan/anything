#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 8 -target 8 -Xlint:-options -d "$tmp" app/src/main/java/dev/fastsearch/android/LocalScript.java     app/src/testDebug/java/dev/fastsearch/android/LocalScriptTest.java
java -cp "$tmp" dev.fastsearch.android.LocalScriptTest
bash scripts/test-local-terminal.sh
python - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as E
base=Path('app/src')
android='{http://schemas.android.com/apk/res/android}'
main=E.parse(base/'main/AndroidManifest.xml')
debug=E.parse(base/'debug/AndroidManifest.xml')
activities=lambda manifest:{a.get(android+'name'): a for a in manifest.findall('.//application/activity')}
m=activities(main);d=activities(debug)
assert '.TerminalWorkbenchActivity' in m and m['.TerminalWorkbenchActivity'].get(android+'exported')=='false'
assert '.LocalTerminalActivity' not in m and '.LocalScriptActivity' not in m
assert '.LocalTerminalActivity' in d and '.LocalScriptActivity' in d
assert {p.get(android+'name') for p in main.findall('./queries/package') if p.get(android+'name','').startswith('com.termux')}=={'com.termux'}
for p in main.findall('./uses-permission')+debug.findall('./uses-permission'):
    assert p.get(android+'name')!='com.termux.permission.RUN_COMMAND'
assert not list((base/'main/java').rglob('TerminalSession.java'))
release=base/'release/java/dev/fastsearch/android/LocalScriptEntry.java'
assert 'AVAILABLE = false' in release.read_text()
print('PASS production launcher/pad boundary and debug shell/file-runner separation (source XML)')
PY
