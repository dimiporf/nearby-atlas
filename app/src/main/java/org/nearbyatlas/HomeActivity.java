package org.nearbyatlas;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;

public final class HomeActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        AtlasLayout.inset(this, page, 20);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        ImageView emblem = new ImageView(this);
        emblem.setImageResource(R.drawable.ic_atlas);
        int size = AtlasLayout.dp(this, 76);
        content.addView(emblem, new LinearLayout.LayoutParams(size, size));
        content.addView(AtlasLayout.title(this, "ATLAS"));
        section(content, "MAPS", "Offline areas, compass and saved pins", AtlasActivity.class);
        section(content, "INTERCOM", "Nearby messages and push-to-talk", RadioActivity.class);
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
    }

    private void section(LinearLayout content, String name, String detail, Class<?> target) {
        Button button = new Button(this);
        button.setText(name);
        AtlasLayout.icon(this, button, target == AtlasActivity.class ? R.drawable.ic_map_tools : R.drawable.ic_radio);
        button.setMinHeight(AtlasLayout.dp(this, 58));
        button.setOnClickListener(view -> startActivity(new Intent(this, target)));
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
        bounds.topMargin = AtlasLayout.dp(this, 20);
        content.addView(button, bounds);
        TextView description = new TextView(this);
        description.setText(detail);
        description.setPadding(AtlasLayout.dp(this, 8), 0, 0, 0);
        content.addView(description);
    }
}
