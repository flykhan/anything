# Local video compatibility: audit and test gate

## What this change does (and does not do)

The filename/intent map in `VideoFormats` keeps the Videos category and outgoing content-URI media type aligned for the listed unambiguous extensions. For example, a .m2ts recording is categorized under Videos and offered to an external player as MPEG transport stream. A device’s existing `video/*` aliases are retained when available, with filename-based fallbacks when missing or nonvideo. The previous `video/x-matroska` override remains; the MIME is an intent-routing hint, not a declaration of installed decoder support. [AOSP MIME mapping](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/mime/java-res/android.mime.types)

The existing local player is Android `MediaPlayer`, with a `SurfaceView`. It binds to an already opened parcel file descriptor and closes it with the preview. Its error state leaves a user-selected **Open in another app** action; never transfer a file automatically, infer a codec from its extension, or rewrite/transcode the input to get a successful result. This patch changes no player controls, decoder, seek behavior, storage permissions, picker, network permission, or native dependencies.

### Dispatch issues beyond this change

- `.ts` means TypeScript or MPEG transport stream. Preserve the existing byte check (four synchronization markers at 188/192/204-byte cadence); keep normal source text preview until the bytes qualify. This remains a heuristic, not content authentication. The Videos category already includes ambiguous .ts names; this change preserves that legacy behavior. `.mts` is also ambiguous ([TypeScript ES module source](https://www.typescriptlang.org/docs/handbook/release-notes/typescript-4-7.html) or AVCHD); do not add it to the unambiguous map. The existing viewer treats .mts as video solely by extension; applying the same small-byte disambiguation there would be a separate follow-up, with syntax/editor checks.
- The incoming preview gate can reject a genuine .ts early if the provider uses `video/mp2t` and Android's filename MIME is `video/mp2ts`, or vice versa. Allow both precise aliases as intake hints for .ts, then keep the same bounded byte check before dispatch. Do not treat a provider MIME assertion as proof or classify all .ts as video. Test source code and real 188/192-byte samples with both hints; retain generic MIME compatibility and reject unrelated hints.
- A later viewer change can retain a confirmed transport-stream state across playback failure to choose the explicit external-player intent MIME. If capability lookup is empty, retry a matching family wildcard only for explicit external Open, with existing URI grant/self/installer exclusions, not for sharing or incoming type decisions. Keep the chooser cancellation and no-handler states. The current code does not perform this retry.
- Lossless trim/append have separate, stricter codec/payload constraints. A successful preview is not permission/eligibility to edit or export that media, and adding extractor coverage must not change the edit gate.

## Representative local playback matrix

These are test expectations/risk levels, not support promises:

| Container and sample tracks | Platform preview expectation | Optional Media3 goal or fallback |
| --- | --- | --- |
| MP4 / AVC + AAC | Baseline positive on Android 8+ with a conforming profile, resolution and bitrate | No regression; preserve hardware decode |
| MP4 / HEVC + AAC | Device profile/level matters; verify Main and independently 10-bit/HDR | Uses device decoder, not a universal HEVC fix |
| MKV / AVC + AAC or AVC + AAC + SRT | Matroska is documented for selected codecs; player need not expose all embedded subtitle types | Matroska extractor; exercise subtitle selection and A/V continuity |
| WebM / VP9 + Opus | Valid test; test device-specific profiles, resolution, and audio independently | WebM extractor; no guarantee of VP9 profile/level performance |
| MKV / 10-bit AV1 + Opus | Not universal; Android 14 mandates AV1 encode/decode but material and device performance vary | Test platform AV1 capabilities, fallback if limited |
| MOV / AVC + AAC | Try on target hardware; QuickTime is not promised generally by the platform table | Media3 MP4 sniffer recognizes the QuickTime brand; independently screen MOV flavors |
| MOV / ProRes + PCM | Intentionally difficult negative/fallback, not just another MP4 | External player if no supported ProRes track |
| AVI / MPEG-4 + MP3; MJPEG + PCM | Platform table does not promise AVI; try and measure | AndroidX source contains AviExtractor but handles a defined subset of AVI compression/audio IDs; still needs corresponding Android decoders |
| TS / AVC + AAC; M2TS / AVC + AAC | Android documents a TS subset and nonseekable case; test a real 192-byte stream separately | Progressive MPEG-TS extractor; 192-byte framing and streams missing AUD/IDR must be measured rather than claimed |
| MPG / MPEG-2 + MP2 | Device variation; no universal support | Progressive MPEG-PS extraction supported; sample decoders still required |
| Invalid MP4; TypeScript named .ts | Graceful media error or correct text, respectively | Never silently accept bad media or turn code into video |

References: [Android platform formats](https://developer.android.com/media/platform/supported-formats), [Media3 progressive/sample formats](https://developer.android.com/media/media3/exoplayer/supported-formats), [AndroidX default extractor source](https://github.com/androidx/media/blob/release/libraries/extractor/src/main/java/androidx/media3/extractor/DefaultExtractorsFactory.java), [QuickTime recognition in the AndroidX MP4 sniffer](https://github.com/androidx/media/blob/release/libraries/extractor/src/main/java/androidx/media3/extractor/mp4/Sniffer.java), [AVI identifiers actually recognized by Media3 source](https://github.com/androidx/media/blob/release/libraries/extractor/src/main/java/androidx/media3/extractor/avi/StreamFormatChunk.java), [Media3 MPEG-TS and seek troubleshooting](https://developer.android.com/media/media3/exoplayer/troubleshooting).

## Recommendation

1. Keep the platform-only player and explicit fallback as the small default. Run the fixture matrix on API 26 and an arm64 Android 15/16 device; emulator decode establishes basic flow, not thermal or hardware-decoder performance.
2. If the baseline objective demonstrates meaningful gaps, prototype **opt-in Media3 ExoPlayer without bundled software extensions** as a separate test build. Pin matching exact AndroidX modules; use its progressive source only for already granted local content. Preserve descriptor ownership/expiry, lifecycle, audio focus, local-only operation, file ownership and user cancellation. Use a custom Media3 DataSource restricted to the existing authorized descriptor (duplicate/close deterministically, implement bounded positional reads and reject foreign URIs); do not reopen a raw path or enable HTTP as a fallback just because the main app has browser capability. No HLS/DASH/network modules are needed for these local files. Compare the packaged ABI APKs and method counts from equivalent builds. The baseline Media3 code is Apache-2.0 and uses platform sample decoders; its extractor/OEM-independent parsing can help while the hardware remains unchanged. [AndroidX source and license](https://github.com/androidx/media)
3. Do not bundle libVLC or FFmpeg to claim universal playback. libVLC can broaden software decoding and demuxing, but brings ABI-specific native code and codec/module licensing review, source/notices/relinking obligations as applicable to the exact build, security patch ownership, larger APKs, and variable energy/performance. The standalone VLC app APK is not the libVLC dependency delta. No exact libVLC library bytes, installed size, or 16 KiB support was verified. Only reconsider as a clearly separate opt-in build after provenance, license/patent review, exact arm64/x86_64 ELF LOAD alignment, APK ZIP alignment, a real 16 KiB boot, and ABI-specific APK/download size measurements. [VideoLAN libVLC](https://images.videolan.org/vlc/libvlc.html) · [VideoLAN Android source](https://github.com/videolan/vlc-android) · [Android 16 KiB requirements](https://developer.android.com/guide/practices/page-sizes)
4. Don't add automatic transcoding for previews. Turning a supported container into another container without re-encoding is only safe if target tracks are supported by the target muxer and the output is explicitly chosen. Re-encoding a legacy stream needs decoders **and** encoders, CPU/thermal/disk budget, potential quality/HDR/subtitle loss, cancellation and verification. It is a dedicated edit/export feature, not a fallback catch block. The desktop fixture generator's FFmpeg encoders are host tools only, and not part of the app.

## Reproducible evidence / follow-up

```sh
python3 scripts/check-video-fixtures.py /path/to/generated/fixtures --extras /path/to/extras
```

The first folder is the 01–10 synthetic player fixtures. For the optional extras in a **new empty** folder, with `src` pointing to that set's `01-avc-aac.mp4`:

```sh
ffmpeg -n -v error -i "$src" -c copy 11-avc-aac.mov
ffmpeg -n -v error -i "$src" -c copy -mpegts_m2ts_mode 1 -f mpegts 12-avc-aac.m2ts
ffmpeg -n -v error -i "$src" -c:v mpeg2video -threads 1 -c:a mp2 13-legacy-mpeg2.mpg
ffmpeg -n -v error -i "$src" -c:v mjpeg -threads 1 -c:a pcm_s16le 14-mjpeg-pcm.avi
printf 'export const label: string = "TypeScript preview";\n' > 15-typescript.ts
ffmpeg -n -v error -i "$src" -c:v libx264 -threads 1 -profile:v baseline -pix_fmt yuv420p -c:a copy 16-avc-baseline-aac.mp4
```

The original host matrix used FFmpeg 7.1.5 with libx264, libx265, libvpx, libaom, libopus, and libmp3lame; some FFmpeg builds leave out external/GPL encoders. The verification script needs only Python and FFprobe and is shell-neutral. Every fixture is generated; no user video or third-party binary is committed. Host tracks and packet cadence are not Android playback proof.

On the exact APK/device, record app build, Android API, codec/profile/pixel format/resolution/bitrate, rendering result (black vs first frame), audio track/result, estimated time to first frame and dropped frames/rebuffering when observable, seek supported vs disabled for genuinely nonseekable media, seek time/error, A/V sync, background/resume, and explicit external chooser availability. Exercise internal, root grant, incoming seekable, and bounded incoming pipe; reject revoked grants and no-provider cases. Measure cold/warm startup and ±10 s/scrub separately, across several repeats before quoting smoothness. Include downloaded longer videos and 1080p/4K stress cases as optional hardware tests rather than success criteria for every phone.
