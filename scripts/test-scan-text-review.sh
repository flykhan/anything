#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" app/src/main/java/dev/fastsearch/android/ScanTextReview.java scripts/host/ScanTextReviewProbe.java
java -cp "$tmp" dev.fastsearch.android.ScanTextReviewProbe
