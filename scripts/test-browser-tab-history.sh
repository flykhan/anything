#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$out" app/src/main/java/dev/fastsearch/android/{BrowserRules,BrowserTabHistory}.java \
    scripts/host/BrowserTabHistoryProbe.java
java -cp "$out" dev.fastsearch.android.BrowserTabHistoryProbe
