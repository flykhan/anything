# PCM WAV Editor (separate candidate)

In the audio viewer, open **More file actions → Edit PCM WAV**.

- **Trim:** enter start and end in seconds, then **Save trimmed copy**.
- **Split:** enter a split point and save each part as its own new WAV. Leave the
  split point unchanged while saving both parts.
- **Merge:** choose one more local WAV to append after the first. Sample rate,
  channels, and sample width must match before saving.

The editor accepts regular, plain PCM RIFF WAV files: 8- or 16-bit integer
samples, mono or stereo, 8,000–192,000 Hz, up to 64 MiB per source. The output
copies the selected sample bytes, without resampling, mixing, or re-encoding.
It uses a new WAV header. Metadata chunks, tags, and cues do not come along.
Times snap to the nearest sample frame. Compressed WAV, float or extended
formats, other audio codecs, and video are not part of this editor.

Source descriptors open read-only. Inputs are captured into a bounded, app-private
workspace that is removed when the editor closes normally. Before offering the
system-local Files chooser, the app stages the output and checks its sample
bytes. Save writes only to a new empty local document; it syncs and reads back
the resulting bytes before reporting success. Canceling a picker or refusing
an existing nonempty file leaves the originals untouched. If storage or writing
fails after the picker created a copy, the chosen destination may contain an
empty or partial copy; the app never removes a document returned by a provider.

## Verification

- Run `scripts/test-pcm-wav-stage.sh` with Python 3 and Java 17 or newer. The
  independent Python WAV reader checks samples, trim rounding, split output,
  join order, odd RIFF padding, and unchanged originals. Malformed, incompatible,
  and canceled work is rejected.
- Instrumentation: `PcmWavEditorProbe` drives the actual viewer and editor
  controls with a synthetic WAV. It intercepts the picker and exercises
  cancellation. Its descriptor-level checks also verify exact output and protect
  existing input when presented as an output. It compiles as part of the
  Android test sources; actual device and provider end-to-end runs are required
  before claiming release verification.

A separate `PcmWavAcceptanceProbe` is reserved for the exact opted-in,
debuggable Android 15 disposable package
`com.callcraftstudio.anything.wavaccept.fresh` and its `.test` instrumentation.
Do not run it on a personal device or long-lived emulator. Runner:

```sh
adb shell am instrument -w -e emulatorShared true com.callcraftstudio.anything.wavaccept.fresh.test/dev.fastsearch.android.PcmWavAcceptanceProbe
```

It creates unique synthetic fixtures in app cache and in a random Downloads
subfolder through MediaStore, without requesting storage permissions. Trim,
both split saves and merge drive stock Files input/save actions. Exact stage
bytes, including RIFF header and sample order, are checked independently; the
editor must report its provider sync/readback for each successful save.
The test requires independently reopening all four results through the exact
grants. The two real saved split outputs are the first known-compatible pair:
part 1 is copied byte-for-byte into a private synthetic viewer input and part 2
must be selected from Files via its exact filename. The report distinguishes
filename touch injection, Files returning to Anything, and the editor actually
reading the second input. The two split sources must be byte-identical after
merge, and the incompatible fixture is tried only after the positive save and
readback. No picker result, URI grant or access to other folders is manufactured.
The cancel case proposes an existing synthetic
filename without committing. A separate descriptor-level check rejects the
existing nonempty synthetic destination; it does not fake a stock overwrite
dialog (Android's create-document flow does not overwrite). Cleanup is best
effort and a disposable emulator must discard any residue. Source compilation
does not prove runtime acceptance.

## Mix and convert

**Mix** combines two local PCM WAVs with identical sample rate, channels and bit depth. Both start together; the shorter input falls silent. A balance slider applies complementary gains, so full-scale inputs do not clip as a result of summing. The new WAV uses the longer timeline. Mixing changes samples; it is not a copy-only edit.

**Convert to AAC (M4A)** is a separate disclosed lossy operation performed with the device's Android AAC-LC encoder. It accepts 44.1 or 48 kHz PCM WAV, 8- or 16-bit, mono or stereo, at least 1024 frames and at most 10 minutes, within the existing 64 MiB input cap. Encoding occurs in a private workspace, checks the resulting codec, sample order/count and duration, then lets you explicitly save a new M4A through Android Files. It does not convert in place or retain tags. It requires an available Android encoder for the selected sample settings. In the unlikely event Files rejects or interrupts the write, the original is untouched; an incomplete destination may remain and should not be used.

The isolated stock-Files instrumented extension is PcmWavAcceptanceProbe with -e emulatorShared true -e audioTools true. It independently checks exact PCM mix samples and verifies the AAC codec, duration and destination bytes after saving.
