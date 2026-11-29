# Compatible Anki APKG stock Files acceptance

Run only on the disposable, approved Android 15 x86_64 image
`Android/sdk_phone64_x86_64/emu64x:15/AE3A.240806.019/12368160:userdebug/test-keys`.
The probe performs no app-test work on a physical device, different OS build, stock app ID, or preexisting Study database.

Build the github debug app and test APK with the matching isolated application ID (do not install either over production):

```sh
./gradlew -PfastsearchApplicationId=com.callcraftstudio.anything.ankipackage.fresh \
  :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest
```

After reviewing the separate target and runner, install both only on the isolated guest. Substitute that guest's serial explicitly:

```sh
adb -s "$LAB_SERIAL" shell am instrument -w -r -e emulatorShared true \
  com.callcraftstudio.anything.ankipackage.fresh.test/dev.fastsearch.android.StudyAnkiFilesProbe
```

The runner validates the exact bound image, build/application/runner IDs, process identity, and fresh Study DB before staging a new pair of app-owned synthetic Downloads. It checks both pinned SHA-256s from the official exporter, stages no other documents, and uses the genuine local stock Files UI and native Review import dialog. The fixture name and a run-unique folder are verified before activation. First preference is a real tap on the filename text. If the provider navigation fails, it reopens that exact folder under the known emulated primary-storage root; it does not change Files preferences or substitute picker results. Its own generated MediaStore rows are the only rows it deletes.

Required observations: actual Files cancellation; compatible preview with the displayed limitations and no write before confirmation; review-dialog cancellation; confirmed append of the exact Bengali card; repeat import skipping both exact duplicates; modern rejection before a review dialog; new schedule only for the new card; exact existing reviewed card identity and review event after re-opening the DB; both original source byte streams unchanged. A failed phase reports how far the run got. The synthetic Study database is deliberately left in place; use another fresh lab installation if repeating.

The new probe targets the already implemented compatibility subset. It does not prove modern APKG import, collection backups, media, rich HTML or source schedule migration. A successful Java compile is not a completed guest run.
