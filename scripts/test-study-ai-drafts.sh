#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 8 -target 8 -Xlint:-options -encoding UTF-8 -d "$tmp" \
  core/src/main/java/dev/fastsearch/core/StudyCardDrafts.java \
  core/src/test/java/dev/fastsearch/core/StudyCardDraftsTest.java
java -cp "$tmp" dev.fastsearch.core.StudyCardDraftsTest
java -cp "$tmp" dev.fastsearch.core.StudyCardDraftsTest schema | python3 -c '
import json, sys
s = json.load(sys.stdin)
assert s["required"] == ["cards"] and s["additionalProperties"] is False
i = s["properties"]["cards"]["items"]
assert i["required"] == ["front", "back"] and i["additionalProperties"] is False
assert i["properties"] == {"front":{"type":"string"}, "back":{"type":"string"}}
'
echo 'PASS portable strict Study card schema; no live provider.'
