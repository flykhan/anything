# Offline Study dictation lab

Dictation is available in **Study → a deck → Add card** or **Edit card** only in a separate opt-in debug build. The default app has no recognizer implementation, service query or microphone permission from this feature. The optional configuration adds the query and permission to its own debug manifest:

```sh
./gradlew :app:assembleGithubDebug -PfastsearchStudyDictationLab=true \
    -PfastsearchApplicationId=com.callcraftstudio.anything.studydictation.fresh
```

The exact debug ID is required; release variants are disabled when opted in. The normal debug manifest stays unchanged. Tests call the pure Java state/policy directly rather than pretending that the platform recognized audio.

## Try it in the lab

Choose **Language** (English U.S. or Bengali Bangladesh), then **Dictate front** or **Dictate back** in the card editor. If the installed model is verified but Android has not granted microphone access, use **Allow microphone** and then tap Dictate again. Granting permission alone never starts audio. **Stop recording** requests final text; **Cancel dictation** discards the session.

The separate editable **Review dictated text** field is initially blank. On completion, **Add to this side** appends the reviewed text without replacing typed text. **Discard draft**, Back, loss of dialog window focus, backgrounding, or editing that side during recognition tears down stale state. **Save** remains the only card write. Typing and CSV/TSV import still work when offline dictation is unavailable.

## UI contract

- Display Record only in an explicit, foreground editor. `StudyDictationLab.platformMayOffer(activity)` means API 33+, separate debug package, and a system on-device recognizer that may support this. It does **not** confirm the installed language or grant microphone access.
- On explicit Record, supply the face/editor's selected `Locale`. Require exact installed BCP-47 language per the recognizer (e.g., `bn-BD` is not automatically `bn-IN` or English). API 31/32 expose the on-device constructor but not the installed-model list used here, so they fail closed. No downloads or support claims without a positive Android result.
- `CHECKING` means no microphone request. For `NEEDS_PERMISSION`, offer a separate Enable mic action with Android runtime permission and an explanation. The permission callback does **not** call `start`; let the user press Record again. Never prompt if there is no verified model.
- Show a visible mic control and status before starting: `OPENING_MIC`, `LISTENING`, then `FINISHING`. Stop requests one bounded final result. Cancel immediately discards. The same UI should keep Cancel accessible while finalizing. No auto-start on entering a card, repeated/continuous listening, recording file, partial text or mic-level/audio buffer retention. The controller uses native system privacy indicators and never substitutes for them.
- On a face/editor change, app/window focus loss, pause, Back, or switching to read-aloud, call `cancel()` immediately and clear any offered unsaved text. On destroy, `close()` and forget the UI draft. Supply `noCompetingAudio` to prevent capture with active read-aloud or another app-owned playback. The controller is main-thread-only.
- `offerUnsavedDraft` is just text for a separate review field. No commit to the card, disk, logs, clipboard, cloud, state/rotation bundle, keyboard learning, or session history. Let the user inspect/edit/discard and explicitly Apply to the specific editor generation, then Save through the ordinary card flow. Use a plain text field with no autofill/autosave and opt out of IME personalized learning. Do not automatically overwrite a typed face.

## Boundaries and verification

The lab uses [Android's on-device factory](https://developer.android.com/reference/android/speech/SpeechRecognizer#createOnDeviceSpeechRecognizer(android.content.Context)) and checks the same request with [API 33 recognition support](https://developer.android.com/reference/android/speech/RecognitionSupport). A model is admitted only from the installed list, with empty online metadata. Merely setting `EXTRA_PREFER_OFFLINE` is insufficient, and the app does not call a generic recognizer, ask for a model download, use remote endpoints or encode/record audio. A vendor-supplied OS recognizer is separate from this app; its implementation has not been audited.

One up-to-22-second request with a 7-second capability check, 4-second finalization and a 600-character draft maximum. A stale callback cannot start audio or produce text; completion and discard both cancel/destroy the Android recognizer before handing a draft to the UI. Exact language support, OS microphone route and permission behavior, real recognition latency and quality remain device-specific. `StudyVoiceDraftTest` exercises the append/snapshot safeguards. `StudyDictationEditorProbe -e emulatorShared true` is guarded to the disposable API 35 image and exact lab package; a fake recognizer tests buttons, permission action separation, review/Apply, focus-loss and no late UI delivery without granting or touching the system microphone or touching a deck database. The synthetic probe is source-compiled; it and actual recognizer behavior have not been run here. Audio input, locale availability, APK merge/installation and device UI acceptance are separate gates.
