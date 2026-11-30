#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" app/src/main/java/dev/fastsearch/android/Browser{Rules,MediaChoices,MediaEvidence}.java \
  app/src/test/java/dev/fastsearch/android/Browser{MediaChoices,MediaEvidence}Test.java
java -cp "$tmp" dev.fastsearch.android.BrowserMediaChoicesTest
java -cp "$tmp" dev.fastsearch.android.BrowserMediaEvidenceTest
java -cp "$tmp" dev.fastsearch.android.BrowserMediaChoicesTest dump > "$tmp/inspect.js"
node scripts/test-browser-media-choices.js "$tmp/inspect.js"
