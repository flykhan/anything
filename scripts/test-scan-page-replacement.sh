#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
src=app/src/main/java/dev/fastsearch/android
"${compiler[@]}" -d "$tmp" "$src/ScanPageReplacement.java" "$src/ScanPageTuning.java" "$src/ScanPerspective.java" scripts/host/ScanPageReplacementProbe.java
java -cp "$tmp" dev.fastsearch.android.ScanPageReplacementProbe
