# Deletion and the search index

Deleting from Anything is permanent. Files by Google normally moves a file to
[Trash](https://support.google.com/files/answer/10607740); timing that action is not a benchmark
for permanent deletion.

- Android 8 introduced SDCardFS for shared storage. Android 10 introduced scoped storage.
  Android 11 replaced SDCardFS with a FUSE/MediaProvider layer for modern shared storage
  and supports [batched MediaStore delete requests](https://developer.android.com/reference/android/provider/MediaStore#createDeleteRequest(android.content.ContentResolver,java.util.Collection%3Candroid.net.Uri%3E)).
  [AOSP explains](https://source.android.com/docs/core/storage/scoped) why the storage
  layer can affect directory-tree deletes. Android 12's [FUSE passthrough](https://source.android.com/docs/core/storage/fuse-passthrough)
  is device-dependent. The [Android 17 change summary](https://developer.android.com/about/versions/17/summary)
  does not document a replacement general-purpose file deletion API.
- Anything keeps the user's confirmation and identity checks. An ordinary path is
  written only with existing access. Protected root-only paths, recursive folders,
  ambiguous errors and partially completed operations keep targeted reconciliation.
  A file that reappears at the same path is checked normally, never hidden as deleted.
- After a complete, acknowledged regular-file deletion, accessible paths are checked
  directly. The index commits only affected file records and, when necessary, parent
  metadata, then publishes the new snapshot. Thumbnail housekeeping does not block
  publication of the new index snapshot.
- In debug tests, filter logcat to `AnythingDelete` to see storage and index times
  separately (`storageUs` and `indexUs`). These measure the actual worker and committed
  index, not the Android confirmation UI, media-provider consent, or how soon MainActivity
  redraws. `OperationUpdateProbe` uses only its own private synthetic fixtures and
  verifies that deletion reaches the saved index, recreated files are kept, and the
  targeted operation skips unrelated data. No Android API guarantees millisecond file
  removal across devices or providers.
