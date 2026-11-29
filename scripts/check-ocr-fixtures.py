#!/usr/bin/env python3
"""Check pinned models and synthetic language fixtures with the host Tesseract CLI."""
from hashlib import sha256
from pathlib import Path
from subprocess import check_output
from unicodedata import normalize
import sys

root = Path(__file__).resolve().parents[1]
models = root / 'app/src/ocr/assets/ocr/tessdata'
assets = root / 'app/src/androidTest/assets/ocr-test'
sums = {
    'eng': '7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2',
    'ben': '31163084c279aaebd376216f0c3d5c17ad4b5fee8db49dae79c20000b5de5964',
}
for language, expected in sums.items():
    if sha256((models / f'{language}.traineddata').read_bytes()).hexdigest() != expected:
        raise SystemExit(f'{language}: official tessdata_fast v4.1.0 digest mismatch')
if len(sys.argv) > 1:
    checked = sha256(Path(sys.argv[1]).read_bytes()).hexdigest()
    if checked != 'bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a':
        raise SystemExit('Tesseract4Android standard 4.9.0 candidate AAR digest mismatch')
en = ('Anything Document Test', 'Please submit this form by Friday.', 'Synthetic record number 12345')
bn = ('বাংলা ভাষা আমাদের গর্ব।', 'আজকের কাজ সময়মতো শেষ করুন।', 'পরীক্ষার নথি নম্বর ১২৩৪৫')
for name, language, wanted in (('eng', 'eng', en), ('ben', 'ben', bn), ('mixed', 'ben+eng', en + bn)):
    got = normalize('NFC', check_output(['tesseract', str(assets / f'{name}-fixture.png'), 'stdout',
                                         '--tessdata-dir', str(models), '-l', language, '--psm', '11'], text=True))
    for line in wanted:
        if normalize('NFC', line) not in got:
            raise SystemExit(f'{name}: missing expected fixture line')
    print(f'PASS {name}: {len(wanted)} printed-text lines')
print('Host fixture check only. This did not build or run an Android APK.')
