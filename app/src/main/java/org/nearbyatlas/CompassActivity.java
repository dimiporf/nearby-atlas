package org.nearbyatlas;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.util.ArrayList;
import java.util.Locale;

public final class CompassActivity extends Activity {
    private final ArrayList<Location> targets = new ArrayList<>();
    private Button picker, normal, guide;
    private final ArrayList<String> names = new ArrayList<>();
    private int index;
    private boolean guiding;
    private CompassDial dial;
    private TextView status;
    private Button action;
    private LivePosition position;
    private MapHeading heading;
    private boolean hasSensor, resumed, wide;
    private double magnetic = Double.NaN, bearing = Double.NaN;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        AtlasLayout.inset(this, page, 16);
        page.setBackground(new FieldCamo(this, false, 0));
        ScrollView scroll = new ScrollView(this);
        page.addView(scroll);
        LinearLayout body = new LinearLayout(this);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        wide = getResources().getConfiguration().screenWidthDp >= 560;
        LinearLayout controls = body;
        if (wide) {
            body.setOrientation(LinearLayout.HORIZONTAL);
            body.setGravity(Gravity.CENTER);
            controls = new LinearLayout(this);
            controls.setGravity(Gravity.CENTER_HORIZONTAL);
            controls.setOrientation(LinearLayout.VERTICAL);
        }
        controls.addView(AtlasLayout.title(this, "ATLAS · Compass"));
        guiding = getPreferences(MODE_PRIVATE).getBoolean("guideMode", false);
        LinearLayout modes = new LinearLayout(this);
        normal = new Button(this);
        normal.setText("Compass");
        guide = new Button(this);
        guide.setText("Guide to pin");
        normal.setOnClickListener(v -> chooseMode(false));
        guide.setOnClickListener(v -> chooseMode(true));
        modes.addView(normal, new LinearLayout.LayoutParams(0, -2, 1));
        modes.addView(guide, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(modes, -1, -2);
        picker = new Button(this);
        picker.setOnClickListener(v -> MapPanel.choose(this, "Choose destination",
                names.toArray(new String[0]), selected -> {
                    index = selected;
                    getPreferences(MODE_PRIVATE).edit().putInt("destination", index).apply();
                    refresh();
                }));
        controls.addView(picker, -1, -2);
        dial = new CompassDial(this);
        if (wide) {
            int height = Math.min(250, Math.max(140, getResources().getConfiguration().screenHeightDp - 48));
            body.addView(dial, new LinearLayout.LayoutParams(0, AtlasLayout.dp(this, height), 1));
            body.addView(controls, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            body.addView(dial, -1, AtlasLayout.dp(this, 250));
        }
        status = new TextView(this);
        status.setTextSize(20);
        status.setGravity(Gravity.CENTER);
        int pad = AtlasLayout.dp(this, 12);
        status.setPadding(pad, pad, pad, pad);
        status.setBackgroundResource(R.drawable.field_lcd);
        status.setTextColor(0xff302819);
        controls.addView(status, -1, -2);
        action = new Button(this);
        controls.addView(action);
        action.setOnClickListener(v -> {
            if (targets.isEmpty()) startActivity(new Intent(this, AtlasActivity.class));
            else if (!position.permitted()) requestPermissions(new String[]{
                    Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION}, 1);
            else startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        });
        position = new LivePosition(this, this::refresh);
        heading = new MapHeading(this, value -> {
            magnetic = value;
            if (guiding) updateDial(); else refresh();
        });
        setContentView(page);
    }

    private void loadPins() {
        targets.clear();
        names.clear();
        // Atlas Maps stores its pins as GeoJSON features in the activity preferences.
        String raw = getSharedPreferences(AtlasActivity.class.getSimpleName(), MODE_PRIVATE).getString("pins", "[]");
        try {
            JSONArray features = new JSONArray(raw);
            for (int i = 0; i < features.length(); i++) {
                JSONObject feature = features.optJSONObject(i);
                JSONObject geometry = feature == null ? null : feature.optJSONObject("geometry");
                JSONArray coords = geometry == null ? null : geometry.optJSONArray("coordinates");
                if (coords == null) continue;
                double lon = coords.optDouble(0), lat = coords.optDouble(1);
                if (!Double.isFinite(lat) || Math.abs(lat) > 90 || !Double.isFinite(lon) || Math.abs(lon) > 180) continue;
                Location point = new Location("pin");
                point.setLatitude(lat);
                point.setLongitude(lon);
                targets.add(point);
                JSONObject props = feature.optJSONObject("properties");
                names.add(props == null ? "Saved pin" : props.optString("name", "Saved pin"));
            }
        } catch (JSONException ignored) { }
        index = Math.max(0, Math.min(targets.size() - 1, getPreferences(MODE_PRIVATE).getInt("destination", 0)));
    }

    private void chooseMode(boolean guideMode) {
        guiding = guideMode;
        getPreferences(MODE_PRIVATE).edit().putBoolean("guideMode", guiding).apply();
        if (guiding && !targets.isEmpty()) position.start(); else position.stop();
        styleModes();
        refresh();
    }

    private void styleModes() {
        for (Button button : new Button[]{normal, guide}) {
            boolean selected = (button == guide) == guiding;
            button.setSelected(selected);
            if (selected) {
                button.setBackgroundResource(R.drawable.field_lcd);
                button.setTextColor(0xff302819);
            } else {
                button.setBackgroundResource(R.drawable.field_key);
                button.setTextColor(getColorStateList(R.color.field_key_text));
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        loadPins();
        styleModes();
        hasSensor = heading.start();
        if (guiding && !targets.isEmpty()) position.start();
        tick.run();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); status.postDelayed(this, 1000); }
    };

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 1 && resumed && guiding) { position.start(); refresh(); }
    }

    @Override protected void onPause() {
        resumed = false;
        status.removeCallbacks(tick);
        heading.stop();
        position.stop();
        magnetic = Double.NaN;
        super.onPause();
    }

    private void refresh() {
        bearing = Double.NaN;
        String button = null, message;
        dial.setVisibility(guiding && (targets.isEmpty() || position.current() == null) ? (wide ? View.INVISIBLE : View.GONE) : View.VISIBLE);
        picker.setVisibility(guiding && !targets.isEmpty() ? View.VISIBLE : View.GONE);
        if (guiding && !targets.isEmpty()) picker.setText("Destination · " + names.get(index));
        Location fix = position.current();
        if (!guiding) {
            message = !hasSensor ? "Compass sensor unavailable" : !Double.isFinite(magnetic)
                    ? "Waiting for compass…" : Math.round(magnetic) % 360 + "° magnetic";
        } else if (targets.isEmpty()) {
            message = "Choose Add pin in Maps, then tap a point.";
            button = "Open Maps";
        } else if (!position.permitted()) {
            message = "Allow precise location to measure distance and direction.";
            button = "Allow location";
        } else if (!getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            message = "Turn on device location to find your pin.";
            button = "Location settings";
        } else if (fix == null || index < 0 || index >= targets.size()) {
            message = "Waiting for GPS…";
        } else {
            Location target = targets.get(index);
            float distance = fix.distanceTo(target);
            boolean nearby = distance <= Math.max(1f, fix.getAccuracy());
            if (!nearby) bearing = (fix.bearingTo(target) + 360) % 360;
            String range = distance < 1000 ? Math.round(distance) + " m"
                    : String.format(Locale.getDefault(), "%.1f km", distance / 1000);
            message = range + " · straight-line distance\n" + (nearby ? "Within GPS accuracy of pin"
                    : Math.round(bearing) % 360 + "° true" + (!hasSensor ? " · Compass sensor unavailable" : ""));
        }
        if (!message.contentEquals(status.getText())) status.setText(message);
        action.setVisibility(button == null ? View.GONE : View.VISIBLE);
        if (button != null) action.setText(button);
        updateDial();
    }

    private void updateDial() {
        double heading = guiding && Double.isFinite(magnetic) ? position.trueBearing(magnetic) : magnetic;
        dial.point(heading, guiding ? bearing : 0);
    }
}
