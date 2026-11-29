# Browser and downloads: QA

## Offline Android probe

Build the ordinary GitHub debug app and test APK with application ID
`com.callcraftstudio.anything.browser.fresh` and the normal, pinned dependencies.
Use only the designated disposable Android 15 image; the probe also verifies
its package, image and caller internally. Start with no installed app jobs
and leave the guest offline. Do not install over the public application.

```sh
adb -s "${DISPOSABLE_ANDROID_SERIAL:?}" shell am instrument -w -r \
  -e emulatorShared true \
  com.callcraftstudio.anything.browser.fresh.test/dev.fastsearch.android.BrowserOfflineProbe
```

The probe uses the real toolbar and tab picker. For synthetic accepted URLs it blocks
WebView networking before submission. It covers blocked addresses, no navigation while
typing, Google/URL submission, separate WebViews and addresses, inactive chrome
callbacks, tab switch/close, and download review cancellation, compact control geometry, and explicit local bookmark save/open/remove using a synthetic commit callback. It is not a live
browsing or history-loading test.

## Optional live smoke on an explicitly authorized isolated QA install

1. From Anything's **Browser and downloads**, type `Android Developers WebView`.
   Verify typing alone does not navigate, then submit with **Go**. In the address
   bar expect an HTTPS `www.google.com/search?q=…` target and actual results.
   Google may display a consent page or challenge; log that separately if it
   prevents checking the results.
2. Open `developer.android.com/reference/android/webkit/WebView` directly. Verify
   the address isn't a Google search, follow a visible HTTPS documentation link,
   then use the **Back** icon, **Page actions (⋯) → Forward**, and the **Reload** icon. Confirm the page and address
   change together and Reload keeps the same destination.
3. Choose **Browser tabs → New tab**. Confirm the new address starts blank. Open
   `https://example.com/` there. Switch to the documentation tab and back; verify
   the tabs retain different addresses and that Back/Forward use only the current
   tab's history. Type a synthetic draft without submitting, switch away and
   back, and verify the draft was retained without opening a page.
4. Close one tab through **Browser tabs → Close current**. Confirm the remaining tab
   is still usable and **Page actions (⋯) → Downloads** remains a separate surface.
5. Submit `http://example.com/` and a synthetic entry such as
   `name@example.com`. Both should be blocked without a Google navigation.
   In **Downloads → Add link**, confirm a synthetic custom-port download URL is rejected
   before approval. Do not approve real transfers for this smoke.
6. On the committed Example page, choose the **Bookmarks** icon → **Save page**.
   Open the saved page from the list, then remove only the synthetic entry.
   Nothing should be saved automatically while browsing or drafting.

Only public HTTPS URLs are supported. Explicit HTTP, local/IP/credential URLs
and malformed URL-like input are rejected rather than forwarded to Google.
Public high HTTPS ports are for top-level browsing and same-origin page assets,
not direct downloads. Tab titles and drafts are kept in memory for the current
activity only. Tabs share the app's existing WebView origin storage; they are
not incognito profiles. This browser uses Android System WebView, not Chrome's
extensions, sync, browser accounts, popup windows, or permission features.

Bookmarks are a bounded list of URLs explicitly saved on this device. They do not create a browser history or sync with Google. The compact toolbar has a 54dp address row and a 48dp icon row, plus a transient 3dp progress line.

On a public HTTPS page, long-press a plain HTTPS hyperlink with no query or fragment. **Link actions → Download link…** should show a separate review, then cancel. No download should be queued until confirmed. A webpage link may be HTML rather than the intended file.

For contextual media, use an explicitly authorized public HTTPS QA page declaring
direct file URLs in visible `<video src>`, `<video><source src>`, or `<a download>`
markup. **Page actions (⋯) → Video downloads** inspects the current page only after
tapping. Verify declared file format, actual public host when different, and quality
only if declared. Tap a row to enter review; only **Direct download** is offered
for detected video files. Cancel: the player stays on the page and nothing queues.
Switch tabs or change page during inspection to check stale results are discarded.
Requests, playback, DRM, account/session credentials and signed URLs are not captured.

### Compact browser controls

On a public HTTPS page long enough to scroll, press and drag up over actual page content, until the page advances roughly 60 dp, then lift. The expanded 100 dp toolbar should reduce to a persistent 48 dp host button. Tap that host button or scroll back toward the top; both reveal the full controls. Short touch jitter, horizontal gestures, pinch, scripted page jumps and flings without a qualifying touch do not trigger auto-hide. Page actions offers **Keep controls visible** for the current browser window. Address editing, loading, load errors, approval sheets, Downloads, and Android touch exploration keep the controls shown. All touch targets remain at least 48 dp. This is an Android/WebView smoke checklist, not a rendered test result.

### Page tools, boundaries and regression checklist

- **Find in page:** open Page actions on a committed page and search a word on that page. Confirm the match number and both arrows, escape with Close or Android Back, and repeat in a different tab to verify the query is not carried across tabs. Ctrl+F starts in-page search and Ctrl+L focuses the address with a hardware keyboard. This uses WebView's local rendered-page find; it does not submit a search query to a server. No draft is saved. Try typing two different phrases quickly, switching page/tab mid-search, and opening a download dialog.
- **Desktop site:** on a finished, supported page, confirm the Desktop site request. Verify the currently selected tab requests a desktop user agent with its actual engine version and a wider viewport. Other tabs keep their own setting. Returning to the mobile layout restores the original settings. The site may still show its mobile layout, and this is not Chrome's desktop mode, extensions or sync. Use a public static page for testing; the action revisits the link and does not replay a previously submitted form.
- **Copy/Share link:** choose from Page actions on a committed HTTPS page, inspect the explicit confirmation, cancel once, then test a harmless link. Copy uses a sensitive clipboard label where supported; Share displays the Android chooser and only shares the confirmed address. Never test on a privately signed URL. Switching tabs or navigating before confirming invalidates the old dialog.
- No new capabilities for popups, downloads, website permissions, filesystem, uploads, history syncing, sign-in automation, DRM or arbitrary video streams. WebView's local find and desktop request are based on the installed platform engine and don't establish cross-site/device parity.

### Full-browser fallback and closed tabs

- On a finished, warning-free committed HTTPS page, choose **Page actions → Open in browser…**. Review the exact address and cancel once. Confirmation shows Android's normal link chooser. A browser can be chosen if available; apps registered to handle the given link may also appear. Anything does not attach credentials, cookies, app-supplied referrer, headers, clipboard data, or URI grants. No launch occurs from loading a page, accepting address input, or seeing a TLS/Safe Browsing/error notice. Check that no fallback appears for those refused pages.
- Close a tab on a simple public article and open **Tabs → Reopen closed tab…**. Cancel the review once; the old page must remain closed. Confirm once, verify it opens as a fresh GET, and verify that there is no previous history or saved form. This session-only convenience remembers at most four finished, verified addresses, excluding queries, fragments, path parameters and very long addresses. It never remembers edited address drafts. The tab list does not expose recently closed URLs; the chosen one appears only in the explicit confirmation. **Clear closed tabs** drops that in-memory queue. It is not restored after the Browser activity is recreated.
- Host: `bash scripts/test-browser-closed-tabs.sh`. The guarded offline Android probe also checks the intent envelope, cancellation, and a synthetic reopen with WebView networking blocked. Inspecting its source/build is not device proof or a test of which apps a particular Android chooser lists.

### HTML player fullscreen

- On a finished, warning-free public HTTPS page that has a compatible HTML player, tap the player's own fullscreen control. The browser hosts Android WebView's full-screen custom view. The native **Exit fullscreen** and exact top-level HTTPS host remain visible above the page's content, and Android Back remains available. WebView does not identify the initiating DOM element; this mechanism is not a claim that every site, player or video codec works.
- Test native Exit, Android Back, and the player's own exit separately. They should return to the same tab and scroll without reloading. Cover pause, navigation, orientation recreation and renderer termination: the overlay must be removed, and old requests may not reappear. Web pages do not control the app's orientation. Android configuration recreation dismisses fullscreen and retains the browser's existing policy of not restoring old addresses.
- Only a single recent unobscured tap from a real touchscreen/stylus or supported hardware key in the same committed tab can authorize entry. Verify scripted state changes without that input, long presses and obscured or canceled gestures cannot take over. Screen-reader activation or input that does not produce an eligible WebView event can be declined; the external browser option remains available for ordinary eligible pages. This does not grant new media, site, popup, filesystem, or download capabilities.
- `scripts/test-browser-fullscreen.sh` checks the pure gesture model. The separately guarded BrowserOfflineProbe exercises accepted/rejected/finished lifecycle and native labels using a synthetic custom view and an explicitly injected test-only token, not a hardware gesture, genuine HTML video or real network. Android WebChromeClient contract: https://developer.android.com/reference/android/webkit/WebChromeClient

**Fullscreen assistance:** If your input does not produce an eligible WebView gesture (for example, some accessibility input), open **Page actions → Fullscreen assistance**, then activate the player's own fullscreen control within 15 seconds. If Android WebView supplies a fullscreen request for that exact current page, a native origin review appears. It still requires **Enter fullscreen** within 20 seconds. The setup authorizes one review only, not fullscreen itself. Cancel, Back, navigation, tab changes and Activity pause revoke it. A normal physical tap still enters directly, and unarmed website callbacks cannot open a prompt. When WebView never emits a custom-view callback (some players use only page/DOM styling), the assistant does not fabricate a native view; use **Open in browser…** instead. The compiled, guarded offline probe simulates callback delivery to check the native review flow without claiming real video or screen-reader playback.
