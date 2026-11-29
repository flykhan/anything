#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
java_sources=app/src/main/java/dev/fastsearch/android
javac -d "$work" "$java_sources"/{FileComparison,PreviewText,ZipDirectory}.java \
  app/src/test/java/dev/fastsearch/android/FileComparisonTest.java
java -cp "$work" dev.fastsearch.android.FileComparisonTest
