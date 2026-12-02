package org.nearbyatlas;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.Gravity;
import android.view.TouchDelegate;
import android.view.View;
import android.widget.*;

/** Presents the four main ATLAS tools in a layout that adapts to the available screen space. */
public final class HomeActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        Configuration configuration = getResources().getConfiguration();
        // Use the short-window layout for landscape and compact-height devices, not only orientation.
        boolean wide = configuration.screenWidthDp >= 600;
        boolean shortWindow = configuration.screenHeightDp < 500;
        AtlasLayout.inset(this, page, shortWindow ? 12 : 20);
        boolean dark = GlassPanel.dark(this);
        page.setBackground(new FieldCamo(this, false, 0));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        FrameLayout stage = new FrameLayout(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        int gutter = AtlasLayout.dp(this, shortWindow ? 8 : 16);
        content.setPadding(gutter, gutter, gutter, gutter);

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(shortWindow && !wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        brand.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams brandBounds = new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0);
        if (wide) brandBounds.setMarginEnd(gutter);
        else brandBounds.bottomMargin = gutter;
        content.addView(brand, brandBounds);

        ImageView emblem = new ImageView(this);
        emblem.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        emblem.setImageResource(R.drawable.ic_atlas);
        int size = AtlasLayout.dp(this, wide ? 96 : shortWindow ? 56 : 88);
        emblem.setBackground(GlassPanel.surface(this, dark ? 0x99243125 : 0xfff3e7d2,
                dark ? 0xff728368 : 0xffb8a484, 28));
        emblem.setClipToOutline(true);
        int iconInset = AtlasLayout.dp(this, 8);
        emblem.setPadding(iconInset, iconInset, iconInset, iconInset);
        brand.addView(emblem, new LinearLayout.LayoutParams(size, size));
        TextView title = AtlasLayout.title(this, "ATLAS");
        title.setTextSize(shortWindow && !wide ? 30 : 40);
        title.setLetterSpacing(0.18f);
        title.setGravity(Gravity.CENTER);
        var titleBounds = new LinearLayout.LayoutParams(-2, -2);
        if (shortWindow && !wide) titleBounds.setMarginStart(gutter);
        else titleBounds.topMargin = gutter;
        brand.addView(title, titleBounds);

        GridLayout menu = new GridLayout(this);
        // A two-column menu keeps all four primary tools visible in wide, short windows.
        menu.setColumnCount(wide && shortWindow ? 2 : 1);
        content.addView(menu, new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 3 : 0));
        section(menu, "MAPS", "Offline areas, compass and saved pins", R.drawable.ic_map_tools, AtlasActivity.class);
        section(menu, "INTERCOM", "Nearby messages and push-to-talk", R.drawable.ic_radio, RadioActivity.class);
        section(menu, "MORSE", "Decode tones or play a message", R.drawable.ic_morse, MorseActivity.class);
        section(menu, "COMPASS", "Find north or navigate to a saved pin", R.drawable.ic_compass, CompassActivity.class);
        stage.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        stage.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int margin = Math.max(0, (right - left - AtlasLayout.dp(this, wide ? 760 : 440)) / 2);
            FrameLayout.LayoutParams bounds = (FrameLayout.LayoutParams) content.getLayoutParams();
            if (bounds.leftMargin != margin) {
                bounds.setMargins(margin, 0, margin, 0);
                content.setLayoutParams(bounds);
            }
        });
        scroll.addView(stage, new ScrollView.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
    }

    /** Adds one large, accessible field-key card to the home grid. */
    private void section(GridLayout content, String name, String detail, int icon, Class<?> target) {
        boolean dark = GlassPanel.dark(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = AtlasLayout.dp(this, 8);
        panel.setPadding(pad, pad, pad, pad);
        panel.setBackground(new FieldCamo(this, true, 8));
        int index = content.getChildCount();
        int columns = content.getColumnCount();
        GridLayout.LayoutParams bounds = new GridLayout.LayoutParams(
                GridLayout.spec(index / columns), GridLayout.spec(index % columns, GridLayout.FILL, 1f));
        bounds.width = 0;
        bounds.height = -2;
        if (index >= columns) bounds.topMargin = pad;
        if (index % columns != 0) bounds.setMarginStart(pad);
        content.addView(panel, bounds);
        Button button = new Button(this);
        button.setText(name);
        button.setContentDescription(name + ". " + detail);
        button.setMinHeight(AtlasLayout.dp(this, 48));
        button.setBackgroundTintList(null);
        button.setGravity(Gravity.CENTER);
        int iconGutter = AtlasLayout.dp(this, 44);
        button.setPaddingRelative(iconGutter, AtlasLayout.dp(this, 8), iconGutter, AtlasLayout.dp(this, 8));
        button.setLetterSpacing(0.12f);
        button.setTextSize(16);
        button.setOnClickListener(view -> startActivity(new Intent(this, target)));
        FrameLayout key = new FrameLayout(this);
        key.addView(button, new FrameLayout.LayoutParams(-1, -2));
        ImageView glyph = new ImageView(this);
        glyph.setImageResource(icon);
        glyph.setColorFilter(dark ? 0xfff1e9ca : 0xff3c2e20);
        glyph.setElevation(button.getElevation() + AtlasLayout.dp(this, 8));
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int glyphSize = AtlasLayout.dp(this, 22);
        FrameLayout.LayoutParams glyphBounds = new FrameLayout.LayoutParams(glyphSize, glyphSize,
                Gravity.START | Gravity.CENTER_VERTICAL);
        glyphBounds.setMarginStart(AtlasLayout.dp(this, 14));
        key.addView(glyph, glyphBounds);
        panel.addView(key, new LinearLayout.LayoutParams(-1, -2));
        TextView description = new TextView(this);
        description.setText(detail); description.setGravity(Gravity.CENTER);
        description.setTextColor(dark ? 0xffc7c9b6 : 0xff594a38);
        description.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        description.setPadding(pad, AtlasLayout.dp(this, 6), pad, 0);
        panel.addView(description);
        // Let the whole card activate its button while keeping the detail text non-clickable.
        panel.addOnLayoutChangeListener((card, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                card.setTouchDelegate(new TouchDelegate(new Rect(0, 0, right - left, bottom - top), button)));
    }
}
