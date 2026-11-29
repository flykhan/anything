#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
python3 scripts/fixtures/anki/modern-passive-synthetic.py "$out"
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 8 -target 8 -Xlint:-options -d "$out" core/src/main/java/dev/fastsearch/core/StudyText.java app/src/studyAnkiModern/java/dev/fastsearch/android/{AnkiModernBasicText,AnkiZstdFrame}.java scripts/host/{AnkiModernBasicProbe,AnkiZstdFrameProbe}.java
java -Xmx160m -cp "$out" dev.fastsearch.android.AnkiModernBasicProbe "$out"
java -Xmx160m -cp "$out" dev.fastsearch.android.AnkiZstdFrameProbe "$out"
