# Local photo editor

Open a local JPEG, PNG or WebP in the full file viewer and tap **Edit image**.
Edits preview automatically. **Original** compares against the source, and the
editor supports undo, redo, and reset until it closes.

* **Crop & rotate** has moveable edges and corners, a four-edge alternative
  with native sliders, centered 1:1, 4:3, 3:4 and 16:9 starting frames,
  90-degree rotation, horizontal/vertical flip and ±25° straightening.
  The ratio buttons set starting frames rather than locking an aspect ratio.
  Straightening zooms just enough to prevent empty corners for opaque inputs.
* **Adjust** has brightness, contrast, saturation, and warmth, with natural,
  vivid, and black-and-white presets. Each slider drag creates one undo step.
* **Export** preserves the current aspect ratio, lets you set a longest-edge
  limit or use Best fit, and saves PNG, JPEG or WebP. JPEG and WebP allow
  selectable lossy quality. PNG and WebP preserve transparency; JPEG fills
  transparency with white. The decoded output's file type and dimensions are
  checked before publish.

**Save copy** creates a distinct file in Downloads. Neither the source nor
earlier copies are replaced. A dirty draft prompts before closing. This
editor never gives a network service the image and never copies original
metadata such as location. Animation and painting/markup are not supported.

Encoded input is limited to 64 MiB, 16,384 pixels per side and 100 MP declared
source size. Android's bounds-only read and sampled decode cap decoded and
output bitmaps to 6 MP and 4,096 pixels per side. Displayed previews use at most
640 pixels on their longest side. High-resolution inputs are downsampled when
needed; no upscaling is offered. Android-supported EXIF orientation is
normalized to pixels. The output is sRGB. PNG preserves rendered pixel values,
not the original encoded bytes. Android 10+ publishes a new app-owned pending
Downloads entry after encoding; Android 8–9 uses existing storage access and
exclusively creates a new numbered file.

Primary API references: [sampled bitmap decoding](https://developer.android.com/topic/performance/graphics/load-bitmap),
[encoder formats](https://developer.android.com/reference/android/graphics/Bitmap.CompressFormat),
[shared media and pending writes](https://developer.android.com/training/data-storage/shared/media).

## Verification

Run the pure test:
```sh
javac --release 8 -d /tmp/anything-image-test \
  app/src/{main,test}/java/dev/fastsearch/android/ImageEditPlan*.java
java -cp /tmp/anything-image-test dev.fastsearch.android.ImageEditPlanTest
```

The real viewer/editor instrumentation checks local fixtures, output pixels,
the actual viewer entry, crop and automatic preview, undo/redo, and comparing
the original. Run on authorized disposable Android profiles only, with
existing shared-write access granted on Android 8–9. Include
`-e downloads true` for a new, uniquely named synthetic copy, independent PNG
readback, and source-byte comparison. Omitting it tests the three native
encoders and reaches, but does not tap, Save copy:
```sh
adb shell am instrument -w -e downloads true \
  <test-package>/dev.fastsearch.android.ImageEditorProbe
```

Manual device QA: open a static photo through the full viewer; drag off-center
crop handles and try Adjust edges, rotate and flip, straighten, move each
color slider, compare and restore, test reset and undo, and export a resized
PNG plus a JPEG. Independently verify visible crop and colors, final
dimensions/MIME, and unchanged source. Try landscape, a large font, and TalkBack.
Runtime success cannot be inferred from compilation or pure geometry tests.
