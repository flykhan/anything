package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

/** Debug UI smoke probe; never creates or uses a script from real storage. */
public final class LocalScriptUiProbe extends Instrumentation {
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle report = new Bundle();
        Activity screen = null;
        boolean passed = false;
        try {
            Context context = getTargetContext();
            if (!BuildConfig.DEBUG || !context.getPackageName().endsWith(".fresh"))
                throw new AssertionError("Only an isolated debug package may run this probe.");
            Intent open = new Intent(context, LocalScriptActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .setData(Uri.parse("content://invalid.scratch.example/document/primary:never.sh"))
                    .putExtra("script", "echo must-never-appear");
            screen = startActivitySync(open);
            Activity current = screen;
            runOnMainSync(() -> {
                View root = current.getWindow().getDecorView();
                Button run = findButton(root, "Run once");
                if (findButton(root, "Choose .sh") == null || run == null || run.isEnabled())
                    throw new AssertionError("Chooser visible; input extras must not enable execution.");
            });
            passed = true;
            report.putString("stream", "PASS Local Script opens with Run disabled and ignores unsolicited Intent data.\n");
        } catch (Throwable failure) {
            java.io.StringWriter text = new java.io.StringWriter();
            failure.printStackTrace(new java.io.PrintWriter(text));
            report.putString("stream", text.toString());
        } finally {
            if (screen != null) { Activity current = screen; runOnMainSync(current::finish); }
        }
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, report);
    }

    private static Button findButton(View view, String label) {
        if (view instanceof Button && label.contentEquals(((Button)view).getText())) return (Button)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                Button result = findButton(group.getChildAt(i), label);
                if (result != null) return result;
            }
        }
        return null;
    }
}
