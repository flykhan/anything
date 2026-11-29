# Native player controls

Tap the video to show the native controls. The speed slider goes from 0.5× to 2× in 0.05× steps; Reset returns to 1×. Changing speed while paused or seeking does not start the clip. The selected speed is applied on playback if the Android decoder supports it. Repeated seeks use the latest requested position.

- **Rotate** turns the image clockwise. Reset restores the video’s original orientation. **Fit** shows the whole image, **Fill** crops to the available screen, and **Stretch** changes proportions.
- **Full screen** removes file navigation. While playing, the playback panel and Android bars hide after roughly 3.5 seconds. Tap the video to bring them back. Back or Escape exits fullscreen without closing the file. Pausing keeps controls available. A screen reader, keyboard focus, a finger on controls, or an open adjustment panel suppresses auto-hide. Tab and directional keys can reveal the hidden player panel.
- **Vertical swipe** on the left adjusts only the player window’s brightness. Swipe on the right adjusts Android media volume. This uses standard stream volume, not changes to silent mode or system brightness. The starting half is retained, the motion must become vertical after touch slop, and native sliders, accessibility mode, multiple fingers and the Android back edges are excluded. The labeled Brightness and Volume sliders remain available.
- A fresh, unrotated Fit view uses the existing SurfaceView. Explicit rotation/crop/stretch uses a TextureView and changes only the output surface, not the MediaPlayer. Returning to Fit during that session may retain the texture until the clip is reopened. If the device refuses the output handoff synchronously, the app falls back to Fit. Activity recreation retains position, paused/playing intent, speed, and presentation controls.

This patch does not change codecs, media editing, subtitles, network/provider permissions, or incoming transport-stream sniffing. TextureView is not claimed to improve frame rate, battery life, or HDR. Determine supported behavior with actual hardware before promoting this lab UX to a production release.

## Verification

The JVM verifies speed bounds, aspect geometry, autohide conditions, back edges, axis locking and multi-pointer cancellation. The Android probe uses a generated 32-second H.264 sample and a fresh debug package on the pinned disposable Android 15 emulator. It is intended to verify real playback, surface handoff, seek, paused speed change, touch gestures, fullscreen and Back. It temporarily tests and restores the synthetic emulator’s media volume where adjustable.

```sh
./gradlew -PfastsearchApplicationId=com.callcraftstudio.anything.videocontrols.fresh :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest
adb -s <disposable-emulator> shell am instrument -w -e emulatorShared true com.callcraftstudio.anything.videocontrols.fresh.test/dev.fastsearch.android.NativeVideoControlsProbe
```

Also run the updated `PreviewUiProbe` for physical Activity recreation/position and keep-on-screen behavior across stop/start. Screen-reader interactions, orientation devices, gesture and three-button navigation, codec and stream variants, 4K/HDR rendering, battery, and real seek stability still need runtime and hardware evidence. Do not infer runtime success from source compilation or fixture inspection.
