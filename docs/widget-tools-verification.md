# Anything Tools widget

Add **Anything Tools** from **More actions → Home screen widgets → Add Tools**
or from the Android launcher’s Widgets picker. The default is four columns by
two rows where supported. The gear configures that instance. **Folder shortcut**
opens a folder in Anything, **Storage** opens the live volume overview, and
**Cleaner** opens review, never a background scan or deletion.

**Show storage space** is off by default, including for widgets already on
the home screen. Turn it on in the gear panel and tap **Save widget**. The
Storage tile shows approximately how much space is free and a thin usage bar.
TalkBack gets the percentage as well. This describes primary internal storage,
not removable volumes, files this app owns, or space Cleaner can recover. Turn
it off with the same control; the launcher receives a generic Storage tile
again. Each widget has its own setting.

No file/folder names, paths, thumbnails, history, URI grants, or credentials
are sent to the launcher. This is a home-screen widget, not a lock-screen
widget. If a host reports any other category, Anything hides the reading.
Do not enable the estimate on a shared home screen if storage usage is
sensitive; launcher caching and screen captures are outside the app’s control.
Deleting or restoring a widget removes preferences and click tokens; the
opt-in does not follow a restored widget ID.

The reading uses one low-cost Android [filesystem capacity query](https://developer.android.com/reference/android/os/StatFs)
per update batch with at least one opted-in home instance. It does not query the
file index, list directories, scan, request permission, or use root. The widget
requests Android’s [30-minute minimum update interval](https://developer.android.com/develop/ui/views/appwidgets/advanced#determine-how-often-to-update-a-widget);
the launcher and battery policy can delay it. The Storage button opens a fresh
in-app measurement even if the widget’s estimate has not refreshed. If primary
storage is unavailable, the widget says so rather than retaining a number.

The folder picker uses the existing non-root directory reader. It accepts
visible shared folders within the primary volume, not Android-managed
directories or symbolic aliases. If a saved folder is no longer available,
the widget offers reconfiguration. An unconfigured Folder shortcut opens the
gear panel. Saving with no folder chosen selects Internal storage.

## Verification

Run `scripts/test-widget-tools-storage.sh` for host capacity, privacy, folder
policy, and initial resource checks.

The **tools-storage-host** instrumentation phase uses two real Android
AppWidgetHost bindings and their RemoteViews, changes the checkbox using the
actual gear panel, simulates a non-home category option, checks per-instance
opt-in/out, and taps the actual Storage action. Build with a debug-only app ID
ending in `.fresh`, install its test APK, and run with a clean English device
or test guest using that isolated app. Android may show host binding consent
for the instrumentation app. The test removes only its own widget IDs.

```sh
adb shell am instrument -w -e phase tools-storage-host \
  <test-package>/dev.fastsearch.android.WidgetProbe
```

Before production release, also check the actual home screen and launcher
picker on the supported hardware: place and resize Tools alongside existing
Search/Files widgets, test light/dark, large text and TalkBack, and test the
gear, folder, Storage and Cleaner routes. Remove the widget, place it again,
and verify capacity starts hidden. Compare the estimate against the in-app
live reading and check that in-app storage works whether the estimate is on
or off. Android host instrumentation does not certify OEM launcher layout or
battery refresh delivery.
