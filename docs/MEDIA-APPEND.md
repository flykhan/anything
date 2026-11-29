# Append a second video clip

Open a directly readable local MP4 or M4V from Anything Files, then select **More file actions → Append video clip**. Choose a sibling, review its position after the original, and tap **Save copy**. Anything creates **Original - joined.mp4** beside the two source clips. An existing output is never replaced.

This is a narrow **encoded copy**, not a converter. It accepts only two single-track H.264 video files with matching codec configuration, dimensions, orientation and verified frame timing. Both need their own IDR first frame. No audio or extra tracks are dropped; clips containing them are not eligible. Reordered composition timing, edit lists, fragmented containers, multiple sample descriptions, variable or non-integral frame spacing, and in-band parameter-set changes are rejected. A 25 fps clip can have an exact 40 ms frame step. A pair with clock-rounding differences is rejected rather than silently shifted.

On save, Anything stages an exclusive new file, checks the sources again, and verifies an ordered SHA-256 over encoded sample lengths, timestamps, flags and payloads, plus codec configuration and exact duration. Only a fully verified copy qualifies for atomic, no-overwrite publish. If a shared filesystem refuses the native no-replace operation, the action fails without replacing anything. The container and general metadata are not bit-for-bit copies; no frame is re-encoded. No transcoding, audio attachment, mixed-codec joining, archive editing, or cross-folder picker is provided.

[Android MediaMuxer](https://developer.android.com/reference/android/media/MediaMuxer) documents how the final sample duration is specified for MP4. The implementation also re-extracts the result before saving.

## Verification

Host: `MediaAppendRulesTest` covers invalid clock, missing/false IDR, mixed VCL slices, in-band SPS/PPS, and a changed packet/time/flag/digest. The Android instrumentation uses only uniquely named synthetic app-cache files on the pinned disposable API 35 image.

```sh
./gradlew -PfastsearchApplicationId=com.callcraftstudio.anything.mediaappend.fresh :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest
adb -s <disposable-emulator> shell am instrument -w -e emulatorShared true com.callcraftstudio.anything.mediaappend.fresh.test/dev.fastsearch.android.MediaAppendProbe
```

The same guarded disposable package also has `MediaAppendUiProbe`. It uses the actual file viewer menu and sibling chooser, observes incompatible refusal and canceled review, saves one new sibling, and tries that exact name a second time. It independently re-extracts all 24 encoded packets (bytes, order, timestamps, and sync flags), checks the 960 ms length, and decodes marker frames on both sides of the 480 ms seam.

```sh
adb -s <disposable-emulator> shell am instrument -w -e emulatorShared true com.callcraftstudio.anything.mediaappend.fresh.test/dev.fastsearch.android.MediaAppendUiProbe
```

The probe only writes synthetic cache files. A successful run would verify app-private storage on the pinned Android 15 image, not shared-storage no-replace behavior, device/codecs, other shapes of timelines, or audio/video joining. A source compile or ffprobe on only the fixture inputs does not establish runtime acceptance.
