#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
app=app/src/main/java/dev/fastsearch/android
test=app/src/test/java/dev/fastsearch/android
fixture=app/src/androidTest/assets/anki-package
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 8 -target 8 -Xlint:-options -d "$tmp" \
    core/src/main/java/dev/fastsearch/core/StudyText.java \
    "$app"/{AnkiLegacyText,AnkiPackageProbe,PreviewText,SubdlJson,ZipDirectory}.java \
    "$test"/{AnkiPackageProbeTest,AnkiPackageImportTest}.java
java -cp "$tmp" dev.fastsearch.android.AnkiPackageProbeTest "$fixture/official-compat.apkg"
python3 scripts/fixtures/anki/expand-passive-fixture.py "$fixture/official-compat.apkg" "$tmp"
java -cp "$tmp" dev.fastsearch.android.AnkiPackageImportTest "$fixture" "$tmp"
