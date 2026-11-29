# Local subtitles for video

Open an ordinary local video from Anything's file list, then use **Playback options → Subtitles**.
**Find matching subtitles** checks the video folder, Downloads, and Downloads/subtitles
with a bounded, non-recursive scan. Exact filenames and supported language suffixes
rank first. An episode-based match is labeled **Same episode** and never chosen
automatically. Select a suggested file explicitly, or use **Add local file**
to pick a file through Android's trusted local Files picker. Choosing the same
unchanged suggested file again reuses the attached track and its delay instead
of consuming another slot.

This reads SRT (UTF-8 or UTF-16 with BOM) and standalone UTF-8 WebVTT. Playback
keeps a maximum of four tracks for the video session, displays up to three
overlapping cues as plain text and ignores cue styling and positioning. Adjust
a selected track with **Earlier** or **Later** in 0.25-second steps (up to
ten minutes), or **Reset timing**. **Off** switches captions off without removing
attached tracks. Nothing is uploaded or rewritten. Root, Cleaner review,
provider previews and archive entry previews don't access nearby files.
Image-based tracks, ASS/SSA, embedded subtitles and streaming timestamp maps
are not part of this feature.

## Native playback and verification

The caption is a sibling of the video surface, not transformed by the video.
The player refreshes it after prepare, play/pause, seek and speed changes
using actual media position; while paused it has no active ticker. Captions
stop while seeking and after completion. Navigating to another video resets
tracks; sidecar attachment and delay are not persisted across recreation.

Use only a synthetic test package in the reserved emulator. Install its debug
APK and corresponding test APK, and grant that isolated package its existing
All files access on Android 11 or newer (no new app permission is needed).
The emulator should have its standard Downloads folder with fewer than 128
entries, because discovery intentionally bounds the scan. Run:

`adb shell am instrument -w -e phase localSubtitles <package>.test/dev.fastsearch.android.PreviewUiProbe`

This phase copies the checked-in synthetic 12 s H.264 clip to a unique shared
fixture directory, creates a sibling SRT and a separate Downloads VTT and
removes only its own fixtures. It drives real video controls and checks
explicit attachment, no wrong-episode suggestion, paused seek, both shift
directions and reset, no duplicate slot/offset reset, live cue appearance and
expiration against the advancing player, Off and unmodified sources. It is an
Android runtime probe, not proof from the host compiler. Still verify the
manual Files picker and denied grants, overlapping cues, alternate encodings,
playback rates, Android 8 and newer, and actual hardware separately.

For a future Media3 player migration, [the Media3 builder](https://developer.android.com/reference/androidx/media3/common/MediaItem.Builder#setSubtitleConfigurations(java.util.List%3Candroidx.media3.common.MediaItem.SubtitleConfiguration%3E)) supports side-loaded subtitle URI configurations. [WebVTT specification](https://www.w3.org/TR/webvtt1/) distinguishes captions, notes, styling, and embedded timing markup. Neither Media3 nor the [official PotPlayer release history](https://t1.kakaocdn.net/potplayer/PotPlayer/v4/Update2/UpdateEng.html) grants permission to reuse a provider's service or credentials.

## Future subtitle provider (not wired)

- OpenSubtitles' [current REST documentation](https://opensubtitles.stoplight.io/docs/opensubtitles-api/e3750fd63a100-getting-started) and [official integration walkthrough](https://blog.opensubtitles.com/opensubtitles/how-to-build-a-movie-subtitle-finder-cli-with-python-and-the-opensubtitles-api) require registering an application consumer key and an application User-Agent. Their [November 27 provider reply](https://forum.opensubtitles.com/t/im-developing-reelix-an-android-media-player-for-local-video-files-which-i-plan-to-release-globally-on-google-play/8162/2) specifically rules out asking each user to create their own application key. Do not use the [shutdown legacy API](https://forum.opensubtitles.com/t/opensubtitles-org-api-final-shutdown-notice-for-non-vip-users/5045).
- Confirm the consumer agreement, commercial/distribution terms and chosen plan before enabling an app integration. The provider website [terms](https://forum2.opensubtitles.com/ru/tos/) say commercial use is prohibited; the provider reply does not affirm that a freemium/distributed use is permitted under a free plan. Do not embed key or credentials in the APK or source. Keep no API calls active until a compliant key custody/integration design is approved.
- Explicit title search only: show the provider and the title/language being sent before the request. Prefer user-authored title/year and language; any video fingerprint needs its own explicit toggle. No file path, viewing history or video upload. Display exact fingerprint matches distinctly from title-only candidates. An explicit second click selects a subtitle and consumes a download. Use provider-returned quotas/rate-limit headers and stop on limit exhaustion/401/429; logged-in and anonymous quotas differ. The documented REST `POST /download` returns a temporary link: accept only allowlisted provider HTTPS hosts, never forward credentials to the file host, cap bytes, parse plain SRT in this component, never run an installer/archive/content returned as fallback. No automatic provider calls from playback.

## Future opt-in translation (not wired)

Google's [on-device translation overview](https://developers.google.com/ml-kit/language/translation), [supported-language list](https://developers.google.com/ml-kit/language/translation/translation-language-support), and [Android implementation notes](https://developers.google.com/ml-kit/language/translation/android) make it a candidate for English–Bengali (and other supported pairs), not a verified translation feature. Approximately 30 MB per language model, model preparation selected explicitly by the user, Wi-Fi by default, removable model storage, per-pair information, [required attribution](https://developers.google.com/ml-kit/language/translation/translation-terms), and verification that the actual build translates with network disabled after setup are release gates. Keep original timing immutable and original text displayed if a local translated cue is not ready. Measure cue accuracy/latency and bilingual line layout rather than claiming full PotPlayer parity. No subtitle text, audio, file path or video sent to a service by this design; cloud translation would be a separate, off-by-default, specifically approved action, and is not part of this patch.
