package org.nearbyatlas;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.view.WindowInsets;
import android.widget.*;

final class AtlasLayout {
    static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    static void inset(Activity activity, LinearLayout view, int spacing) {
        int pad = dp(activity, spacing);
        view.setPadding(pad, pad, pad, pad);
        if (Build.VERSION.SDK_INT >= 30 && activity.getWindow().getInsetsController() != null) {
            int flags = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            activity.getWindow().getInsetsController().setSystemBarsAppearance(flags, flags);
        }
        if (Build.VERSION.SDK_INT >= 30) view.setOnApplyWindowInsetsListener((target, insets) -> {
            var safe = insets.getInsets(WindowInsets.Type.systemBars() |
                    WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            target.setPadding(safe.left + pad, safe.top + pad, safe.right + pad, safe.bottom + pad);
            return insets;
        });
    }

    static TextView title(Activity activity, String label) {
        TextView title = new TextView(activity);
        title.setText(label);
        title.setTextSize(25);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(Color.rgb(20, 47, 47));
        return title;
    }
}
