package dev.fastsearch.android;

import android.app.Dialog;
import android.text.Spanned;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.TextView;
import java.util.WeakHashMap;

/**
 * Translates text that is already inside a view. Screens build their labels from variables and
 * constants, so wrapping the call sites alone cannot reach every string; this pass runs after each
 * layout and swaps any known English label for its Chinese form.
 */
final class UiText {
    private static final WeakHashMap<View, ViewTreeObserver.OnGlobalLayoutListener> HOOKS = new WeakHashMap<>();
    private static boolean busy;

    private UiText() {
    }

    static void install(Dialog dialog) {
        if (dialog == null || dialog.getWindow() == null) return;
        install(dialog.getWindow().getDecorView());
    }

    static void install(final View decor) {
        if (decor == null) return;
        ViewTreeObserver observer = decor.getViewTreeObserver();
        if (!observer.isAlive()) return;
        ViewTreeObserver.OnGlobalLayoutListener previous = HOOKS.get(decor);
        if (previous != null) observer.removeOnGlobalLayoutListener(previous);
        ViewTreeObserver.OnGlobalLayoutListener hook = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                translate(decor);
            }
        };
        observer.addOnGlobalLayoutListener(hook);
        HOOKS.put(decor, hook);
        translate(decor);
    }

    private static void translate(View root) {
        if (root == null || busy) return;
        busy = true;
        try {
            walk(root);
        } catch (RuntimeException ignored) {
            // A view can detach while the tree is being walked.
        } finally {
            busy = false;
        }
    }

    private static void walk(View view) {
        walk(view, false);
    }

    /**
     * Rows of a list hold user data: file names, folder names, contact names. Those must never be
     * translated, so anything inside an adapter view is left alone. Menu rows translate their own
     * titles before they are handed to the list.
     */
    private static void walk(View view, boolean inList) {
        if (view == null) return;
        boolean list = inList || view instanceof android.widget.AdapterView;
        if (view instanceof TextView && !list) {
            TextView text = (TextView) view;
            CharSequence hint = text.getHint();
            if (hint != null && hint.length() > 0) {
                String zh = I18n.t(hint.toString());
                if (!zh.equals(hint.toString())) text.setHint(zh);
            }
            if (!(text instanceof EditText) && !hasSpans(text.getText())) {
                CharSequence current = text.getText();
                if (current != null && current.length() > 0) {
                    String zh = I18n.t(current.toString());
                    if (!zh.equals(current.toString())) text.setText(zh);
                }
            }
            CharSequence description = text.getContentDescription();
            if (description != null && description.length() > 0) {
                String zh = I18n.t(description.toString());
                if (!zh.equals(description.toString())) text.setContentDescription(zh);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) walk(group.getChildAt(i), list);
        }
    }

    /** Highlighted search results and syntax colours are spans; replacing the text would lose them. */
    private static boolean hasSpans(CharSequence text) {
        if (!(text instanceof Spanned)) return false;
        Spanned spanned = (Spanned) text;
        return spanned.nextSpanTransition(0, spanned.length(), null) < spanned.length();
    }
}