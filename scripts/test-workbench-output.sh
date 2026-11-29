#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$work" app/src/main/java/dev/fastsearch/android/WorkbenchOutputPolicy.java scripts/host/WorkbenchOutputPolicyProbe.java
java -cp "$work" dev.fastsearch.android.WorkbenchOutputPolicyProbe
bash scripts/test-terminal-workbench.sh
