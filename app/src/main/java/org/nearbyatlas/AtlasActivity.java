package org.nearbyatlas;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.json.*;
import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.sources.GeoJsonSource;

public final class AtlasActivity extends Activity {
    private MapView mapView;
    private JSONArray pins;
    private GeoJsonSource pinSource;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        MapLibre.getInstance(this);
        try {
            pins = new JSONArray(getPreferences(MODE_PRIVATE).getString("pins", "[]"));
        } catch (JSONException error) {
            pins = new JSONArray();
            Toast.makeText(this, "Saved pins could not be read", Toast.LENGTH_LONG).show();
        }

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        if (android.os.Build.VERSION.SDK_INT < 30) page.setOnApplyWindowInsetsListener(null);
        TextView banner = new TextView(this);
        banner.setPadding(20, 20, 20, 20);
        banner.setText("Nearby Atlas · Schematic demo\nHold to add a pin. Tap a pin to see its name.");
        page.addView(banner);
        android.widget.Button radio = new android.widget.Button(this);
        radio.setText("Nearby chat and radio");
        radio.setOnClickListener(view -> startActivity(new android.content.Intent(this, RadioActivity.class)));
        page.addView(radio);
        mapView = new MapView(this);
        page.addView(mapView, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        mapView.onCreate(state);
        mapView.getMapAsync(map -> {
            map.getUiSettings().setRotateGesturesEnabled(true);
            map.getUiSettings().setTiltGesturesEnabled(true);
            map.getUiSettings().setCompassEnabled(true);
            if (state == null) map.setCameraPosition(new CameraPosition.Builder()
                    .target(new LatLng(52.52, 13.40)).zoom(13).build());
            map.setStyle(new Style.Builder().fromUri("asset://demo-style.json"), style -> {
                pinSource = style.getSourceAs("pins");
                updatePins();
                map.addOnMapLongClickListener(position -> {
                    addPin(position);
                    return true;
                });
                map.addOnMapClickListener(position -> {
                    var hits = map.queryRenderedFeatures(map.getProjection().toScreenLocation(position), "pin-dots");
                    if (hits.isEmpty()) return false;
                    new AlertDialog.Builder(this).setMessage(hits.get(0).getStringProperty("name"))
                            .setPositiveButton("Close", null).show();
                    return true;
                });
            });
        });
    }

    private void addPin(LatLng position) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint("Name or note");
        new AlertDialog.Builder(this).setTitle("Save offline pin").setView(input)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", (dialog, button) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    try {
                        JSONObject geometry = new JSONObject().put("type", "Point")
                                .put("coordinates", new JSONArray().put(position.getLongitude()).put(position.getLatitude()));
                        pins.put(new JSONObject().put("type", "Feature").put("geometry", geometry)
                                .put("properties", new JSONObject().put("name", name)));
                        getPreferences(MODE_PRIVATE).edit().putString("pins", pins.toString()).apply();
                        updatePins();
                    } catch (JSONException error) {
                        Toast.makeText(this, "Pin could not be saved", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private void updatePins() {
        pinSource.setGeoJson("{\"type\":\"FeatureCollection\",\"features\":" + pins + "}");
    }

    @Override protected void onStart() { super.onStart(); mapView.onStart(); }
    @Override protected void onResume() { super.onResume(); mapView.onResume(); }
    @Override protected void onPause() { mapView.onPause(); super.onPause(); }
    @Override protected void onStop() { mapView.onStop(); super.onStop(); }
    @Override protected void onDestroy() { mapView.onDestroy(); super.onDestroy(); }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        mapView.onSaveInstanceState(state);
    }
}
