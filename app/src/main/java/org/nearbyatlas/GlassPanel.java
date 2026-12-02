package org.nearbyatlas;

import android.app.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Shared themed surfaces and compact, scrollable dialogs used throughout the app. */
final class GlassPanel {
    static boolean dark(Activity activity) {
        return (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static GradientDrawable surface(Activity activity, int fill, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(AtlasLayout.dp(activity, radius));
        shape.setStroke(AtlasLayout.dp(activity, 1), stroke);
        return shape;
    }

    static LinearLayout panel(Activity activity) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = AtlasLayout.dp(activity, 16);
        panel.setPadding(pad, pad, pad, pad);
        panel.setBackground(new FieldCamo(activity, true, 10));
        return panel;
    }

    static Dialog open(Activity activity, View content) {
        Dialog dialog = new Dialog(activity);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setDimAmount(0.5f);
        dialog.show();
        int available = activity.getResources().getDisplayMetrics().widthPixels;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = activity.getWindowManager().getCurrentWindowMetrics();
            var insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            available = metrics.getBounds().width() - insets.left - insets.right;
        }
        int margin = AtlasLayout.dp(activity, 16);
        // Cap dialog width and preserve a safe margin around cutouts and system bars.
        window.setLayout(Math.min(AtlasLayout.dp(activity, 460), Math.max(1, available - 2 * margin)), -2);
        return dialog;
    }

    static void show(Activity activity, String title, String[] labels, java.util.function.IntConsumer callback) {
        LinearLayout panel = panel(activity);
        panel.addView(AtlasLayout.title(activity, title));
        Dialog dialog = open(activity, panel);
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            Button row = new Button(activity);
            row.setAllCaps(false);
            row.setText(labels[i]);
            row.setMinHeight(AtlasLayout.dp(activity, 48));
            row.setBackgroundTintList(null);
            row.setOnClickListener(view -> { dialog.dismiss(); callback.accept(index); });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
            size.topMargin = AtlasLayout.dp(activity, 8);
            panel.addView(row, size);
        }
    }
}
