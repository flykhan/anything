#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dest=$(mktemp -d)
trap 'rm -rf "$dest"' EXIT
root=app/src/main/java/dev/fastsearch/android
javac -d "$dest" "$root"/{VideoMixRules,AudioJoinRules,AudioJoinControl}.java \
    app/src/test/java/dev/fastsearch/android/AudioJoinRulesTest.java
java -cp "$dest" dev.fastsearch.android.AudioJoinRulesTest
