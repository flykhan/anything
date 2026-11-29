#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
source=app/src/main/java/dev/fastsearch/android
"${JAVAC:-javac}" -d "$work" "$source"/{PdfOcrPlan,PdfWordRange,PdfSelectableText,PdfTextDocx}.java scripts/host/PdfOcrPlanProbe.java
"${JAVA:-java}" -cp "$work" dev.fastsearch.android.PdfOcrPlanProbe "$work/scan.docx"
python3 - "$work/scan.docx" <<'PY'
import sys, zipfile, xml.etree.ElementTree as ET
with zipfile.ZipFile(sys.argv[1]) as archive:
    assert not any('media/' in name or name.endswith('.bin') for name in archive.namelist())
    root=ET.fromstring(archive.read('word/document.xml'))
namespace={'w':'http://schemas.openxmlformats.org/wordprocessingml/2006/main'}
attribute='{'+namespace['w']+'}type'
assert [n.text for n in root.findall('.//w:t',namespace) if n.text]==['Edited title','Keep original','বাংলা OCR']
assert len([b for b in root.findall('.//w:br',namespace) if b.get(attribute)=='page'])==2
print('PASS independent DOCX readback: editable English/Bengali, blank middle page, source order, no active/media parts')
PY
