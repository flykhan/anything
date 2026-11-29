# Subtitle translation: tested adapter, no shipping engine

Anything can show the original subtitle track independently of translation.
This patch adds a host-tested, engine-neutral playback adapter only. It
does **not** add a setting, Google library, permission, model, download,
network call or translated subtitle to the application or stable build.

## Integration contract

- Keep the source and target explicit BCP-47 choices. Do not guess a cue's
  language from a single line. Offer Original/Off without requiring a model.
- Create one `SubtitleTranslation.Session` only when a user opts in for
  the playing track/pair. In the renderer, use `session.textFor(cue.text)`
  for the active cue and keep the original cue's timestamp/ordinal. No
  translation call or timing rewrite happens on playback.
- Prefetch the current cue(s) then look-ahead display strings on cue changes
  or a seek. `requestWindow` examines at most 24 entries and accepts at most
  eight unique nonblank inputs (512 UTF-16 units each; 4,096 units per
  window). Only the most recent window remains pending. Repeated equivalent
  windows do not resubmit automatically. Each window expires after one
  second and each call gets at most 350 ms within the remaining window.
- The bounded cache holds at most 64 original-to-translated pairs for the
  current track/session and is not persisted. Missing/unsupported models,
  invalid results, multi-line collapse, errors and expired results fall
  back to the untouched original text. A slow backend never blocks playback;
  a backend that violates its deadline may still occupy the one worker.
- Call `cancelWindow()` on seek when old results must disappear; `close()` on
  teardown, track or pair change, or switching translation off. Closing
  discards visible output immediately and invokes the backend's close on its
  own worker. If a real SDK call never stops, close cannot forcibly cancel
  native work; a deployable backend must respect the deadline or isolate
  its work and cap outstanding SDK tasks.
- A future backend must expose availability without starting downloads.
  Call `retry()` after the user-authorized model installation completes and
  only if that track and pair are still active. No emulated or identity
  backend is to be presented as translation.

## Google ML Kit assessment

[ML Kit Android Translation](https://developers.google.com/ml-kit/language/translation/android)
currently documents `com.google.mlkit:translate:17.0.3`, Android API 23+,
explicit model download and roughly 30 MB per language model. The
[Android language constants](https://developers.google.com/android/reference/com/google/mlkit/nl/translate/TranslateLanguage)
and [full language table](https://developers.google.com/ml-kit/language/translation/translation-language-support)
include Bengali (`bn`). That is capability documentation, not a successful
English↔Bengali runtime test. Google's
[overview](https://developers.google.com/ml-kit/language/translation) notes
that non-English pairs can travel via English, with a quality tradeoff.
A caller must never silently choose a different language or claim dialect
support absent in the backend.

If the SDK is ever added, use only a separate opt-in Tools lab build after
artifact/dependency review. Check both relevant language models via
`RemoteModelManager.isModelDownloaded` and handle missing-model errors.
When missing, present explicit **Download language model(s)** with the
languages, approximate size, and Wi-Fi default. Start a download only
after that action, using `DownloadConditions.Builder().requireWifi()`
or a separately confirmed cellular option. Do not call
`downloadModelIfNeeded` from cue rendering, playback, app startup, or
selecting a language. Show transfer/error state, original captions, and a
way to remove unused models. `Translator.close()` is required. Do not
assume a local wait timeout aborts an SDK task: bound any one in-flight
task and ignore stale callbacks. See the
[Translator API](https://developers.google.com/android/reference/com/google/mlkit/nl/translate/Translator).

[ML Kit privacy terms](https://developers.google.com/ml-kit/terms) say
inputs/outputs are processed on-device and not sent to Google, but the SDK
may contact Google for updates and send utilization/performance metrics.
Do not claim that the SDK never uses the network. The stable build must
contain none of it. Disclose those metrics before the lab feature is enabled.
The adapter itself makes no network calls, sends nothing to cloud and
does not retain text outside memory.

[ML Kit translation usage rules](https://developers.google.com/ml-kit/language/translation/translation-terms)
require applicable [Google attribution rules](https://cloud.google.com/translate/attribution).
Plan approved attribution immediately adjacent to translated cues (not just
in Settings), a labeled mobile translate action, help/listing attribution,
provider link, and the required disclaimer; review general brand usage
restrictions for user-provided videos. Never show Google attribution on
original-only output or imply endorsement. Do not add a Google-backed UI
unless the project can comply with current attribution and privacy rules.

## Validation

`bash scripts/test-subtitle-translation.sh` uses a synthetic fake backend:
checks exact fallback, timestamps unchanged, pair selection, deduplication,
bounded work and cache eviction, multiline protection, expired/canceled
answers, immediate lookup and backend cleanup. It neither translates
languages nor exercises native runtime/model downloads. Before enabling
a real backend, test packaged Android on Wi-Fi, offline and a network-
restricted device; measure model storage, APK delta, caption deadline
misses, lifecycle/repeated seeks with an active task, and English↔Bengali
quality with a human review. Verify unmodified captions cover missing
results and no cue content reaches logs, analytics or network.
