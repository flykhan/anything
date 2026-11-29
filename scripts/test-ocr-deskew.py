#!/usr/bin/env python3
"""Synthetic opt-in OCR deskew regression. JDK, Pillow and host Tesseract (5.5 recommended)."""
import argparse
from base64 import b64encode
from pathlib import Path
from random import Random
from statistics import median
from subprocess import run
from tempfile import TemporaryDirectory
from time import perf_counter
from unicodedata import normalize

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'app/src/androidTest/assets/ocr-test'
MODELS = ROOT / 'app/src/ocr/assets/ocr/tessdata'
JAVA = ROOT / 'app/src/ocr/java/dev/fastsearch/android/OcrDeskew.java'
BRIDGE = ROOT / 'scripts/host/OcrDeskewCheck.java'
EN = ('Anything Document Test', 'Please submit this form by Friday.', 'Synthetic record number 12345')
BN = ('বাংলা ভাষা আমাদের গর্ব।', 'আজকের কাজ সময়মতো শেষ করুন।', 'পরীক্ষার নথি নম্বর ১২৩৪৫')


def compact(text):
    return ' '.join(normalize('NFC', text).split())


def distance(expected, actual):
    previous = list(range(len(actual) + 1))
    for i, a in enumerate(expected, 1):
        row = [i]
        for j, b in enumerate(actual, 1):
            row.append(min(row[-1] + 1, previous[j] + 1, previous[j - 1] + (a != b)))
        previous = row
    return previous[-1]


def rotate(im, degrees, resample):
    return im.rotate(degrees, expand=True, resample=resample, fillcolor=255)


def background(name):
    im = Image.new('L', (1000, 600), 255)
    d = ImageDraw.Draw(im)
    if name.startswith('grid'):
        lw = 1 if name == 'grid_thin' else 4
        for x in range(80, 921, 140):
            d.line((x, 60, x, 540), fill=10, width=lw)
        for y in range(60, 541, 60):
            d.line((80, y, 920, y), fill=10, width=lw)
    if name.startswith('rule'):
        for y in range(90, 520, 75):
            d.line((80, y, 930, y), fill=30, width=2 if name == 'rule_thin' else 9)
    if name == 'dashes':
        for y in range(80, 510, 100):
            for x in range(85, 850, 150):
                d.rounded_rectangle((x, y, x + 120, y + 4), 3, fill=45)
    if name == 'barcode':
        for x in range(120, 850, 6):
            if x % 13 < 7:
                d.line((x, 240, x, 350), fill=10, width=3)
    if name == 'photo_texture':
        random = Random(3)
        im.putdata([max(0, min(255, 80 + y // 3 + random.randrange(-30, 30)))
                    for y in range(600) for _ in range(1000)])
    return im


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--javac', default='javac')
    parser.add_argument('--photo', action='append', type=Path, default=[],
                        help='optional local sample photo containing no printed page')
    args = parser.parse_args()
    with TemporaryDirectory(prefix='anything-ocr-deskew-') as tmp:
        work = Path(tmp)
        run([args.javac, '-encoding', 'UTF-8', '-d', str(work), str(JAVA), str(BRIDGE)], check=True)
        j = ['java', '-Djava.awt.headless=true', '-cp', str(work), 'dev.fastsearch.android.OcrDeskewCheck']

        def estimate(files):
            r = run(j + ['angle'] + [str(p) for p in files], check=True, text=True, capture_output=True)
            rows = [tuple(map(float, line.split())) for line in r.stdout.splitlines()]
            if len(rows) != len(files):
                raise AssertionError('estimator did not report all angles')
            return rows

        def choose(pairs):
            def flatten(pair):
                a, ac, b, bc = pair
                return '\t'.join([b64encode(a.encode()).decode(), str(ac), b64encode(b.encode()).decode(), str(bc)])
            r = run(j + ['select'], input='\n'.join(map(flatten, pairs)) + '\n',
                    check=True, text=True, capture_output=True)
            decisions = r.stdout.splitlines()
            if len(decisions) != len(pairs):
                raise AssertionError('selector did not return every decision')
            return [d == 'true' for d in decisions]

        cases = []
        def case(name, im, angle, expected_tilt, model=None, expected_text=None):
            f = work / f'{name}_{angle}.png'
            rotate(im, angle, Image.Resampling.BICUBIC).save(f)
            cases.append((f, expected_tilt, model, expected_text))

        for name, model, lines in [('eng', 'eng', EN), ('ben', 'ben', BN), ('mixed', 'ben+eng', EN + BN)]:
            im = Image.open(ASSETS / f'{name}-fixture.png').convert('L')
            for angle in [-5, -3.25, -2, -1, 0, 1, 2, 3.25, 5]:
                case(name, im, angle, -angle if abs(angle) < 4 else 0, model, compact(' '.join(lines)))
        receipt = ('PARCEL SERVICE REPORT FOR MONDAY', 'Pickup expires one week from date on the receipt.',
                   'COUNTER REPORT FOR THIS TRANSACTION', 'Reference number printed below for the service desk.',
                   'RETURN IF DELIVERY ADDRESS IS WRONG')
        im = Image.open(ROOT / 'scripts/host/assets/english-receipt-small.png').convert('L')
        case('eng_receipt', im, -3.25, 3.25, 'eng', compact(' '.join(receipt)))
        for name in ['blank', 'grid_thin', 'grid_thick', 'rule_thin', 'rule_thick', 'dashes', 'barcode', 'photo_texture']:
            im = background(name)
            for angle in [-2, 0, 2, 3.25]:
                case(name, im, angle, 0)
        for index, p in enumerate(args.photo):
            im = Image.open(p).convert('L')
            im.thumbnail((1000, 1000))
            for angle in [-2, 0, 2]:
                case(f'photo_{index}', im, angle, 0)
        # Exercise both text gates: retain good text; reject reordered or low-confidence additions.
        initial = 'Three exact words unchanged'
        assert choose([
            (initial, 93, 'More useful print. Three exact words unchanged', 93),
            (initial, 93, 'unchanged words exact Three followed by unrelated text', 99),
            (initial, 93, 'Three exact words unchanged followed by text', 76),
            (initial, 93, 'Three exact words unchanged.', 99),
        ]) == [True, False, False, False]
        # A local TSV config avoids needing distribution-specific tessdata/configs paths.
        cfg = work / 'quality-tsv'
        cfg.write_text('tessedit_create_tsv 1\n')
        native_ms = []
        def read(path, model):
            t = perf_counter()
            text = run(['tesseract', str(path), 'stdout', '--tessdata-dir', str(MODELS),
                        '-l', model, '--psm', '11', str(cfg)],
                       check=True, text=True, capture_output=True).stdout
            native_ms.append((perf_counter() - t) * 1000)
            lines = [line.split('\t') for line in text.splitlines() if line.startswith('5\t')]
            # Approximation of TessBaseAPI MeanTextConf: integer confidence per word.
            scores = [int(float(row[-2])) for row in lines]
            return compact(' '.join(row[-1] for row in lines)), int(sum(scores) / len(scores)) if scores else 0

        cases_scanned = []
        angle_ms = []
        for (f, expected_tilt, model, text), (angle, elapsed) in zip(cases, estimate([c[0] for c in cases])):
            angle_ms.append(elapsed)
            if (expected_tilt == 0 and angle != 0) or abs(angle - expected_tilt) > .26:
                raise AssertionError(f'{f.stem}: tilt {angle}, expected {expected_tilt}')
            if model and not f.stem.endswith(('_-5', '_5')):
                a, ac = read(f, model)
                if angle:
                    corrected = work / 'retry.png'
                    rotate(Image.open(f), angle, Image.Resampling.BILINEAR).save(corrected)
                    b, bc = read(corrected, model)
                else:
                    b, bc = a, ac
                cases_scanned.append((f.stem, text, a, ac, b, bc))
        improved = {}
        for (name, text, a, ac, b, bc), accepted in zip(
                cases_scanned, choose([(a, ac, b, bc) for _, _, a, ac, b, bc in cases_scanned])):
            before = distance(text, a)
            after = distance(text, b if accepted else a)
            print(f'{name:15} {before:2} → {after:2}/{len(text):3} edits; retry used: {accepted}')
            if after > before:
                raise AssertionError(f'{name}: selected text regressed')
            improved[name] = before - after
        assert improved['ben_2'] >= 20
        assert improved['eng_receipt_-3.25'] >= 8
        assert max(v for k, v in improved.items() if k.startswith('mixed_')) >= 15
        print(f'PASS {len(cases)} angle gates and {len(cases_scanned)} text cases; '
              f'median estimator {median(angle_ms):.2f} ms (max {max(angle_ms):.2f}); '
              f'host OCR process median {median(native_ms):.0f} ms per pass, including startup')


if __name__ == '__main__':
    main()
