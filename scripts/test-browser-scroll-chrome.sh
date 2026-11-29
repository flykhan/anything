#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -d "$out" \
    app/src/main/java/dev/fastsearch/android/BrowserScrollChrome.java scripts/host/BrowserScrollChromeProbe.java \
    app/src/main/java/dev/fastsearch/android/BrowserDesktopSite.java scripts/host/BrowserDesktopSiteProbe.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$out" dev.fastsearch.android.BrowserScrollChromeProbe
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$out" dev.fastsearch.android.BrowserDesktopSiteProbe
