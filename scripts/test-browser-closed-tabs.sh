#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -d "$out" \
    app/src/main/java/dev/fastsearch/android/BrowserRules.java \
    app/src/main/java/dev/fastsearch/android/BrowserClosedTabs.java scripts/host/BrowserClosedTabsProbe.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$out" dev.fastsearch.android.BrowserClosedTabsProbe
