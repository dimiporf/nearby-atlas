package org.nearbyatlas;

import android.app.Dialog;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** A scrollable map sheet whose controls remain reachable in landscape and at large font sizes. */
final class MapPanel extends Dialog {
    final LinearLayout content;
    final int ink;
    final int muted;
    final String panelKind;
    org.maplibre.android.geometry.LatLng savedCenter;
    String savedRadius;
    private final android.app.Activity activity;
    private final int maxWidth;
    private final LinearLayout frame;

    MapPanel(android.app.Activity activity, String title) {
        this(activity, title, 460);
    }

    MapPanel(android.app.Activity activity, String title, int maxWidth) {
        this(activity, title, maxWidth, "generic");
    }

    MapPanel(android.app.Activity activity, String title, int maxWidth, String panelKind) {
        super(activity);
        this.maxWidth = maxWidth;
        this.panelKind = panelKind;
        this.activity = activity;
        boolean dark = GlassPanel.dark(activity);
        ink = dark ? 0xffeee9d5 : 0xff362a1e;
        muted = dark ? 0xffc7c9b6 : 0xff5d4d3a;
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setSaveEnabled(true);
        int pad = AtlasLayout.dp(activity, 16);
        int vertical = activity.getResources().getConfiguration().screenHeightDp < 450
                ? AtlasLayout.dp(activity, 6) : pad;
        content.setPadding(pad, vertical, pad, vertical);
        frame = new LinearLayout(activity);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackground(new FieldCamo(activity, true, 8));
        if (title != null) {
            var heading = AtlasLayout.title(activity, title);
            heading.setTextColor(ink);
            heading.setAccessibilityHeading(true);
            content.addView(heading);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.setSaveEnabled(true);
        scroll.addView(content);
        frame.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        setContentView(frame);
    }

    void action(String label, Runnable onClick) {
        addAction(content, label, onClick);
    }

    void actionPair(String first, Runnable onFirst, String second, Runnable onSecond) {
        LinearLayout row = new LinearLayout(activity);
        content.addView(row);
        addAction(row, first, onFirst);
        addAction(row, second, onSecond);
        int gap = AtlasLayout.dp(activity, 6);
        for (int i = 0; i < row.getChildCount(); i++) {
            var size = new LinearLayout.LayoutParams(0, -2, 1);
            size.topMargin = gap;
            if (i > 0) size.setMarginStart(gap);
            row.getChildAt(i).setLayoutParams(size);
        }
    }

    void footerAction(String label, Runnable onClick) {
        LinearLayout footer = new LinearLayout(activity);
        int inset = AtlasLayout.dp(activity, 16);
        footer.setPadding(inset, 0, inset, inset);
        frame.addView(footer);
        addAction(footer, label, onClick);
    }

    private void addAction(LinearLayout parent, String label, Runnable onClick) {
        Button button = new Button(activity);
        button.setText(label);
        button.setMinHeight(AtlasLayout.dp(activity, 48));
        button.setBackgroundTintList(null);
        button.setBackgroundResource(R.drawable.field_key);

        button.setOnClickListener(v -> onClick.run());
        var size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = AtlasLayout.dp(activity, 6);
        parent.addView(button, size);
    }

    @Override public void show() {
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND |
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setDimAmount(.5f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        super.show();
        int available = Math.max(1, AtlasLayout.dp(activity, activity.getResources().getConfiguration().screenWidthDp) - AtlasLayout.dp(activity, 32));
        window.setLayout(Math.min(AtlasLayout.dp(activity, maxWidth), available), -2);
    }

    @Override protected void onStart() {
        super.onStart();
        // AtlasActivity saves and restores these dialogs across a configuration change.
        if (activity instanceof AtlasActivity) ((AtlasActivity) activity).trackPanel(this, true);
    }

    @Override protected void onStop() {
        if (activity instanceof AtlasActivity) ((AtlasActivity) activity).trackPanel(this, false);
        super.onStop();
    }

    static void choose(android.app.Activity activity, String title, String[] choices,
                       java.util.function.IntConsumer onChoice) {
        MapPanel sheet = new MapPanel(activity, title);
        for (int i = 0; i < choices.length; i++) {
            int index = i;
            sheet.action(choices[i], () -> {
                sheet.dismiss();
                onChoice.accept(index);
            });
        }
        sheet.action("Cancel", sheet::dismiss);
        sheet.show();
    }
}
