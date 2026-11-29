# Anything: follow-up after 1.0.2 build 4

The public build is still 1.0.2 build 4. This checklist distinguishes code in a
candidate from device verification and release.

## File operations and preview

- [x] Add Delete to the Quick Preview toolbar. Keep the normal permission and confirmation flow.
- [x] Remove the non-interactive “Tap Map for sizes” hint; keep counts and Map size details.
- [x] Commit a targeted search-index update for acknowledged regular-file deletions on accessible paths.
- [x] Android 8 app-owned fixture: 80 real foreground-service and index checks passed, including recreated files and persistence. Software-emulator timing did not meet the millisecond goal.
- [ ] Verify deletion timings separately for storage and index on Android 8, intermediate APIs and the user's Android 15 phone, using owned fixtures. Measure protected root files, shared files, batches, and tree/partial failures separately.
- [x] Document the Android 8–17 deletion and permission differences without promising a fixed provider deletion time.
- [x] Repair DEX compatibility for valid APK and DEX files containing long string literals; keep parser budgets.
- [ ] Verify DEX class search and opening Smali through the Android viewer.
- [x] Add black/white/gray light appearance. Leave dark/AMOLED and blue semantic accents intact.
- [x] Host palette sweep: text contrast is at least 4.96:1 across tested tint extremes; the search outline is at least 3.17:1 against adjacent backgrounds.
- [ ] Verify the light Appearance screen and action contrast on device.
- [x] Add pinch zoom to plain text and other native text readers and Quick Preview; retain A−/A+ alternatives.
- [x] Android 8 plain-text preview passed both pinch directions, A−/A+, one-finger scrolling and next-file swipe.
- [ ] Verify gestures across full/quick preview types, scrolling and file paging.
- [x] Add local HTML Code and Preview, Mobile and Desktop widths, and verified project-relative assets. Keep untrusted pages offline with no access outside the selected project. State which browser features are intentionally not executed.

- [ ] Verify local HTML project rendering and viewport changes through the Android viewer.

## Editing

- [x] Add a built-in Edit text action for supported text and code, preserving supported encoding and line endings and saving a new copy.
- [ ] Verify the text editor and secure save chooser through the Android UI.
- [ ] Define format-specific document support (Office, spreadsheets, slides, PDF) rather than offering unsafe generic edits; preserve styling or clearly route to a compatible external editor.
- [x] Add private ZIP text-edit staging and integrity checks; this is not a user-facing in-place edit.
- [x] Add ZIP text editing with “Save revised copy” beside the unmodified original, without manual extraction.
- [ ] Test the revised-copy editor through archive browsing on Android.
- [ ] Verify same-folder backup and safe in-place replacement. Additional, nested and encrypted archive editing is not covered by the initial ZIP copy feature.
- [ ] Audio trim and split; preserve encoded samples where supported.
- [ ] Audio join; list compatible inputs, reject incompatible inputs unless the user chooses conversion.
- [ ] Video trim, split, and join; handle keyframes and sync, preserve encoded samples where supported.
- [ ] Add/replace audio in video; distinguish remuxing a track from mixing tracks.
- [ ] Provide explicit conversion choices for unsupported codecs; never claim re-encoding has no quality loss.
- [ ] Test recovery, unsaved changes, cancellation, collision, low storage and permission failure for editors. Preserve source files and report what formats are tested.

## Folder sizes

- [x] Fix “Size unavailable” for accessible shared-storage folders shown through Root mode. Prefer cached indexed totals and a narrowly bounded fallback, with no whole-storage scan.
- [x] Distinguish verified empty, partial, denied, and incomplete results. Host folder walking and alias-boundary checks passed.
- [ ] Validate the actual File Manager context menu without touching personal files.

## Source and shipping

- [x] Published production source is in Git at 8b1a25e78dfe97f745c81e7397f5d4dc0638f571.
- [x] Keep feature changes in Git and a separate recoverable source checkpoint. Never store signing keys or user files in the checkpoint.
- [ ] Integrate and verify a signed update on representative Android versions; do not call unfinished checklist items shipped.
