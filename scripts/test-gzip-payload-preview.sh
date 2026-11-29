#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
javac --release 8 -Xlint:all,-options -d "$out" \
  app/src/main/java/dev/fastsearch/android/{GzipPayloadPreview,PreviewText}.java \
  app/src/test/java/dev/fastsearch/android/GzipPayloadPreviewTest.java
java -cp "$out" dev.fastsearch.android.GzipPayloadPreviewTest
