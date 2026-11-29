# Study local Tools lab

Open **Anything tools → Study**. Create a named deck and add or edit front/back
text cards. The deck list shows card counts and due counts. Review shows the
front, then reveals the back and review choices with their next intervals.
Cards use plain text, system font fallback and first-strong text direction;
Japanese, Bengali, Arabic and mixed text are accepted without normalization.
There is no code/HTML execution, syncing, cloud, provider, or new permission.

## Resume a review

If you leave while there are cards due, open Study and tap **Resume review**
above the deck list. If the same card is still due and hasn't changed, it
returns to the side you were viewing. If you already saved a grade, it opens
the next due card instead. Opening or revealing a card never adds a review.
Starting another review replaces the saved position; the app remembers only
one position on this device. Deck backups preserve grades and due dates, not
the open card or which side was showing.

The saved position contains only local IDs, a revision number and the visible
side. It is kept in private storage outside the backed-up data. Schedules and
review history still commit together in the existing database transaction
before the next card appears. A missing, stale or unreadable position cannot
change a card or review; the deck can still be opened normally.

### Undo the last answer

After grading a card, tap **Undo last answer** from the same review screen,
including when you’ve reached the end of the queue. This restores that
card’s previous due date and removes only the mistaken answer. If the card
is due, its answer is shown again so you can give a different grade. Undo
is limited to the most recent unchanged answer in the current review.
It is unavailable after leaving the review or restarting Study. Another
committed answer or a later edit prevents undo rather than changing older
history. Saved grades remain on disk unless you explicitly undo them.

### Open Study from the home screen

In **Anything Tools** on your home screen, tap **Study** to open the private
deck list. No deck names, card text, review history, or count appear in the
Study tile by default. To show a total, tap the widget’s gear, turn on
**Show Study due count**, and save. Anyone who can see your launcher can
see the number. The count covers due cards across local decks as of its
last successful refresh; an unreadable count stays hidden. Turn the option
off in the same place to hide it again. Other copies of the widget keep
their own settings.

## Import and preservation

Use **Import cards → CSV / TSV** in a deck, choose comma or tab, and optionally mark a
`front,back` header (or the tab-separated equivalent). The picker is limited to
trusted Android local storage providers. Each record must have exactly two
nonblank sides. Initial UTF-8 BOM, doubled quotes, quoted separators and
quoted multiline fields are supported. Malformed UTF-8, unclosed quotes,
unrecognized controls and third columns cause a clear rejection of the file,
not a partial conversion. Completely empty physical lines outside quotes are
ignored. The source file is read only.

The preview counts the records, exact duplicates, new cards and the first five
samples. If the destination cannot fit all new cards, it says how much room is
left and asks you to choose another deck instead of offering to import.
Cancel or Back before confirmation leaves the database untouched.
The confirmed write checks duplicates again in one SQLite transaction, skips
only identical **front and back within the same deck**, and never rewrites
a matching card or its history. A changed back with the same front is separate.
Preserved whitespace, case and raw Unicode are part of equality; canonical
equivalents are not silently joined. If the cap is hit partway through a
confirmed write, the transaction rolls back rather than keeping the first
rows. Before commit, cooperative interruption also rolls it back; a
transaction already committed is not automatically undone.

Limits: 2 MiB per import/copy, 2,000 records and cards per deck, 128 decks and
4,096 UTF-16 units per side. UI loads cards in pages rather than a full deck.
No delete/reset/collection replace is provided. Study uses its own versioned
app-private SQLite database and writes a review event atomically with each
new schedule. A card edit preserves its ID and existing scheduling/history.
Unknown schema versions and corruption are not auto-migrated or deleted.
App data clear/uninstall can still remove the local database.

**Save text copy** writes a newly created, verified UTF-8 TSV, including a
`front` / `back` header. Reimport with the header option to round-trip plain
card text. This is **not** a backup of decks, due dates, review history,
settings or media. For a deck exceeding the text byte limit, this copy is
refused without changing data. Do not open untrusted card text in a
spreadsheet: quoting does not prevent spreadsheet formula interpretation.
The app does not evaluate it. Do not use this copy as the only backup of an
Anki collection. Use the separate native backup below for deck schedules and review history.

## Scheduling v1 (not FSRS)

The local rule uses a rung from 0 (new) through 8 and a due time stored as
Unix epoch milliseconds. Rungs 1–8 have `1, 3, 7, 14, 30, 60, 120, 240`
elapsed-day intervals. **Again** resets to rung 0 and returns in 10 minutes.
**Hard** keeps the current rung and uses 12 hours at rung 0 or that rung’s
interval thereafter. **Good** advances 1 rung; **Easy** advances 2; both cap at
rung 8. Intervals start at the actual graded time, not midnight. Device
clock changes can change which cards look due. No retention projection,
optimizer, learning steps beyond this rule, Anki time zones, daily limit,
reversed templates or FSRS parity is claimed.

## Import cards from Anki (text only)

### Compatible deck package (.apkg)

In Anki Desktop, export one plain Basic deck as an **Anki Deck Package**.
Turn on **Support older Anki versions** and turn off **Include media**. In the
destination Study deck, select **Import cards → Compatible Anki deck (.apkg)**,
choose the local package, and review the new cards and duplicates before
confirming. This copies the two text sides and starts a fresh schedule for new
cards. It does not bring over Anki media, templates, tags or review history.
See [compatible packages](ANKI-PACKAGE-PROBE.md) for what this route accepts.

Modern .apkg compatibility is [gated separately](ANKI-MODERN-ANDROID-LAB.md)
and not enabled in regular builds by default. Anki collection backups
(`.colpkg`) and raw Anki databases are not supported.

### Anki text export

1. In [Anki Desktop](https://docs.ankiweb.net/manual/exporting), use **File → Export**.
   Choose your deck, select **Cards in Plain Text**, and turn off **Include HTML and media references**.
2. In the destination Study deck, use **Import cards → Anki text export** and
   choose the local text file. Review the samples and duplicate count, then confirm.
3. Keep your original Anki package or collection backup. Only the two text sides
   are copied; new cards start with Study scheduling. Review history, deck
   structure, note types, tags, GUIDs, templates and media do not transfer.

Study accepts the current [Anki card exporter output](https://github.com/ankitects/anki/blob/main/rslib/src/import_export/text/csv/export.rs):
tab-separated UTF-8 data prefixed by the exact `#separator:tab` and
`#html:false` lines, with an optional BOM and CRLF or LF line endings. There
is no field-name row. A basic two-field Notes export with those same headers
and all optional metadata disabled is indistinguishable and can also work;
prefer **Cards in Plain Text** to use the actual front and back. Files with
HTML enabled, more/fewer fields, blank sides, extra metadata, or malformed
quotes are refused before preview. Unmarked legacy two-field exports can use
the normal CSV/TSV route without a header if they fit that format. Imported
contents are always inert text: marker-like strings remain text, never links,
media, scripts or a rendered template.

A package renamed to `.txt` does not become a text export. For a supported
package use the separate package route above, which reads the data passively
without executing foreign SQLite. Do not restore a collection package onto
your only copy to generate a text export.

- A future real [FSRS integration](https://github.com/open-spaced-repetition/fsrs-rs)
  would pin a verified implementation, test golden histories and retention
  settings with [Anki’s scheduling docs](https://docs.ankiweb.net/deck-options.html#fsrs),
  and migrate from retained review events only through an explicit preview.
  Keep v1 as a separate scheduler; never rewrite old review results silently.

## Evidence and gates

- `bash scripts/test-study-widget.sh`: source privacy and route checks and
  the widget's aggregate query against a read-only synthetic host database.
  Android-only checks for opt-in, launcher routing and the database opening
  policy are in `WidgetProbe` and `StudyProbe`.
- `bash scripts/test-study-undo.sh`: replays the grade, restore and delete
  predicates on host SQLite with synthetic history. Checks exact latest-only
  undo, rollback, unchanged unrelated reviews, and reopening. The Android
  `StudyProbe` separately checks Undo with a fresh private database.
- `bash scripts/test-study-review-resume.sh`: fresh host-process position
  reopen, malformed position refusal, and stale-vs-current selection from
  the app's predicates on host SQLite. `StudyProbe` also covers a private
  Android position file and synthetic database reopened around a commit;
  run separately on Android before calling the device workflow verified.
- `bash scripts/test-study-core.sh`: host UTF-8/multilingual, quoted CSV,
  malformed refusal, verified Anki exporter grammar, exact equality, TSV round trip, interval assertions and
  source integrity. This uses only synthetic text, not SQLite.
- Android app and `StudyProbe` compile against official API 36. For a test
  build installed under a separate synthetic package:
  `./gradlew :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest -PfastsearchApplicationId=com.callcraftstudio.anything.study.fresh`;
  then run `adb shell am instrument -w com.callcraftstudio.anything.study.fresh.test/dev.fastsearch.android.StudyProbe`.
  The probe checks an isolated temporary SQLite database: preview with no
  writes, Anki reimport preserving prior schedule, exact dedupe, atomic late-capacity rollback, interruption,
  persistence, stale review refusal, saved text readback and the Study entry.
  It was not run on a device for this patch.
- Before release, exercise actual local Files input and output, confirmation
  and cancellation, multitasking/process death, create/edit/reveal,
  persistence across cold restart and upgrade, large source refusal, RTL
  TalkBack/IME and real fonts on Android 8 and current Android. Verify
  source and existing review history are not changed during import.

## Native backup and restore (format v1)

In a deck choose **Back up deck** and save a new local `.studybak`. From the
Study deck list, choose **Restore backup**. The app reads and validates
the selected file, shows its deck title and exact card/review counts, and
waits for **Restore copy**. Canceling preview makes no database changes.
The copy is given a distinct **(restored)** name and new local IDs, including
a numbered suffix on name collisions. No existing card or deck is merged
or overwritten. Retained due dates are absolute; overdue cards still show
as due. Backups are per deck (including an empty deck), not an automatic
whole-collection mirror.

The logical format preserves exact front/back, current due/rung, card
revision and the complete v1 review chain in order. It does not contain a
native database, SQL, media, templates, network data or app settings.
The file is **not encrypted**; only save it somewhere private. The embedded
SHA-256 detects corruption, not authorship or tampering by an adversary
who can recompute it. The file is never executed or trusted as a database.

V1 uses big endian fields: eight-byte magic `ANYSTUDY`, 32-bit version (1),
32-bit payload length, 32-byte SHA-256 of the payload, then one logical deck.
The payload has a length-prefixed UTF-8 name, 32-bit card count, and ordered
cards. Each card has two length-prefixed UTF-8 strings, 64-bit due time,
one-byte rung, 64-bit revision, and 32-bit event count. Each event has
64-bit time, one-byte rating (0 Again, 1 Hard, 2 Good, 3 Easy), 32-bit
schedule version, one-byte before rung, 64-bit before due, one-byte after
rung, and 64-bit after due. There are no trailing fields. The parser insists
on bounded lengths/counts, exact UTF-8, known reviewed schema, unique cards,
linked valid schedule transitions and a checksum match.

At most 16 MiB, 2,000 cards and 100,000 review events in a backup; too large
or malformed files are refused, never shortened. A stable DB snapshot is
taken before encoding, the staged binary is decoded for verification, and
the chosen new file is read back byte for byte before reporting success.
Only an empty regular destination opened without truncation is eligible.
If writing fails, the app attempts to return that new slot to empty and
warns if rollback fails. Restoring validates before writes and then adds
deck, cards and history in a single transaction. Any precommit error or
cooperative cancellation rolls back all rows. No Android DB file, original
backup file, or existing deck is overwritten.

Verification: `bash scripts/test-study-backup.sh` covers full logical round
trip, corruption/truncation/version/forged inconsistent history, limits, and
Unicode. `StudyBackupProbe` exercises SQLite rollback (a deliberately failing
synthetic review insert), copy collisions, reopened history, original
database/source preservation and byte verification. Its source compiles;
it has **not** been run on Android. Run in the isolated Study test package:
`adb shell am instrument -w com.callcraftstudio.anything.study.fresh.test/dev.fastsearch.android.StudyBackupProbe`.
Also manually choose/save/cancel/restore in the actual Files app before a
production release.
