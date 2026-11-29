# Device info and charging (Tools lab)

Open **Anything tools → Device info**. Readings refresh when the screen
opens or resumes and when you tap **Refresh**. The first row opens Anything’s
**Storage overview** or **Android battery usage**, if a trusted system handler
exists. Closing Storage overview or pressing Back returns to Device info;
selecting a volume opens that folder instead. Opening Storage overview from
the main sidebar does not redirect to Device info. Anything does not read app usage, send capture data to Settings, or
change battery settings. The headline includes the OS time-to-full estimate.
**Live battery samples** is off by default. Enable it to refresh only the charging card every ~2 seconds
while its sample control is visible and the window is focused. Scrolling
off the card pauses it. Leaving the screen resets Live to off. There is no
background service, saved history, cloud, analytics, new permission or
subscription to system broadcasts. The sample timestamp indicates when the
app read Android, not when the hardware last measured the value.

## What the numbers mean

- Battery percent and state come from Android's sticky battery snapshot.
  Source is Android's broad AC, USB, wireless, dock or unplugged flag. It
  does not identify a specific charger, cable, USB negotiation or fast-charge
  protocol. Battery health is a general OS flag, not capacity/cycle health.
- **Net battery current** and the separately reported average are fuel-gauge
  readings. Microamperes divided by 1,000 are milliamperes: positive enters
  the battery, negative is net discharge. Plugged in can still show a
  negative value. The app does not flip signs to fit the plug label. A
  reported zero is displayed as zero, not assumed unsupported. Averages
  use the device's own measurement window. OEM updates may be intermittent,
  inconsistent or missing. These readings cannot tell you wall/USB watts,
  power used by the rest of the phone, or charger/cable quality by themselves.
- Battery voltage is mV → V; battery temperature is tenths → °C. Missing
  or implausible sensor values show Unknown. Android's system thermal status
  is a throttling severity (Android 10+), not a measured CPU temperature.
- **Est. time to full** uses Android's charge-time estimate on Android 9+,
  rounded up to minutes. It is shown only while charging and only if the OS
  can estimate it. Workload, charging limits, temperature and prior samples
  affect it. Not a promised finish time.
- Reports Android release/API/security patch, manufacturer/model,
  ABI set and logical CPU threads available to the app, not physical core
  count. Android exposes a SoC manufacturer/model from Android 12 onward.
  No IMEI, serial, MAC, account, network scan, root, or hidden system APIs.
- Display is the current Android display mode and nominal refresh rate, not
  panel-native dimensions or measured app FPS. DPI is Android logical
  density, not physical PPI. RAM reflects Android-reported available and
  kernel-accessible memory. Storage is the Android data filesystem, with
  available bytes for applications, not total advertised flash or SD cards.

For a rough charger comparison, keep screen brightness, battery level,
temperature and running apps similar. Wait for stable readings and compare
multiple samples; a large app workload changes net battery current.
Use an external compatible USB meter if you need actual input power.

## Verification

- `bash scripts/test-battery-readings.sh` verifies synthetic signs, conversions,
  zero vs unsupported, ranges and ETA gating with no system settings touched.
- App plus `DeviceInfoProbe` compile against the official Android SDK 36.
  Isolated package after building:
  `./gradlew :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest -PfastsearchApplicationId=com.callcraftstudio.anything.device.fresh`
  then `adb shell am instrument -w com.callcraftstudio.anything.device.fresh.test/dev.fastsearch.android.DeviceInfoProbe`.
  It checks the native screen, manual refresh, default Live off, timestamps
  while Live is visible and Live turning off when the screen closes. It is
  compile-only so far. On a device, also compare known plugged/unplugged
  states, missing sensors, Android 8 fallback, background/viewport opt-in,
  rotation and accessible layout on Android 8 and a current OEM.

## Primary sources

- [Android BatteryManager](https://developer.android.com/reference/android/os/BatteryManager)
  and [AOSP battery units](https://android.googlesource.com/platform/hardware/interfaces/%2B/master/health/aidl/android/hardware/health/HealthInfo.aidl).
- [AOSP sticky extras](https://android.googlesource.com/platform/frameworks/base/%2B/b1c60eeadb2c94113ce74c0f6a03b39a0e8ae727/services/core/java/com/android/server/BatteryService.java).
- [Android system thermal status](https://developer.android.com/reference/android/os/PowerManager#getCurrentThermalStatus()),
  [RAM](https://developer.android.com/reference/android/app/ActivityManager.MemoryInfo),
  [filesystem bytes](https://developer.android.com/reference/android/os/StatFs),
  [display](https://developer.android.com/reference/android/view/Display.Mode),
  [SoC fields](https://developer.android.com/reference/android/os/Build#SOC_MODEL).

### Foreground current trend

When Live is enabled, the chart uses at most the most recent 30 sample slots. Missing readings create gaps instead of fake zeros. A text summary gives the real signed min/max and count of usable readings. Turning Live off or leaving the screen clears the chart; the values are never written to a file or sent anywhere. The chart measures net battery current, not charger output.
