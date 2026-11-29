package dev.fastsearch.android;

import android.app.Activity;
import android.content.Intent;

/** Only a debug APK exposes the local script file picker. */
final class LocalScriptEntry {
    private LocalScriptEntry() {}
    static final boolean AVAILABLE = true;
    static final String LABEL = LocalScriptActivity.LABEL;
    static void open(Activity activity) {
        activity.startActivity(new Intent(activity, LocalScriptActivity.class));
    }
}
