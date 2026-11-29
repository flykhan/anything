#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -d "$out" \
    app/src/main/java/dev/fastsearch/android/BrowserFullscreenGesture.java scripts/host/BrowserFullscreenGestureProbe.java \
    app/src/main/java/dev/fastsearch/android/BrowserFullscreenAssistance.java scripts/host/BrowserFullscreenAssistanceProbe.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$out" dev.fastsearch.android.BrowserFullscreenGestureProbe
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$out" dev.fastsearch.android.BrowserFullscreenAssistanceProbe
