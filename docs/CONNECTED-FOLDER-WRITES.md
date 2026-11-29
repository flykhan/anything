# Connected folder edits (session only)

Tools → Connected folders opens the Android Storage Access Framework for only
the specific location picked. Saved folders still persist **read only**.
Choose **Allow edits…** and reselect the **same** folder to use a write grant
only in this browser session. Another provider/folder, a read-only or revoked
grant, and unsupported capabilities are not accepted for writes. No new app
permissions, Drive authentication, API client, or unrelated storage scope.

- **New folder…** creates an empty directory after an explicit name/confirmation.
- **Save copy here…** takes one regular local file (up to 8 MiB) from Android's
  trusted Files picker. Review the source/destination and choose Save copy
  before any provider writes. A new result must be visible within the selected
  folder, newly created and empty before streaming; it is read back byte for
  byte. No overwrite, source edit, batch, or background sync.
- **Edit as copy…** works with ordinary provider files advertised as
  `text/plain`, nonvirtual and complete, with a known size up to 128 KiB.
  Valid UTF-8 is read without modifying the source. **Review copy…** opens a
  separate name-and-save confirmation; cancel returns to the in-memory draft.
  **Save revised copy** rechecks the live grant and the original's SHA-256,
  then creates and verifies a new file in the same folder. Canceling or closing
  the editor leaves no draft file on disk. Native Docs/Sheets, HTML, PDF and
  other MIME types aren't editable here; the original is never overwritten.
- **Rename…** in a file’s details (or long press a supported file/folder)
  asks for a new name and updates metadata only. Providers may return a new
  ID; the result is verified in its parent. Rename back through the same
  confirmation if the provider still permits it and the old name is free.
  No automatic rollback, delete, move, or retry.
- Provider-native/virtual files are never edited or streamed by these actions.
  Incomplete or ambiguous listings and candidate name collisions stop before
  mutation. If a provider fails after an attempted write, Android cannot
  guarantee atomic rollback through SAF. The UI tells the user to refresh and
  check for an incomplete item before retrying. It never deletes an uncertain
  result or promises that a cloud sync completed.

## Save a local copy without changing the provider

On Android 8.1 or newer, open an eligible file’s details and choose **Save local copy…**.
On Android 8.0, the details explain that the provider’s app can save a copy instead.
Anything requires the precise file revision timestamps that Android 8.1 supplies rather
than relying on seconds-only identity checks.
Review which file will be read, then choose a location in Android Files.
Anything opens with a Downloads hint and accepts only a trusted local system
provider. **Allow edits** is not required. The file must have a verified regular
descriptor with a known size at most 8 MiB. Partial items, virtual documents,
provider pipes and size changes are not copied. Native documents can instead
be opened or exported in the provider’s own app.

The source is read once under its exact read grant into a bounded, in-memory
snapshot. Android creates a new local document, adding a suffix if needed.
Anything refuses a nonempty, linked, nonregular or same-document output. It
reads the new bytes back and checks the file still corresponds to the local
URI returned by Files. Confirmation shows the actual name Files chose. Use **Show in Anything
Files** only when Anything could independently verify the exact shared-storage
identity; opaque destinations still show their filename and Android Files
guidance. This navigates to the saved file, not a search by name, and never
opens the content by itself.
Canceling before the local picker commits creates nothing. A failure after
the picker creates the document may leave an empty or partial local copy;
the source is untouched. Check that new file before retrying. There is no sync,
automatic opening or assumption that a provider URI maps to a file path.

Verification: `scripts/test-connected-local-copy.sh` runs the bounded copy
policy tests. `CloudDocumentsProbe` verifies an app-private Android file
descriptor and no overwrite. `ConnectedEditFilesProbe` exercises the stock
Android picker and local-copy cancellation from a synthetic read-only provider,
in addition to its existing provider-write checks. Compile alone does not
test the picker, completed local SAF copy, or OEM implementations.

References: [Android SAF guide](https://developer.android.com/training/data-storage/shared/documents-files),
[document capability flags](https://developer.android.com/reference/android/provider/DocumentsContract.Document),
[create/rename contracts](https://developer.android.com/reference/android/provider/DocumentsContract).

Synthetic backend probes exercise the exact create/copy/rename business-logic
entry points used by Connected folders while avoiding real provider calls.
The Android instrumentation probe additionally covers intent and cursor shape:
`adb shell am instrument -w <isolated.package>.test/dev.fastsearch.android.CloudDocumentsProbe`.
For host checking after compiling app and test Java sources against an
Android SDK, run `bash scripts/test-connected-folder-mutations.sh <classes> <android.jar>`.
The host uses URI stubs and does not test actual grants or resolver behavior.
Real Android SAF permission/grant behavior, stock picker lifecycle, Drive or
other provider support/latency/conflict behavior, and device UI still require
separate runtime checks with synthetic or specifically authorized files.


### Revised-copy workflow probe

`bash scripts/test-provider-text-draft.sh` checks UTF-8/BOM round trips,
size/format mismatches, cancellation, changed data and multibyte limits on host.
The test APK alone declares `ConnectedEditFixtureProvider`. Its only exposed
content is an immutable synthetic text fixture and a new empty slot; the original
cannot open in write mode. On the pinned disposable Android 15 image, with
fresh test installs under `com.callcraftstudio.anything.connectededit.fresh`,
run:

`adb shell am instrument -w -e syntheticProvider true com.callcraftstudio.anything.connectededit.fresh.test/dev.fastsearch.android.ConnectedEditFilesProbe`

This separately drives stock Android picker selection/reselection, verifies
read-only access before edit authorization, edits in the actual UI, checks the
original and absence of a new file before confirmation, cancels without writing,
then saves and independently reads the original and revised files. It tests the
Android framework with a separate synthetic provider, not Google Drive or a
general provider certification.
