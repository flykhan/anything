# Scanner PDF export

The existing Save PDF copy action writes the private staging file one page at a
time. The previous Android PdfDocument path held the full set of tuned bitmaps
and native page resources until final write. Full decoded pixels are now released
after each page; the cross-reference catalog grows by only a handful of offsets
per page. Browse-time thumbnails, copied scan sources, and user-selected marks
are separate resources managed by the scanner workspace.

A sampled source keeps its original export dimensions; JPEG pre-existing input
does not get an extra JPEG re-encode. The PDF stores lossless RGB or Gray channel
data with Flate and row predictors. Paper size (Letter), margins, physical mark
placement and opacity, rotation, crop, black and white filter, grayscale, contrast
and perspective adjustments remain in the existing scanner path. This is still
a raster PDF, not an OCR text layer or vector conversion. Color is normalized to
sRGB by Android bitmap reads, not preserved as a source ICC profile.

A 64 MiB completed PDF budget is enforced during every stream write. High-entropy
photos can reach that before the draft page limit, in which case the app reports
that the user should save smaller batches; it does not reduce quality silently.
The scanner still publishes only a verified stage using its separate new-copy
workflow. Canceled, oversized or failed staging files are deleted. Neither
snapshot import nor the original source files are modified here.

Validate with `bash scripts/test-scan-streaming-pdf.sh` (JDK, Poppler and Pillow).
Its fixture writes 100 pages under a 12 MiB Java heap cap and checks all four
turns, exact orientation colors, paper size, transparency, mark opacity,
cross-reference byte offsets and a mid-page cancellation. Android staging
additionally reopens the result using PdfRenderer and verifies declared page
count and each page’s Letter dimensions. The Android integration probe renders
synthetic pages for pixel checks, including a longer real scan stage when the
scanner workspace is configured above the previous 12-page limit.

Format and platform references:
* [ISO 32000-1, hosted by Adobe](https://opensource.adobe.com/dc-acrobat-sdk-docs/standards/pdfstandards/pdf/PDF32000_2008.pdf),
  sections 7.5 (cross-references), 7.4.4 (Flate), 8.9 (images), and 11.6 (masks).
* [Android PdfRenderer](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer)
* [Android Bitmap#getPixels](https://developer.android.com/reference/android/graphics/Bitmap#getPixels(int%5B%5D,int,int,int,int,int,int))
