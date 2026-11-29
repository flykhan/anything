# Browser and downloads: first slice

**More actions → Browser and downloads** opens a dedicated address bar, page view, and Android download queue. This uses the device’s Chromium-based Android System WebView, not a packaged copy of Chrome. Opening this screen does not load a homepage or search provider. Paste an HTTPS address, tap Go, or choose Add link for a direct download. Downloading requires a separate confirmation showing the source host and destination; it never opens or installs the result.

- Android 10+: saved in the normal Downloads folder. Android 8/9: Anything’s app-specific external Downloads folder, with no new storage permission. App-specific files may be gone if Anything is uninstalled.
- Android handles transfers/notifications in the background. The in-app queue shows up to 24 Android jobs belonging to Anything, their byte counts, and actual Android waiting/retry/failure states. Open Android downloads shows the system UI if present. This version has no explicit pause/resume, per-segment requests, stream capture, speed claims, or session-cookie handoff.
- HTTPS is enforced in native browser navigation, with mixed content blocked and app-wide cleartext disabled. Android’s DownloadProvider checks the app’s cleartext policy, including HTTPS→HTTP redirects. The address parser restricts ordinary hostname forms, which is not a DNS/IP security boundary.
- WebView cannot use local file/content access or native JavaScript interfaces. Third-party cookies, geolocation, media permission prompts, file upload, HTTP auth, WebView window creation, TLS error overrides, and automatic external app links are disabled. JavaScript and same-site storage remain enabled for ordinary sites; this is not private browsing. Android Safe Browsing is requested where available. The network browser is separate from HTML’s offline folder preview, which already blocks network loads.
- The system gets a normal uncredentialed GET. No cookies, authorization, referrer, or page-supplied headers are transferred. A server can redirect the system job to another HTTPS host. The user’s files and install/update APIs are not available to the webpage. A downloaded file is not guaranteed safe.
- Unsupported intentionally: custom ports, non-HTTPS addresses, IP literals/private suffix forms, Android deep links, browser-based file uploads, blob/data downloads, or sites that require a signed-in cookie. No remote content is embedded in this patch.

## Verification

`BrowserRulesTest` covers URL and filename inputs on the JVM. Build matched debug app/test artifacts and run the offline acceptance probe on the pinned disposable Android 15 image only:

```sh
./gradlew -PfastsearchApplicationId=com.callcraftstudio.anything.browser.fresh :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest
adb -s <disposable-emulator> shell am instrument -w -e emulatorShared true com.callcraftstudio.anything.browser.fresh.test/dev.fastsearch.android.BrowserOfflineProbe
```

The probe verifies no homepage or external intent URL is loaded, restrictions on the real WebView, rejection of malformed/file/internal URLs, confirmation for a manually entered HTTPS URL, and no change to Android’s queue after cancel. No network request or download happens in this probe. Actual HTTPS page rendering, completed/failed jobs, notifications, and Android 8/9 destinations still require disposable-device tests with a controlled HTTPS fixture.
