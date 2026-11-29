# PDF to Word preview
Open **Anything tools → PDF to Word → Choose local PDF**. After the private
reader counts the pages, choose one physical page (for example `4`) or one
inclusive range (for example `4-8`). Page 1 is the first page as displayed
in the PDF viewer, regardless of numbers printed on the pages. For PDFs with
30 pages or fewer the initial range includes every page; for longer PDFs
pick up to 30 at a time. Use **Review pages** to extract only the pages you
selected. The editable-text preview shows their original PDF page numbers;
you can mark a first line as a real Word heading. **Edit page text** lets you
rearrange columns or correct text in that page of the copy. Apply the change
to the draft, cancel to keep the previous text, or restore the extracted text.
Use a blank line to separate paragraphs. Reviewing a new range discards manual
corrections. Editing the draft never writes to the PDF. Use **Page range** to
change the selection or **Save new Word copy** to create a new local
`.docx` with the range in its suggested name.
This doesn't alter the source, go online, upload the document, or remember the
draft after the activity is destroyed.

Conversion is text reflow, not layout reproduction. No OCR runs. Pictures,
forms, tables as tables, vectors, links, and the original layout are not
preserved. Embedded/selectable text can differ from what the PDF appears to
show; review the preview, especially for multi-column, right-to-left, or
redacted documents. Android can expose spatial order rather than the
original PDF reading order; manual correction is offered instead of silently
rearranging ambiguous text. A selected page without text is left blank if other
pages in the range contain selectable text and is identified in the preview.
A range without selectable text is refused; choose different pages or OCR
the scans first. A PDF that Android
reports as password locked or unsupported is refused. No password is requested.

The path is opt-in and uses `PdfRenderer` on Android 15+ and
`PdfRendererPreV` on Android 12–14 with S Extension 13. Android 8–11 (and
older extension versions) keep their existing PDF viewer, not conversion.
The Android 35 AOSP processor may return an unbounded page-sized text chunk;
bounds are optional, never treated as table geometry or proof of paragraph
structure. Existing line breaks and explicit paragraph gaps are preserved;
where line bounds are available, conservative grouping and heading hints are
best-effort. A first-line heading can also be set by the user.

The app uses the platform parser in an explicitly bound, non-exported
isolated service. The service receives only a read-only descriptor from a
trusted local Documents provider, not a reusable URI grant. Count-only
preflight opens the PDF container but does not open and extract each page.
Range extraction reopens the same unchanged local file and asks the platform
parser for the selected pages only. Maximums: 16 MiB regular input,
10,000 source pages as a sanity limit, 30 selected pages, 90,000 UTF-16 text
units, 3,500 chunks, 7,500 text boxes, bounded IPC response, and a 22-second
UI wait per request. Exceeding those limits fails the whole draft instead of
silently truncating or exporting a different range.
The timeout drops the service binding and UI draft; it is not a guarantee
that every native parser call can be interrupted at the same moment.

Write uses Android's local create-document flow. The app refuses an existing
nonempty file and verifies the new output byte for byte before showing
success. On ordinary write/read-back failure it attempts to empty only that
new file; if rollback fails the app asks the user to check it. The app does
not delete any provider entries. A canceled or expired picker creates no
output bytes, although Files may have made an empty slot.

## Evidence
- `bash scripts/test-pdf-word.sh /path/to/anything-converter-fixtures` uses
  python-docx to open the OOXML and checks real editable text, Unicode, page
  order and breaks, the exact range and its intermediate blank page, heading
  styles, no pictures, and no source mutation.
  Fixtures supplied to this host command are extracted with Poppler, not the
  Android parser. It also rejects a raster PDF and an oversized text draft.
- All Java sources and the Android probe compile against official API 36.
  The Android probe can be run against an isolated test variant with
  `adb shell am instrument -w <test.package>/dev.fastsearch.android.PdfToWordProbe`.
  It checks the actual isolated binder/parser with generated PDF files, output
  byte readback, no-text rejection, and an unchanged original. A 35-page
  generated source tests pages 32–34, an entirely blank selected range, and a
  changed source page count. Before release, check entry, range dialog,
  system Files, Word readback and cancellation on Android 15+ and supported
  older extension builds against this exact revision. Host fixture checks and
  API compilation do not prove Android's range/picker UI ran.

- `scripts/test-pdf-word-range-files.py` drives Android Files on the explicitly
  confirmed, pinned disposable Android 15 emulator using the matching GitHub
  debug/test APKs built with
  `./gradlew :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest
  -PfastsearchApplicationId=com.callcraftstudio.anything.pdfdocx.fresh`. It requires `adb`,
  `python-docx`, a new local evidence directory, and the arguments
  `--serial emulator-5554 --confirm confirmed-disposable-docx-files-guest --evidence ./new-proof
  --app-sha256 APP_APK_HASH --test-sha256 TEST_APK_HASH`. Installed APK hashes
  must match the exact artifacts.
  The probe selects pages 2–3 from a synthetic four-page document through stock
  Files, records the platform's actual extraction order, exercises edit/cancel/
  restore and save/cancel, and saves the corrected copy. The host pulls the
  original and output and independently verifies exact order, a physical page
  break, excluded-page markers, NFC Bangla text, editability, and original
  bytes. Use `--verify-only ORIGINAL_PDF SAVED_DOCX` for offline evidence.
  The host regression reuses that readback gate and rejects uncorrected
  spatial order. Neither host success nor compilation is a device result.

## Primary references
- [Microsoft: Opening PDFs in Word](https://support.microsoft.com/en-gb/word/opening-pdfs-in-word?ver=15)
- [Adobe: OCR for scanned PDFs](https://helpx.adobe.com/acrobat/desktop/create-documents/scan-documents-to-pdfs/recognize-text.html)
- [Microsoft: Structure of a WordprocessingML document](https://learn.microsoft.com/en-us/office/open-xml/word/structure-of-a-wordprocessingml-document)
- [Android: PdfRenderer.Page.getTextContents](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer.Page#getTextContents())
- [Android: PdfRendererPreV](https://developer.android.com/reference/android/graphics/pdf/PdfRendererPreV)
- [Android source: Optional geometry in platform extraction](https://android.googlesource.com/platform/packages/providers/MediaProvider/%2B/26bdd2a6d41f748a790f4bba04b524ad99c9b907/pdf/framework/java/android/graphics/pdf/PdfProcessor.java)
- [PdfBox-Android dependency evaluated](https://github.com/TomRoush/PdfBox-Android), [Apache PDFBox security model](https://pdfbox.apache.org/security.html). The older port isn't added.
