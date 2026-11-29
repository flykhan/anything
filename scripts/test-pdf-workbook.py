#!/usr/bin/env python3
"""Synthetic acceptance run: Poppler words, PDFPlumber vector lines, Java reconstruction, OpenPyXL reads the result."""
from base64 import b64encode
from pathlib import Path
import json
import subprocess
import tempfile
import xml.etree.ElementTree as XML
from zipfile import ZipFile
import openpyxl
import pdfplumber

root = Path(__file__).resolve().parents[1]
fixtures = root / "app/src/androidTest/assets/pdf-workbook"
expected = json.loads((fixtures / "expected.json").read_text(encoding="utf-8"))["ruled_table_cell_text"]
src = root / "app/src/main/java/dev/fastsearch/android"
test = root / "app/src/test/java/dev/fastsearch/android/PdfWorkbookGeometryTest.java"
java_package = "dev.fastsearch.android.PdfWorkbookGeometryTest"

def geometry(source, destination, use_rules, page_number):
    xhtml = subprocess.check_output(["pdftotext", "-bbox-layout", "-f", str(page_number), "-l", str(page_number), str(source), "-"])
    page, = XML.fromstring(xhtml).findall(".//{*}page")
    with destination.open("w", encoding="utf-8") as out:
        out.write(f"{page.attrib['width']}\t{page.attrib['height']}\n")
        for word in page.findall(".//{*}word"):
            box = "\t".join(word.attrib[k] for k in ("xMin", "yMin", "xMax", "yMax"))
            value = b64encode(word.text.encode("utf-8")).decode("ascii")
            out.write(f"w\t{box}\t{value}\n")
        if use_rules:
            with pdfplumber.open(source) as pdf:
                for line in pdf.pages[page_number - 1].lines:
                    (x1, y1), (x2, y2) = line["pts"]
                    out.write(f"r\t{x1}\t{y1}\t{x2}\t{y2}\n")

with tempfile.TemporaryDirectory(prefix="anything-pdf-table-") as tmp:
    tmp = Path(tmp)
    run = ["java", "-cp", str(tmp), java_package]
    compiler = ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main", "-source", "8", "-target", "8",
                "-Xlint:-options", "-d", str(tmp)]
    subprocess.run(compiler + [str(src / name) for name in
                   ("PdfWordGeometry.java", "PdfTableReconstruction.java", "PdfTableXlsx.java")] + [str(test)], check=True)
    subprocess.run(run, check=True)
    for fixture, selected_page, rulers, result in [
        ("02-ruled-table.pdf", 1, True, "COMPLETE_VECTOR_RULINGS"),
        ("02-ruled-table.pdf", 1, False, "ALIGNED_SELECTABLE_TEXT"),
        ("03-uncertain-table.pdf", 1, False, "REFUSED"),
        ("04-raster-scan.pdf", 1, False, "REFUSED"),
        ("05-two-pages.pdf", 1, False, "REFUSED"),
        ("05-two-pages.pdf", 2, True, "COMPLETE_VECTOR_RULINGS"),
    ]:
        words = tmp / "words.tsv"
        workbook = tmp / "export.xlsx"
        geometry(fixtures / fixture, words, rulers, selected_page)
        report = subprocess.check_output(run + [str(words), str(workbook)], text=True).strip()
        assert report.startswith(result), (fixture, report)
        if result == "REFUSED":
            assert not workbook.exists(), "refusal produced a workbook"
            print(f"PASS {fixture} page {selected_page}: {report}", flush=True)
            continue
        try:
            w = openpyxl.load_workbook(workbook)
            assert w.sheetnames == ["PDF table"]
            sheet = w.active
            assert [[c.value for c in row] for row in sheet] == expected
            assert all(c.data_type == "s" for row in sheet for c in row)
            assert sheet["A2"].value == "0012" and sheet["B3"].value == "=1+2"
            with ZipFile(workbook) as archive:
                assert len(archive.namelist()) == 5
                for name in archive.namelist():
                    tree = XML.fromstring(archive.read(name))
                    assert not tree.findall(".//{*}f")
                    assert not tree.findall(".//{*}hyperlink")
        finally:
            w.close()
        broken = subprocess.run(run + [str(words), str(workbook)], capture_output=True)
        assert broken.returncode != 0, "host harness overwrote the fixture output"
        workbook.unlink()
        print(f"PASS {fixture} page {selected_page}: {report} matches exact cells and inline text in an independent workbook reader", flush=True)
