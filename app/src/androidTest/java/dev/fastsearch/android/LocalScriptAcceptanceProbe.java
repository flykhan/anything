package dev.fastsearch.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.widget.Button;
import android.widget.TextView;

import java.util.List;
import java.util.function.BooleanSupplier;

/** Real stock DocumentsUI + trusted local SAF + explicit consent + bounded interpreter. Emulator fixture only. */
public final class LocalScriptAcceptanceProbe extends Instrumentation {
    static final String PACKAGE = "com.callcraftstudio.anything.terminal.fresh";
    static final String GOOD = "anything-acceptance.sh";
    static final String BLOCKED = "anything-blocked.sh";
    static final String GOOD_BODY = "#!/system/bin/sh\nTITLE='anything acceptance'\nprintf '%s\\n' \"$TITLE\"\nexit 23\n";
    static final String BLOCKED_BODY = "echo blocked marker > should-not-write.txt\n";
    private static final String EXPECTED_OUTPUT = "anything acceptance\n";

    private UiAutomation automation;
    private Context context;
    private Activity screen;
    private int assertions;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        boolean passed = false;
        try {
            context = getTargetContext();
            require(BuildConfig.DEBUG && PACKAGE.equals(context.getPackageName()), "exact isolated .fresh package");
            // The guard rejects ordinary hardware even if it has this debug package installed.
            require("goldfish".equals(android.os.Build.HARDWARE) || "ranchu".equals(android.os.Build.HARDWARE),
                    "approved emulator only");
            automation = getUiAutomation();
            AccessibilityServiceInfo config = automation.getServiceInfo();
            config.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            automation.setServiceInfo(config);
            runOnMainSync(() -> LocalScriptActivity.setInitialFolderForProbe(context, true));
            screen = startActivitySync(new Intent(context, LocalScriptActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(() -> buttonState("Choose .sh", true), "initial chooser enabled");
            require(buttonState("Run once", false), "no automatic or staged run on Activity launch");

            pick(GOOD);
            await(() -> buttonState("Run once", true), "trusted picker result becomes runnable");
            require(hasText(GOOD_BODY), "complete exact preview");
            require(!hasText(EXPECTED_OUTPUT) && !hasText("Finished · Exit 23"), "preview does not execute");

            press("Run once");
            await(() -> containsActiveText("Run the reviewed script once?", PACKAGE), "real consent dialog");
            clickDialogButton("Cancel", "android:id/button2");
            await(() -> !containsActiveText("Run the reviewed script once?", PACKAGE)
                    && buttonState("Run once", true), "cancel closes dialog and preserves chosen source");
            require(!hasText(EXPECTED_OUTPUT) && !hasText("Finished · Exit 23"), "deny does not execute");

            press("Run once");
            await(() -> containsActiveText("Run the reviewed script once?", PACKAGE), "fresh consent required");
            clickDialogButton("Run once", "android:id/button1");
            await(() -> hasText("Finished · Exit 23") && hasText(EXPECTED_OUTPUT), "real stdout and nonzero process-like exit status");

            pick(BLOCKED);
            await(() -> hasText(BLOCKED_BODY), "unsupported file remains fully previewable");
            require(buttonState("Run once", false), "redirect is blocked before consent/run");
            require(textStartsWith("Preview only. Line 1:"), "specific blocked syntax reported");
            require(!hasText(EXPECTED_OUTPUT), "stale output not shown for new script");
            passed = true;
            result.putString("stream", "PASS " + assertions
                    + " real Android script picker, read, review, consent, output, exit and redirect assertions.\n");
        } catch (Throwable failure) {
            java.io.StringWriter trace = new java.io.StringWriter();
            failure.printStackTrace(new java.io.PrintWriter(trace));
            result.putString("stream", trace.toString());
        } finally {
            if (screen != null) runOnMainSync(screen::finish);
            if (automation != null) {
                runOnMainSync(() -> LocalScriptActivity.setInitialFolderForProbe(context, false));
            }
        }
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void pick(String name) {
        press("Choose .sh");
        // System still controls the selection and URI grant. The initial-folder hint only
        // removes OEM/language-dependent drawer navigation on the stock test image.
        await(() -> clickAccessibility(name, null), "stock Files picker chooses synthetic " + name);
    }

    private void clickDialogButton(String label, String platformId) {
        await(() -> {
            if (!containsActiveText("Run the reviewed script once?", PACKAGE)) return false;
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root == null || root.getPackageName() == null || !PACKAGE.contentEquals(root.getPackageName()))
                return false;
            // AlertDialog's platform Button style may expose uppercase text through accessibility.
            // Select only the known button inside the exact consent window, not a behind-dialog row.
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(platformId)) {
                if (approvedButton(node, label)) return true;
            }
            return clickExactDialogButton(root, label);
        }, "activate actual dialog control " + label);
    }

    private static boolean clickExactDialogButton(AccessibilityNodeInfo node, String label) {
        if (node == null) return false;
        if (approvedButton(node, label)) return true;
        for (int i=0; i<node.getChildCount(); i++) {
            if (clickExactDialogButton(node.getChild(i), label)) return true;
        }
        return false;
    }

    private static boolean approvedButton(AccessibilityNodeInfo node, String label) {
        return node.getClassName() != null && "android.widget.Button".contentEquals(node.getClassName())
                && node.getText() != null && label.equalsIgnoreCase(node.getText().toString().trim())
                && node.isVisibleToUser() && node.isEnabled() && node.isClickable()
                && node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private boolean containsActiveText(String label, String exactPackage) {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null || root.getPackageName() == null || !exactPackage.contentEquals(root.getPackageName())) return false;
        for (AccessibilityNodeInfo match : root.findAccessibilityNodeInfosByText(label))
            if (match.getText() != null && label.contentEquals(match.getText())) return true;
        return false;
    }

    private boolean clickAccessibility(String label, String exactPackage) {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null || root.getPackageName() == null) return false;
        String active = root.getPackageName().toString();
        if (exactPackage != null ? !exactPackage.equals(active)
                : !("com.android.documentsui".equals(active) || "com.google.android.documentsui".equals(active)))
            return false;
        List<AccessibilityNodeInfo> possibilities = root.findAccessibilityNodeInfosByText(label);
        for (AccessibilityNodeInfo node : possibilities) {
            if (node.getText() == null || !label.contentEquals(node.getText()) || !node.isVisibleToUser()) continue;
            for (int hops = 0; node != null && hops < 6; hops++, node = node.getParent())
                if (node.isEnabled() && node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return false;
    }

    private void press(String label) {
        require(onMain(() -> {
            View view = find(screen.getWindow().getDecorView(), label, true, false);
            return view != null && view.isEnabled() && view.performClick();
        }), "press actual activity button " + label);
    }

    private boolean buttonState(String label, boolean enabled) {
        return onMain(() -> {
            View view = find(screen.getWindow().getDecorView(), label, true, false);
            return view != null && view.isEnabled() == enabled;
        });
    }

    private boolean hasText(String text) {
        return onMain(() -> find(screen.getWindow().getDecorView(), text, false, false) != null);
    }

    private boolean textStartsWith(String beginning) {
        return onMain(() -> find(screen.getWindow().getDecorView(), beginning, false, true) != null);
    }

    private static View find(View view, String label, boolean button, boolean prefix) {
        if (view instanceof TextView && (!button || view instanceof Button) && view.getVisibility() == View.VISIBLE) {
            String text = ((TextView) view).getText().toString();
            if (prefix ? text.startsWith(label) : label.equals(text)) return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), label, button, prefix);
                if (result != null) return result;
            }
        }
        return null;
    }

    private boolean onMain(BooleanSupplier test) {
        boolean[] result = {false};
        runOnMainSync(() -> result[0] = test.getAsBoolean());
        return result[0];
    }

    private void await(BooleanSupplier condition, String description) {
        long until = SystemClock.elapsedRealtime() + 15_000;
        while (SystemClock.elapsedRealtime() < until) {
            if (condition.getAsBoolean()) { assertions++; return; }
            SystemClock.sleep(75);
        }
        throw new AssertionError("Timeout: " + description);
    }

    private void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        assertions++;
    }
}
