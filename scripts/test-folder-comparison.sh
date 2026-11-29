#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
javac --release 8 -Xlint:all,-options -d "$work" \
  app/src/main/java/dev/fastsearch/android/FolderComparison.java \
  app/src/test/java/dev/fastsearch/android/FolderComparisonTest.java
java -cp "$work" dev.fastsearch.android.FolderComparisonTest
