#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
src=app/src/androidTest/assets/ocr-test
models=app/src/ocr/assets/ocr/tessdata
sha256sum "$src"/{eng,ben}-fixture.png "$models"/{eng,ben}.traineddata >"$tmp/input-sha256.txt"
for l in eng ben; do
  tesseract "$src/$l-fixture.png" stdout --tessdata-dir "$models" -l "$l" --psm 11 -c tessedit_create_tsv=1 >"$tmp/$l.tsv"
done
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -encoding UTF-8 -d "$tmp" app/src/main/java/dev/fastsearch/android/ScanRasterPdf.java scripts/host/ScanSearchablePdfProbe.java
java -Xmx72m -cp "$tmp" dev.fastsearch.android.ScanSearchablePdfProbe "$tmp" "$src/eng-fixture.png" "$src/ben-fixture.png"
for mode in image-only searchable; do
  pdfinfo "$tmp/$mode.pdf" >"$tmp/$mode.info"
  grep -Eq '^Pages:[[:space:]]+4$' "$tmp/$mode.info"
  grep -Eq '^Page size:[[:space:]]+842 x 595 pts' "$tmp/$mode.info"
  pdftoppm -r 96 -png "$tmp/$mode.pdf" "$tmp/$mode"
done
pdftotext -bbox "$tmp/searchable.pdf" "$tmp/bounds.html"
pdftotext -layout "$tmp/searchable.pdf" "$tmp/searchable.txt"
pdftotext "$tmp/image-only.pdf" "$tmp/image-only.txt"
python3 - "$tmp" "$src" <<'PY'
import csv, sys, unicodedata
from pathlib import Path
from xml.etree import ElementTree as ET
from PIL import Image, ImageChops

folder, sources = map(Path,sys.argv[1:])
def nfc(value): return unicodedata.normalize("NFC", value)
text=" ".join(nfc((folder/"searchable.txt").read_text()).split())
assert "Anything Document Test" in text and "Synthetic record number 12345" in text, text
assert nfc("আজকের কাজ সময়মতো শেষ করুন।") in text and nfc("নম্বর ১২৩৪৫") in text, text
assert "code000" in text and "code255" in text and "code299" in text
assert not (folder/"image-only.txt").read_text().strip()
root=ET.parse(folder/"bounds.html").getroot()
pages=root.findall(".//{*}page")
assert len(pages)==4 and not pages[2].findall("{*}word")
for n in range(1,5):
    plain=Image.open(folder/f"image-only-{n}.png").convert("RGB")
    layer=Image.open(folder/f"searchable-{n}.png").convert("RGB")
    assert ImageChops.difference(plain,layer).getbbox() is None, n
for idx,lang in enumerate(("eng","ben")):
    w,h=Image.open(sources/f"{lang}-fixture.png").size
    scale=min(796/w,549/h); left=(842-w*scale)/2; top=(595-h*scale)/2
    expected={}
    with open(folder/f"{lang}.tsv",newline="") as f:
        lines={}
        for word in csv.DictReader(f,delimiter="\t"):
            if word["level"]!="5" or not word["text"].strip(): continue
            group=tuple(word[c] for c in ("page_num","block_num","par_num","line_num"))
            lines.setdefault(group,[]).append(word)
        for line in lines.values():
            y0=min(int(token["top"]) for token in line)
            y1=max(int(token["top"])+int(token["height"]) for token in line)
            for index,word in enumerate(line):
                l,ww=(int(word[k]) for k in ("left","width"))
                right=l+ww
                if index+1<len(line) and l<int(line[index+1]["left"])<right:
                    right=max(l+1,int(line[index+1]["left"])-max(1,(y1-y0)//5))
                expected.setdefault(nfc(word["text"].strip()),[]).append(
                    (left+l*scale,top+y0*scale,left+right*scale,top+y1*scale))
    seen=0
    for element in pages[idx].findall("{*}word"):
        word=nfc(element.text.strip())
        v=tuple(float(element.attrib[i]) for i in ("xMin","yMin","xMax","yMax"))
        assert word in expected and any(max(abs(x-y) for x,y in zip(v,valid))<0.25
                                        for valid in expected[word]), (word,v,expected.get(word))
        seen+=1
    assert seen==sum(len(occurrences) for occurrences in expected.values()), (lang,seen,expected)
print("PASS Poppler: exact English/Bengali text and word-width/line-height bounds (<0.25 pt); pixel-identical 4 pages, all rotations, overlay, blank page and 255-word boundary.")
try:
    import pypdfium2
except ImportError:
    print("SKIP optional second host PDFium parser (pypdfium2 not installed).")
else:
    with pypdfium2.PdfDocument(folder/"searchable.pdf") as pdf:
        en, bn = pdf[0].get_textpage(), pdf[1].get_textpage()
        assert "Anything Document Test" in " ".join(en.get_text_range().split()), repr(en.get_text_range())
        assert nfc("আজকের কাজ সময়মতো শেষ করুন।") in " ".join(nfc(bn.get_text_range()).split()), repr(bn.get_text_range())
        en.close(); bn.close()
    print("PASS independent host PDFium text extraction for both languages.")
PY
sha256sum --check "$tmp/input-sha256.txt"
