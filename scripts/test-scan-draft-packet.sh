#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
p=app/src/main/java/dev/fastsearch/android
"${compiler[@]}" -encoding UTF-8 -d "$tmp" "$p/ScanDraftPacket.java" "$p/ScanPageTuning.java" "$p/ScanPerspective.java" scripts/host/ScanDraftPacketProbe.java
java -Xmx28m -cp "$tmp" dev.fastsearch.android.ScanDraftPacketProbe "$tmp"
