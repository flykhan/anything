#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" app/src/main/java/dev/fastsearch/android/ScanRasterPdf.java scripts/host/ScanRasterPdfProbe.java
java -Xmx12m -cp "$tmp" dev.fastsearch.android.ScanRasterPdfProbe "$tmp/pages.pdf"
pdfinfo "$tmp/pages.pdf" > "$tmp/pdfinfo"
pdftoppm -f 1 -l 4 -r 72 -png "$tmp/pages.pdf" "$tmp/page"
pdftoppm -f 100 -l 100 -r 72 -png "$tmp/pages.pdf" "$tmp/page"
python - "$tmp" <<'PY'
from pathlib import Path
from PIL import Image
import re
import sys
path=Path(sys.argv[1])
info=(path/'pdfinfo').read_text()
assert re.search(r'^Pages:\s+100$',info,re.M), info
assert re.search(r'^Page size:\s+612 x 792 pts',info,re.M), info
expected=[['red','yellow','blue','white'],['blue','red','white','yellow'],
          ['white','blue','yellow','red'],['yellow','white','red','blue']]
palette={'red':(255,0,0),'yellow':(255,255,0),'blue':(0,0,255),'white':(255,255,255)}
for page in [1,2,3,4,100]:
    image=Image.open(path/f'page-{page:03}.png').convert('RGB')
    turn=(page-1)%4
    assert image.size==(612,792)
    a,b,c,d=(165,447,325,465) if turn%2==0 else (200,410,200,600)
    for coord,key in zip([(a,c),(b,c),(a,d),(b,d)],expected[turn]):
        observed=image.getpixel(coord)
        assert observed==palette[key],(page,coord,observed,key)
    assert image.getpixel((10,10))==palette['white']
mark=Image.open(path/'page-001.png').convert('RGB')
assert mark.getpixel((483,65))==palette['white']
r,g,b=mark.getpixel((520,70))
assert 123<=r<=130 and g==255 and 123<=b<=130,(r,g,b)
raw=(path/'pages.pdf').read_bytes()
off=int(re.search(rb'startxref\n(\d+)\n%%EOF\n\Z',raw).group(1))
lines=raw[off:].splitlines()
assert lines[0]==b'xref'
entries=int(lines[1].split()[1])
for i in range(1,entries):
    start=int(lines[i+2].split()[0])
    assert raw[start:].startswith(str(i).encode()+b' 0 obj\n'),i
print('PASS independent Poppler: 100 pages, Letter dimensions, all rotations, order, transparency, mark opacity and exact cross-reference offsets.')
PY
