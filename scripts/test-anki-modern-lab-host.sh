#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
host_jar=$(realpath "${1:?pass the official pinned host jar; use com.github.luben:zstd-jni:1.6.0-1}")
expected='07fe8156007e68217b737b75845af1d6b2a987d789ada966b1c311ba2a1c679b'
printf '%s  %s\n' "$expected" "$host_jar" | sha256sum -c -
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
main=app/src/main/java/dev/fastsearch/android
lab=app/src/studyAnkiModern/java/dev/fastsearch/android
"${compiler[@]}" -source 8 -target 8 -Xlint:-options -cp "$host_jar" -d "$out" \
    core/src/main/java/dev/fastsearch/core/StudyText.java \
    "$main"/{AnkiPackageProbe,AnkiLegacyText,PreviewText,SubdlJson,ZipDirectory}.java \
    "$lab"/{AnkiModernBasicText,AnkiZstdFrame,AnkiModernDecoder}.java scripts/host/AnkiModernDecoderProbe.java
java -Djdk.util.jar.enableMultiRelease=false -Xmx160m -cp "$out:$host_jar" dev.fastsearch.android.AnkiModernDecoderProbe app/src/androidTest/assets/anki-package
