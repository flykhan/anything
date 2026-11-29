# Moving exact duplicates to Android Trash

Open **Cleaner → Exact duplicates**, choose extras while keeping at least one
file per group, then choose **Review cleanup → Move to Trash**.
The app shows the exact selected and keeper paths, even when filenames match.
**Move to Trash** authorizes the shown eligible copies. Cancel in the review
before the request goes to Android; once sent, closing the review does not
cancel the request. Android may show a separate confirmation, but users
should not expect one for every request. Declining it, when shown, does not
authorize other cleanup. Up to
32 copies can be rechecked at a time, with a 128 MiB total read limit per
recheck. A partially checked selection does not authorize unchecked copies.
The app makes at most one Android request for each explicit press.

**Available on Android 11 and later for eligible MediaStore-indexed photos,
videos or audio in public shared media folders.** Android must expose an exact
typed-volume row and an ordinary readable file descriptor for the same
physical file. Unknown, unindexed, .nomedia, hidden, favorited, backup,
protected, app-private, ambiguous and inaccessible files remain review-only.
The app does not add a permission, force rescanning, write to the provider
directly, trash a keeper, invoke root, or fall back to permanent deletion.
Provider redaction or a virtual descriptor that obscures file identity is
unsupported.

The checks repeat SHA-256 verification of the target and its keeper, then
match the target's canonical path, size, exact typed MediaStore URI, volume
database version and row generation. The MediaStore descriptor must also
match the opened local file's device, inode, nanosecond revision, size and
link count. Every previously displayed eligible copy is checked again just
before one short-lived system request. A changed copy or keeper aborts that
request rather than silently changing the selection. Android's request flow
is not an app-level lock against writes by other applications.

After Android returns approval, the app queries the specific URI with
QUERY_ARG_MATCH_TRASHED included before confirming the item. A verified
item must have the same volume database version, row ID, generation-added
and file object, and report the changed path and IS_TRASHED=1. The
generation-modified and inode revision may legitimately change on a move.
The app confirms the reviewed SHA-256 again from the pinned moved file,
with at most 64 MiB of target data read per receipt plus one EOF probe
per checked file. A same-size content change remains unverified.
Missing results or protected provider descriptors are counted as
**unverified**, not as success. The size shown is media **moved to Trash**,
not disk space reclaimed. If a keeper changed while the system was open, the
receipt says so and the Cleaner refreshes results. UIs that close before Android
returns don't receive a fabricated success message.

[Android MediaStore Trash API](https://developer.android.com/reference/android/provider/MediaStore#createTrashRequest(android.content.ContentResolver,java.util.Collection%3Candroid.net.Uri%3E))
requires specific media-item URIs and uses Android's result flow. There is
also a platform cap on large requests; this feature intentionally uses its
much smaller duplicate-review cap.

## Verification

CleanerMediaRulesTest is a host-only policy test. It checks public versus
hidden/protected paths, ambiguous row metadata, pending/already-trashed/favorite
items, row reuse, and exact trash-transition reporting.
CleanerTrashReceiptProofTest covers same-size byte changes, identity changes
before and after reading, short and growing streams, bounded reads and
interruption. The existing
DuplicateCleanupPreflightTest covers protected keeper/target selection,
conflicting groups, changed copies, cancellation and the preflight read budget.
To certify device support, use two byte-identical synthetic MediaStore images,
keep one, test app cancellation before dispatch, then authorize the target
and verify the target row and keeper as expected. If Android shows a prompt,
test both decline and approval; document any flow that completes without
showing a prompt. Also repeat with a changed
target, indexing unavailable, per-volume restrictions and a protected sheet
selection. Host policy checks do not certify an OEM's provider behavior.

The provider read-only FD is checked while a no-root direct descriptor is pinned to the SHA-verified path. Both must match the full device/inode/revision/size/link proof before accepting the binding; the direct pathname is revalidated on both sides of the provider open. After binding, the app rechecks the exact typed row, volume version, and keeper. The final request also rechecks the provider FD and typed row. Neither an alias name nor identical bytes from a different provider FD is accepted.

Receipt verification only recognizes the Android provider’s same-parent `.trashed-<expiry>-<exact original name>` with matching row expiry and old pathname absent. The app does not enumerate hidden files or open a guessed backing path. It pins that exact ordinary read-only file while opening the already bound typed URI, requires matching original device/inode/size/link count and matching current revision between both descriptors, then rereads the same row and stable version. Unsupported provider layouts, shortened names, denied direct paths, stale rows and any device mismatch stay unverified.
