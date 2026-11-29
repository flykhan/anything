#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
temp="$(mktemp -d)"
trap 'rm -rf -- "$temp"' EXIT
re2j=third_party/re2j/re2j-1.8.jar
javac -cp "$re2j" -d "$temp" \
  core/src/main/java/dev/fastsearch/core/{FileEntry,SearchQuery,QueryException,PatternBudget,RegexLimits}.java \
  app/src/main/java/dev/fastsearch/android/ToolPickerResults.java scripts/host/ToolPickerResultsProbe.java
java -cp "$temp:$re2j" dev.fastsearch.android.ToolPickerResultsProbe
