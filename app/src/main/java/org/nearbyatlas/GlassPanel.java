package org.nearbyatlas;

import android.app.*;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

final class GlassPanel {
    static boolean dark(Activity activity) {
        return (activity.getResources().getConfiguration().uiMode & 0x30) == 0x20;
    }

    static GradientDrawable surface(Activity activity, int fill, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(AtlasLayout.dp(activity, radius));
        shape.setStroke(AtlasLayout.dp(activity, 1), stroke);
        return shape;
    }

    static void show(Activity activity, String title, String[] labels, java.util.function.IntConsumer callback) {
        Dialog dialog = new Dialog(activity);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = AtlasLayout.dp(activity, 16);
        panel.setPadding(pad, pad, pad, pad);
        panel.setBackground(surface(activity, dark(activity) ? 0xe62a342b : 0xecf0f2e8, 0x8887957b, 24));
        panel.addView(AtlasLayout.title(activity, title));
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            Button row = new Button(activity);
            row.setAllCaps(false);
            row.setText(labels[i]);
            row.setOnClickListener(view -> { dialog.dismiss(); callback.accept(index); });
            rows.addView(row);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(rows);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setDimAmount(0.2f);
        dialog.show();
        window.setLayout(Math.min(AtlasLayout.dp(activity, 460),
                activity.getResources().getDisplayMetrics().widthPixels - 2 * pad), -2);
    }
}
