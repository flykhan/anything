#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
temp="$(mktemp -d)"
trap 'rm -rf -- "$temp"' EXIT
javac -d "$temp" app/src/main/java/dev/fastsearch/android/{ScanPageTuning,ScanPerspective,ScanCornerSuggestion,ScanSmartCrop}.java scripts/host/ScanSmartCropProbe.java
java -cp "$temp" dev.fastsearch.android.ScanSmartCropProbe
