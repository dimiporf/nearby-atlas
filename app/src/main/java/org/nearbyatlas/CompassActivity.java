package org.nearbyatlas;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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

/** Shows magnetic north or guides the user toward one of the locally saved map pins. */
public final class CompassActivity extends Activity {
    private static final String PIN_PREFERENCES = "AtlasActivity";
    private static final String PIN_KEY = "pins";
    private static final String MODE_KEY = "guideMode";
    private static final String DESTINATION_KEY = "destination";
    private static final int LOCATION_PERMISSION_REQUEST = 1;
    private static final int WIDE_LAYOUT_THRESHOLD_DP = 560;
    private final ArrayList<Destination> destinations = new ArrayList<>();
    private Button picker;
    private Button normalMode;
    private Button guideMode;
    private int selectedDestination;
    private SharedPreferences preferences;
    private boolean guiding;
    private CompassDial dial;
    private TextView status;
    private Button actionButton;
    private LivePosition position;
    private MapHeading headingSensor;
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
        wide = getResources().getConfiguration().screenWidthDp >= WIDE_LAYOUT_THRESHOLD_DP;
        preferences = getPreferences(MODE_PRIVATE);
        LinearLayout controls = body;
        if (wide) {
            body.setOrientation(LinearLayout.HORIZONTAL);
            body.setGravity(Gravity.CENTER);
            controls = new LinearLayout(this);
            controls.setGravity(Gravity.CENTER_HORIZONTAL);
            controls.setOrientation(LinearLayout.VERTICAL);
        }
        controls.addView(AtlasLayout.title(this, "ATLAS · Compass"));
        guiding = preferences.getBoolean(MODE_KEY, false);
        LinearLayout modes = new LinearLayout(this);
        normalMode = new Button(this);
        normalMode.setText("Compass");
        guideMode = new Button(this);
        guideMode.setText("Guide to pin");
        normalMode.setOnClickListener(v -> chooseMode(false));
        guideMode.setOnClickListener(v -> chooseMode(true));
        modes.addView(normalMode, new LinearLayout.LayoutParams(0, -2, 1));
        modes.addView(guideMode, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(modes, -1, -2);
        picker = new Button(this);
        picker.setOnClickListener(v -> MapPanel.choose(this, "Choose destination",
                destinationNames(), selected -> {
                    selectedDestination = selected;
                    preferences.edit().putInt(DESTINATION_KEY, selectedDestination).apply();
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
        actionButton = new Button(this);
        controls.addView(actionButton);
        actionButton.setOnClickListener(v -> {
            if (destinations.isEmpty()) startActivity(new Intent(this, AtlasActivity.class));
            else if (!position.permitted()) requestPermissions(new String[]{
                    Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION},
                    LOCATION_PERMISSION_REQUEST);
            else startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        });
        position = new LivePosition(this, this::refresh);
        headingSensor = new MapHeading(this, value -> {
            magnetic = value;
            if (guiding) updateDial(); else refresh();
        });
        setContentView(page);
    }

    /** Loads the saved map pins from the GeoJSON format used by Atlas Maps. */
    private void loadPins() {
        destinations.clear();
        // Keep the compass in sync with the GeoJSON format used by Atlas Maps.
        String raw = getSharedPreferences(PIN_PREFERENCES, MODE_PRIVATE)
                .getString(PIN_KEY, "[]");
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
                JSONObject properties = feature.optJSONObject("properties");
                String name = properties == null ? "Saved pin" : properties.optString("name", "Saved pin");
                destinations.add(new Destination(name, point));
            }
        } catch (JSONException ignored) {
            destinations.clear();
        }
        selectedDestination = Math.max(0, Math.min(destinations.size() - 1,
                preferences.getInt(DESTINATION_KEY, 0)));
    }

    private void chooseMode(boolean guideMode) {
        guiding = guideMode;
        preferences.edit().putBoolean(MODE_KEY, guiding).apply();
        if (guiding && !destinations.isEmpty()) position.start(); else position.stop();
        styleModes();
        refresh();
    }

    /** Reflects the active compass mode in the Atlas field-key controls. */
    private void styleModes() {
        for (Button button : new Button[]{normalMode, guideMode}) {
            boolean selected = (button == guideMode) == guiding;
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
        hasSensor = headingSensor.start();
        if (guiding && !destinations.isEmpty()) position.start();
        tick.run();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); status.postDelayed(this, 1000); }
    };

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(code, permissions, grantResults);
        if (code == LOCATION_PERMISSION_REQUEST && resumed && guiding
                && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            position.start();
            refresh();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        status.removeCallbacks(tick);
        headingSensor.stop();
        position.stop();
        magnetic = Double.NaN;
        super.onPause();
    }

    private void refresh() {
        bearing = Double.NaN;
        String button = null, message;
        boolean waitingForDestination = destinations.isEmpty() || position.current() == null;
        int waitingVisibility = wide ? View.INVISIBLE : View.GONE;
        dial.setVisibility(guiding && waitingForDestination ? waitingVisibility : View.VISIBLE);
        picker.setVisibility(guiding && !destinations.isEmpty() ? View.VISIBLE : View.GONE);
        if (guiding && !destinations.isEmpty()) {
            picker.setText("Destination · " + destinations.get(selectedDestination).name);
        }
        Location fix = position.current();
        if (!guiding) {
            message = !hasSensor ? "Compass sensor unavailable" : !Double.isFinite(magnetic)
                    ? "Waiting for compass…" : Math.round(magnetic) % 360 + "° magnetic";
        } else if (destinations.isEmpty()) {
            message = "Choose Add pin in Maps, then tap a point.";
            button = "Open Maps";
        } else if (!position.permitted()) {
            message = "Allow precise location to measure distance and direction.";
            button = "Allow location";
        } else if (!getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            message = "Turn on device location to find your pin.";
            button = "Location settings";
        } else if (fix == null || selectedDestination < 0 || selectedDestination >= destinations.size()) {
            message = "Waiting for GPS…";
        } else {
            Location target = destinations.get(selectedDestination).location;
            float distance = fix.distanceTo(target);
            boolean nearby = distance <= Math.max(1f, fix.getAccuracy());
            if (!nearby) bearing = (fix.bearingTo(target) + 360) % 360;
            String range = distance < 1000 ? Math.round(distance) + " m"
                    : String.format(Locale.getDefault(), "%.1f km", distance / 1000);
            message = range + " · straight-line distance\n" + (nearby ? "Within GPS accuracy of pin"
                    : Math.round(bearing) % 360 + "° true" + (!hasSensor ? " · Compass sensor unavailable" : ""));
        }
        if (!message.contentEquals(status.getText())) status.setText(message);
        actionButton.setVisibility(button == null ? View.GONE : View.VISIBLE);
        if (button != null) actionButton.setText(button);
        updateDial();
    }

    private String[] destinationNames() {
        String[] result = new String[destinations.size()];
        for (int i = 0; i < destinations.size(); i++) {
            result[i] = destinations.get(i).name;
        }
        return result;
    }

    private static final class Destination {
        final String name;
        final Location location;

        Destination(String name, Location location) {
            this.name = name;
            this.location = location;
        }
    }

    private void updateDial() {
        double heading = guiding && Double.isFinite(magnetic) ? position.trueBearing(magnetic) : magnetic;
        dial.point(heading, guiding ? bearing : 0);
    }
}
