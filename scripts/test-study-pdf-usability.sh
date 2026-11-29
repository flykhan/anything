#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
"${JAVAC:-javac}" -d "$work" core/src/main/java/dev/fastsearch/core/StudyCardFilter.java     app/src/main/java/dev/fastsearch/android/{PdfSelectableText,PdfWordRange}.java scripts/host/StudyPdfUsabilityProbe.java
"${JAVA:-java}" -cp "$work" dev.fastsearch.android.StudyPdfUsabilityProbe
