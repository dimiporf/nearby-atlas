package org.nearbyatlas;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared sizing, inset, icon, and title helpers for ATLAS screens. */
final class AtlasLayout {
    static void icon(Activity activity, Button button, int resource) {
        var drawable = activity.getDrawable(resource).mutate();
        drawable.setTint(GlassPanel.dark(activity) ? 0xffd8cf9a : 0xff533d27);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(drawable, null, null, null);
        button.setCompoundDrawablePadding(dp(activity, 6));
    }

    static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    static void inset(Activity activity, LinearLayout view, int spacing) {
        activity.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int pad = dp(activity, spacing);
        view.setPadding(pad, pad, pad, pad);
        // Keep content clear of system bars, cutouts, and the on-screen keyboard.
        if (Build.VERSION.SDK_INT >= 30) view.setOnApplyWindowInsetsListener((target, insets) -> {
            var safe = insets.getInsets(WindowInsets.Type.systemBars() |
                    WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            target.setPadding(safe.left + pad, safe.top + pad, safe.right + pad, safe.bottom + pad);
            return insets;
        });
    }

    static TextView title(Activity activity, String label) {
        TextView title = new TextView(activity);
        title.setAccessibilityHeading(true);
        title.setText(label); title.setGravity(android.view.Gravity.CENTER);
        title.setTextSize(25);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(GlassPanel.dark(activity) ? Color.rgb(216, 207, 154) : Color.rgb(64, 46, 31));
        return title;
    }
}
