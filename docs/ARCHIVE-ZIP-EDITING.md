# Editing a file inside a ZIP

For a directly accessible ordinary ZIP opened locally, open a supported text
member and choose **Edit text in ZIP**. **Save revised copy** writes a verified
` - edited.zip` beside the original. An existing copy is never overwritten.
The original is not replaced and serves as the untouched original. Android 15
shared storage does not promise atomic exchange; in-place replacement with
automatic backup is not offered. If a copy fails after exclusive creation,
an incomplete copy may remain under the reported name; the original stays
unchanged. No member is extracted by this workflow.

`ZipTextEditStage` can prepare two outputs from an open ZIP: a verified
byte-for-byte backup and a verified edited archive. The original is read-only.
Untouched member records, compressed data, comments and recognized metadata
are copied without recompression. Central-directory offsets are relocated
as necessary; only the selected member gets new data, size and CRC.
Its original compression method is retained. This changes neither the quality
nor the bytes of other media in the archive. In the staged copy, every
member is checked against its CRC; the edited member is also compared against
its exact supplied bytes. The backup and staged copy receive independent
SHA-256 receipts.

Scope is one existing UTF-8 text member (128 KiB), in an ordinary single-volume
ZIP (128 MiB compressed, 256 MiB expanded, 2,000 entries). Encryption, ZIP64,
extra record types the parser cannot prove safe, split ZIPs, common ZIP/APK/JAR signatures,
unsafe names, duplicate names, unsupported methods, symlinks, and checksum
failures are rejected. No member names are written as filesystem paths.
A standalone format such as APK, EPUB, or OOXML should never be treated as
a generic writable ZIP merely because the container looks like ZIP. RAR, 7z,
nested archive writeback and binary editor workflows are not included.

Before enabling in-place Save with a separate backup:

- Accept writes only to an ordinary `.zip` whose parent and archived inode
  were verified, never implicitly to a URI read grant, nested preview, or a
  privileged root-only path. Disallow signed document/package layouts.
- Create uncrowded staging files securely in the same directory, but never
  honor an entry-derived path. Bound disk usage and fail closed on lack of
  room, permission loss, cancellation or unsupported filesystem semantics.
- Before replacing the path, revalidate the original file and parent identity
  against the opened descriptors, compare state and content, and durably
  publish a unique, verified backup next to the original without clobbering
  another backup. Use a filesystem-supported transaction that cannot discard
  another writer's bytes during a race. A check followed by an unconditional
  rename is not a compare-and-swap; do not use it as if it were. Test explicit
  backup recovery after an interruption. If the required guarantees cannot
  be made, refuse to overwrite and offer a verified copy under a new name.
- Retain original newline convention and BOM when saving UTF-8 text. After
  success update the index and invalidate stale archive views. Give the user
  the actual backup filename in the save result.

Host regression checks use only temporary, synthetic ZIPs.

## ZIP workspace (private editing with backups)

Open **Sidebar → ZIP workspace**, then **Import ZIP copy** in Android Files.
Choose a local ordinary ZIP. Anything only reads the selected source; it does
not keep its URI or request a write grant. Rename or deletion of the source
after import cannot touch the workspace. The workspace uses Android's private
no-backup directory, not external storage, and is erased if the app is
uninstalled or its storage is cleared. Export the versions you need.

1. Open the imported copy and choose an editable text member. There are no
   loose extracted files, and the folder structure remains in the ZIP.
2. Type the changes, then **Save with backup → Save**. The workspace keeps
   the exact previous archive in **Backups** before replacing the active
   copy. Only the selected member is changed. UTF-8 BOM and a consistent
   CRLF convention are retained.
3. **Backups → Restore** verifies the selected backup, confirms your choice,
   and makes another backup of the currently active archive before restoring.
   Backups stay available after reopening the app.
   On Android 10 and later you can also export a backup directly without
   restoring it or altering the current ZIP.
4. **Export copy to Downloads → Export copy** writes a newly named
   `Download/Anything/` item on Android 10 and later. Anything verifies the
   app-owned pending item's bytes before publishing it; no shared ZIP or
   existing destination is overwritten. Android 8–9 support private workspace
   operations, but do not offer this export action.

The workspace currently has limits of 24 imported copies and 20 retained
backups per copy. It does not silently delete user history to make room.
One ordinary ZIP must meet the format and size limits listed above.
If the filesystem cannot perform a durable same-directory rename, saving
fails instead of falling back to an unsafe overwrite. A late sync failure
reports uncertainty and asks you to reopen the workspace; the verified
backup was durably published first.

**Shared folders still use Save revised copy.** The private workspace has a
single app-owned writer, exclusive names, no writable grants, independent
SHA-256 checks, synced backup before atomically renaming over its private
active path, and no root route. It never replaces the source chosen in
Android Files. This deliberately does not promise identity-conditional
replacement of files in shared storage or cloud providers.
