# Modern Anki Basic deck import

The regular app keeps the already verified compatible-only import. Modern import is integrated into the standard app but remains off by default pending the Android release gate. The opt-in debug verification build has its own package and Study database and an isolated decode service. The lab flag cannot produce a release or replace the regular app. Both select the same importer, limits, and transaction code. Modern import requires Android 11 or newer for its descriptor access-mode audit; the older-compatible file format remains available on earlier supported Android versions.

## Scope

Enabled builds: Study → a deck → Import cards → Anki Basic deck (.apkg). Use an official Anki Deck Package with one normal, plain Basic front/back deck and **Include media off**. Basic compatible packages still work in the test build. Source media, HTML, other/custom note types, settings, templates, tags, deck names and review history are not migrated. New cards start fresh. Exact duplicates are skipped; existing text, identity and review history are never replaced. Invalid input yields no card preview and no write.

The app snapshots the granted local source read-only, verifies the strict APKG envelope and uses only the declared metadata-v3 collection in the isolated reader. The decoder rejects legacy/dummy fallback, unexpected members and sidecars, numbered media or nonempty modern media maps, and verifies member CRCs. It accepts a single bounded RFC 8878 Zstandard frame, caps both window and actual decompressed bytes at 16 MiB, and does not start JNI decoding for unsupported frame structure. The official modern fixture has no declared total output length; the streaming output cap is therefore always enforced. The v18 parser traverses data records and does not open or execute external SQLite, SQL, templates, or JavaScript.

The isolated manifest entry is non-exported. The service validates the caller and descriptor type, access and separate inode. Neither file has a retained directory entry during parsing. It writes at most 2 MiB of bounded TSV to the sole empty return descriptor; there is no network code or direct access to the Study database. The main process retains the existing explicit native confirmation and atomic exact-pair transaction, and independently decodes and verifies the row count in that return. This matches Android's policy for isolated app file descriptors: an already-open app file may be handed over Binder, while the isolated service cannot open private app files itself ([Android 15 SELinux policy](https://android.googlesource.com/platform/system/sepolicy/+/refs/tags/android-15.0.0_r1/private/isolated_app_all.te)).

## Build and verify

```sh
./gradlew -PfastsearchModernAnkiLab=true \
  -PfastsearchApplicationId=com.callcraftstudio.anything.ankimodern.fresh \
  -PfastsearchAnkiZstdSource=/path/to/zstd-jni-v1.6.0-1-source.tar.gz \
  :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest
```

The published Zstd JNI 1.6.0-1 AAR requires compileSdk 37 and cannot be used unchanged in this compileSdk 36 app. Build the exact patched upstream tag instead, using Python 3.12+, Android SDK 36, pinned NDK 28.2.13676358 and a complete JDK. Both the official source archive and the compile-only annotations are SHA-256 pinned in `scripts/build-anki-zstd-source.py`; the flag accepts the archive, not a replacement AAR or an unverified binary. The script compiles the unmodified Android Java and C source against SDK 36 and NDK API 26, and builds no desktop or Java 22 code.

The offline OCR AAR may be packaged alongside modern Anki. The tested AARs have no overlapping Java classes, ABI-qualified native library names, asset paths or manifest components. OCR’s 32-bit native library exclusions do not apply to Zstd. Run both Android acceptance probes on the combined package before enabling it.

The source archive is [Zstd JNI v1.6.0-1](https://github.com/luben/zstd-jni/tree/v1.6.0-1), SHA-256:
`6399e98d9c3cb5359ffd41f39b57113d6ed145a674bf12f8a6961820f02b5db9`. The artifact carries no Android app component or permission. The opt-in packages include the upstream [wrapper](https://github.com/luben/zstd-jni/blob/v1.6.0-1/LICENSE) (BSD-2-Clause) and [native library](https://github.com/luben/zstd-jni/blob/v1.6.0-1/src/main/native/LICENSE) (BSD-3-Clause) license notices.

After the runtime gate below passes, the standard package can be assembled with `-PfastsearchEnableModernAnki=true -PfastsearchAnkiZstdSource=/path/to/source.tar.gz :app:assembleGithubRelease`. This is not authorization to publish or install; check the actual release signing identity separately. In its absence only test-signed artifacts are possible.

Build-signing inspection and stock Files testing must run on a fresh, offline, isolated Android 15 guest (see [compatibility QA](ANKI-STOCK-FILES-QA.md) for pinned fingerprint and restrictions). This dedicated runner option is deliberately incompatible with production package IDs:

```sh
adb -s "$LAB_SERIAL" shell am instrument -w -r -e emulatorShared true -e modernAnkiLab true \
  com.callcraftstudio.anything.ankimodern.fresh.test/dev.fastsearch.android.StudyAnkiFilesProbe
```

Required Android result: picker and preview cancellation, one modern Bengali card explicitly committed, repeat/cross-format dedupe, identical prior reviewed card and event after reopening, exact source file preservation and a synthetically truncated modern frame refused without a preview or transaction. Unavailable binding must fail closed. The runner will not touch a preexisting Study database.

## Evidence from cloud

- 25 host tests used the pinned desktop JNI jar, which is a platform counterpart rather than the Android native artifact. The host process selected the base JNI classes, not the newer desktop-only FFM variants.
- 138 passive SQLite-v18/strict protobuf checks and 24 Zstandard framing cases. 26 unchanged-envelope and 331 compatible-import host regressions passed.
- The SDK36-built dependency passed AGP dependency metadata checking, and all four ABI ELF Android libraries passed static 16 KiB load alignment. Run the complete signed APK plus separate stock Files instrumentation before production enablement.
- Do not enable in regular builds until on-device transaction and preservation tests, ABI/API/low-memory coverage, and dependency security review pass. No phone or user data is needed for the gate.
