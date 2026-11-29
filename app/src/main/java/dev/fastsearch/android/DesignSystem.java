package dev.fastsearch.android;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Native components for opt-in workflow migrations. UiTheme remains the source of color roles. */
final class DesignSystem {
    static final int TOUCH_MIN_DP = 48;
    static final int SPACE_SMALL_DP = 4;
    static final int SPACE_MEDIUM_DP = 8;
    static final int SPACE_LARGE_DP = 16;
    static final int ACTION_RADIUS_DP = 14;
    private static final int BODY_SP = 14;
    private static final int CAPTION_SP = 13;

    private DesignSystem() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static TextView body(Context context, UiTheme theme, boolean secondary) {
        TextView view = new TextView(context);
        view.setTextColor(secondary ? theme.muted : theme.ink);
        view.setTextSize(secondary ? CAPTION_SP : BODY_SP);
        // System fallback is needed for scripts not covered by the bundled Inter font.
        view.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        return view;
    }

    static Button action(Context context, UiTheme theme, boolean primary) {
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setTextSize(BODY_SP);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinHeight(dp(context, TOUCH_MIN_DP));
        button.setMinimumHeight(dp(context, TOUCH_MIN_DP));
        button.setGravity(Gravity.CENTER);
        button.setPaddingRelative(dp(context, SPACE_LARGE_DP), dp(context, SPACE_MEDIUM_DP),
                dp(context, SPACE_LARGE_DP), dp(context, SPACE_MEDIUM_DP));
        button.setTextColor(new ColorStateList(
                new int[][] {new int[] {-android.R.attr.state_enabled}, new int[0]},
                new int[] {theme.muted, primary ? theme.primaryInk() : theme.ink}));
        GradientDrawable fill = primary ? theme.primaryAction(dp(context, ACTION_RADIUS_DP))
                : AppSheet.shape(Color.TRANSPARENT, dp(context, ACTION_RADIUS_DP));
        GradientDrawable inactive = AppSheet.shape(theme.skeleton, dp(context, ACTION_RADIUS_DP));
        android.graphics.drawable.StateListDrawable state = new android.graphics.drawable.StateListDrawable();
        state.addState(new int[] {-android.R.attr.state_enabled}, inactive);
        state.addState(new int[0], fill);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.line), state, null));
        return button;
    }

    /** A persistent, touch-friendly action and summary. Height follows text/font scaling. */
    static final class ActionFooter extends LinearLayout {
        final TextView summary;
        final Button primary;

        ActionFooter(Context context, UiTheme theme) {
            super(context);
            setOrientation(VERTICAL);
            setPadding(0, dp(context, SPACE_SMALL_DP), 0, dp(context, SPACE_SMALL_DP));
            View divider = new View(context);
            divider.setBackgroundColor(theme.line);
            divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(divider, new LayoutParams(-1, dp(context, 1)));
            summary = body(context, theme, true);
            summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            LayoutParams summaryLayout = new LayoutParams(-1, -2);
            summaryLayout.topMargin = dp(context, SPACE_MEDIUM_DP);
            addView(summary, summaryLayout);
            primary = action(context, theme, true);
            LayoutParams actionLayout = new LayoutParams(-1, -2);
            actionLayout.topMargin = dp(context, SPACE_MEDIUM_DP);
            addView(primary, actionLayout);
        }
    }
}
