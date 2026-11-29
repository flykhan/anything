# Tame peaks: lab playback-session prototype

This is a reversible playback effect for a dedicated Anything audio session.
**Original** remains the default. **Tame peaks** is an opt-in candidate for
reducing sudden loud peaks, with no input or makeup boost. It does not touch
the source media, exported media, system/master volume, or session 0. It is
not linked to a player, service, menu or preference in this patch.

Meta's [xHE-AAC discussion](https://engineering.fb.com/2023/04/11/video-engineering/high-quality-audio-xhe-aac-codec-meta/)
describes loudness management integrated with audio encoding/decoding and
metadata. This patch doesn't reproduce that system. It does not implement
LUFS measurement/normalization, metadata-based DRC, EQ, noise cancellation,
bass enhancement, a guaranteed true-peak ceiling, or higher-fidelity audio.
An Android effect can have finite detector response and device/route-specific
behavior. Tame peaks is not a hearing protection feature.

## Local implementation

- Uses the public Android [DynamicsProcessing](https://developer.android.com/reference/android/media/audiofx/DynamicsProcessing)
  insert effect, API 28+. Android 8/8.1 and unavailable OEM effects stay
  Original. Use only on a known qualified local, non-offload PCM playback
  route for mono/stereo with a positive, exclusively owned session ID.
  Unknown routes, spatial/remote output, passthrough/offload, surround and
  any shared or output-mix session are out of scope.
- Limiter only: `-5 dBFS` threshold, 20:1 ratio, 1 ms attack, 80 ms release,
  linked channels, 0 dB input gain and 0 dB makeup gain. Pre-EQ, multiband
  compressor and post-EQ are off. Uses normal effect priority; does not
  preempt other controllers. Reads back engine and channel settings before
  and after enable. An existing enabled engine or any incorrect read-back
  refuses the attachment. Never attach to a shared session, because platform
  construction itself applies its configuration.
- Detach on losing control/being disabled, native failure, route change,
  switching away from the player, or switching to Original. Never disable a
  handle we did not enable or a handle we no longer control. An unwanted or
  obsolete callback cannot shut down the replacement attachment.
- This is control-plane work only. No per-buffer Java, source scan, JNI,
  codec changes, file access, native dependency, or network path is added.

## Player and background owner contract

When reviewed for an isolated lab build, let the component that actually
owns the prepared player own one `AudioPeakSession(AndroidAudioPeakEffect,
serialExecutor)`. The executor must be serial and enqueue asynchronously
rather than execute listeners inline. All lifecycle changes happen there,
not on the playback/render thread; UI only reads the volatile `status()`.
Never let a background service and viewer both attach to the same player.
If the same prepared player survives a background/foreground transition,
ownership of its one instance must survive with it. If a new player/owner
takes over, tear down the former instance first.

1. On preparing a supported clip, report `player(sessionId, channels,
   confirmedLabRoute)`. Unknown channel count or route is a safe refusal.
   Report 0 on detach, before releasing/reusing the old player/session.
2. Call `select(TAME_PEAKS)` only on the user's explicit per-track choice.
   Reset to Original for unrelated clips; do not put it in a global/system
   setting or transfer it across arbitrary tracks. A replacement player
   for the same still-opted-in clip may keep its choice after its route and
   dedicated session are checked.
3. Report route changes promptly, and call `health()` on resume or relevant
   native/route callbacks. Only `ACTIVE` means parameters were configured.
   Other statuses must render Original with a short reason. Do not imply
   a successful read-back proves audible processing.
4. `close()` before player teardown, on stop/error and when departing its
   owner without handoff. Remove callbacks and shut down that owner's serial
   executor after cleanup. Never delay transport, seek or stop for peak work.

## Verification

- `bash scripts/test-audio-peak-session.sh` tests the fixed static transfer
  (no positive gain, sub-threshold unchanged) and a fake engine's lifecycle:
  default Original, explicit selection, no zero/unknown/surround attachment,
  replacement, stale callback, OEM refusal, control-loss fallback and cleanup.
  This does not process audio.
- App and instrumentation compile against official Android API 36. Use
  `adb shell am instrument -w <test.package>/dev.fastsearch.android.AudioPeakEffectProbe`
  for actual config/control testing on a supported isolated build. The probe
  creates its own PCM AudioTrack without playing samples. It distinguishes
  configured versus unsupported/Original fallback. It has not been run yet.
- Before wiring or release, record the same calibrated synthetic media with
  Original versus Tame peaks through a qualified output route, at identical
  app/device levels. Include sub-threshold quiet and normal tracks, hot
  sustained audio and transients, asymmetrical stereo, speech and music.
  Check true peaks (e.g. the host `ffmpeg loudnorm` reference methodology),
  quiet level not raised, stereo linkage, no transient click at toggle/seek,
  no unwarranted pumping, CPU/latency, reuse/release, and fallback on
  unsupported routes. Repeat on a target OEM and different Android levels.
  The project's standalone host test for a measured-gain policy is only
  a measurement reference and is not evidence for this Android effect.

Other references: [Limiter parameters and stereo linkage](https://developer.android.com/reference/android/media/audiofx/DynamicsProcessing.Limiter),
[Android Builder](https://developer.android.com/reference/android/media/audiofx/DynamicsProcessing.Config.Builder).
