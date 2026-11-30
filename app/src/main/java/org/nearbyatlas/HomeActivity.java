package org.nearbyatlas;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;

public final class HomeActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        AtlasLayout.inset(this, page, 20);
        boolean dark = GlassPanel.dark(this);
        page.setBackground(new AtlasBackdrop(dark, getResources().getDisplayMetrics().density));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        FrameLayout stage = new FrameLayout(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        int gutter = AtlasLayout.dp(this, 12);
        content.setPadding(gutter, gutter, gutter, gutter);
        ImageView emblem = new ImageView(this);
        emblem.setImageResource(R.drawable.ic_atlas);
        int size = AtlasLayout.dp(this, 132);
        emblem.setBackground(GlassPanel.surface(this, dark ? 0x99243125 : 0xccf2f4e7,
                dark ? 0xff728368 : 0xff94a48b, 28));
        emblem.setClipToOutline(true);
        emblem.setPadding(gutter, gutter, gutter, gutter);
        content.addView(emblem, new LinearLayout.LayoutParams(size, size));
        TextView title = AtlasLayout.title(this, "ATLAS");
        title.setTextSize(52);
        title.setLetterSpacing(0.18f);
        title.setGravity(Gravity.CENTER);
        var titleBounds = new LinearLayout.LayoutParams(-1, -2);
        titleBounds.topMargin = gutter;
        titleBounds.bottomMargin = AtlasLayout.dp(this, 16);
        content.addView(title, titleBounds);
        section(content, "MAPS", "Offline areas, compass and saved pins", AtlasActivity.class);
        section(content, "INTERCOM", "Nearby messages and push-to-talk", RadioActivity.class);
        int available = getResources().getDisplayMetrics().widthPixels - AtlasLayout.dp(this, 40);
        stage.addView(content, new FrameLayout.LayoutParams(
                Math.min(AtlasLayout.dp(this, 440), Math.max(1, available)), -2, Gravity.CENTER));
        scroll.addView(stage, new ScrollView.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
    }

    private void section(LinearLayout content, String name, String detail, Class<?> target) {
        boolean dark = GlassPanel.dark(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = AtlasLayout.dp(this, 14);
        panel.setPadding(pad, AtlasLayout.dp(this, 4), pad, pad);
        panel.setBackground(GlassPanel.surface(this, dark ? 0xeb263529 : 0xeef2f5ec,
                dark ? 0xff697b61 : 0xff91a58a, 20));
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
        bounds.topMargin = AtlasLayout.dp(this, 14);
        content.addView(panel, bounds);
        Button button = new Button(this);
        button.setText(name);
        AtlasLayout.icon(this, button, target == AtlasActivity.class ? R.drawable.ic_map_tools : R.drawable.ic_radio);
        button.setMinHeight(AtlasLayout.dp(this, 58));
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setLetterSpacing(0.12f);
        button.setTextSize(16);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(dark ? 0x35d8cf9a : 0x35415e3d),
                null, GlassPanel.surface(this, 0xffffffff, 0xffffffff, 14)));
        button.setOnClickListener(view -> startActivity(new Intent(this, target)));
        panel.addView(button, new LinearLayout.LayoutParams(-1, -2));
        TextView description = new TextView(this);
        description.setText(detail);
        description.setPadding(AtlasLayout.dp(this, 8), 0, 0, 0);
        panel.addView(description);
    }
}
