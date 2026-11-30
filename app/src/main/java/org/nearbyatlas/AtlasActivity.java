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
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.CircleLayer;
import static org.maplibre.android.style.layers.PropertyFactory.*;
import org.maplibre.android.style.sources.GeoJsonSource;

public final class AtlasActivity extends Activity {
    private MapView mapView;
    private JSONArray pins;
    private GeoJsonSource pinSource;
    private MapLibreMap map;
    private MapDownloads downloads;
    private TextView banner;
    private android.widget.Button headingButton;
    private MapHeading heading;
    private MapFilters filters;
    private boolean followHeading;
    private boolean resumed;
    private boolean mapTouched;
    private double pendingBearing = Double.NaN;
    private android.os.CancellationSignal locationRequest;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        MapLibre.getInstance(this);
        downloads = new MapDownloads(this);
        filters = new MapFilters(getPreferences(MODE_PRIVATE));
        followHeading = getPreferences(MODE_PRIVATE).getBoolean("followHeading", true);
        heading = new MapHeading(this, bearing -> {
            pendingBearing = bearing;
            if (map != null && followHeading && !mapTouched) setBearing(bearing);
        });
        try {
            pins = new JSONArray(getPreferences(MODE_PRIVATE).getString("pins", "[]"));
        } catch (JSONException error) {
            pins = new JSONArray();
            Toast.makeText(this, "Saved pins could not be read", Toast.LENGTH_LONG).show();
        }

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        AtlasLayout.inset(this, page, 12);
        LinearLayout header = new LinearLayout(this);
        header.addView(AtlasLayout.title(this, "ATLAS · Maps"), new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.Button menu = new android.widget.Button(this);
        menu.setText("Map tools");
        menu.setOnClickListener(view -> openMenu());
        header.addView(menu);
        page.addView(header);
        headingButton = new android.widget.Button(this);
        headingButton.setOnClickListener(view -> {
            followHeading = !followHeading;
            getPreferences(MODE_PRIVATE).edit().putBoolean("followHeading", followHeading).apply();
            applyHeadingMode();
        });
        LinearLayout controls = new LinearLayout(this);
        controls.addView(headingButton, new LinearLayout.LayoutParams(0, -2, 2));
        android.widget.Button filterButton = new android.widget.Button(this);
        filterButton.setText("Filters");
        filterButton.setOnClickListener(view -> {
            if (map != null) map.getStyle(style -> filters.select(this, style));
        });
        controls.addView(filterButton, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(controls);
        banner = new TextView(this);
        banner.setPadding(0, 0, 0, AtlasLayout.dp(this, 8));
        banner.setText("Hold on the map to save a pin");
        page.addView(banner);
        mapView = new MapView(this);
        mapView.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) mapTouched = true;
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                mapTouched = false;
                if (followHeading && map != null && Double.isFinite(pendingBearing)) {
                    view.post(() -> {
                        if (!mapTouched && resumed && followHeading) setBearing(pendingBearing);
                    });
                }
            }
            return false;
        });
        page.addView(mapView, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        mapView.onCreate(state);
        mapView.getMapAsync(ready -> {
            map = ready;
            map.getUiSettings().setRotateGesturesEnabled(true);
            map.getUiSettings().setTiltGesturesEnabled(true);
            map.getUiSettings().setCompassEnabled(true);
            var prefs = getPreferences(MODE_PRIVATE);
            boolean cached = prefs.getBoolean("openOffline", false);
            if (state == null) map.setCameraPosition(new CameraPosition.Builder()
                    .target(new LatLng(Double.longBitsToDouble(prefs.getLong("mapLat", Double.doubleToLongBits(52.52))),
                            Double.longBitsToDouble(prefs.getLong("mapLon", Double.doubleToLongBits(13.40)))))
                    .zoom(14).build());
            showMap(cached);
            applyHeadingMode();
                map.addOnMapLongClickListener(position -> {
                    if (pinSource == null) return false;
                    addPin(position);
                    return true;
                });
                map.addOnMapClickListener(position -> {
                    var hits = map.queryRenderedFeatures(map.getProjection().toScreenLocation(position),
                            "pin-dots", MapFilters.DOTS, MapFilters.LABELS);
                    if (hits.isEmpty()) return false;
                    var hit = hits.get(0);
                    String name = hit.getStringProperty("name");
                    if (name == null) name = hit.getStringProperty("subclass");
                    if (name == null) name = hit.getStringProperty("class");
                    new AlertDialog.Builder(this).setMessage(name == null ? "Saved point" : name)
                            .setPositiveButton("Close", null).show();
                    return true;
                });
        });
    }

    private void openMenu() {
        if (map == null) return;
        String[] options = {"Download around my location", "Download around map center",
                "Saved offline maps", "Online map"};
        new AlertDialog.Builder(this).setTitle("Map tools").setItems(options, (dialog, index) -> {
            switch (index) {
                case 0: locate(); break;
                case 1: chooseRadius(map.getCameraPosition().target); break;
                case 2: downloads.saved(region -> openOffline(region.getDefinition().getBounds().getCenter())); break;
                case 3: showMap(false); break;
                default: break;
            }
        }).show();
    }

    private void applyHeadingMode() {
        headingButton.setText(followHeading ? "Heading: follows phone" : "Heading: north up");
        if (map == null) return;
        map.getUiSettings().setRotateGesturesEnabled(!followHeading);
        if (!followHeading) {
            heading.stop();
            setBearing(0);
        } else if (resumed && !heading.start()) {
            headingButton.setText("Heading: sensor unavailable");
        }
    }

    private void setBearing(double bearing) {
        var position = map.getCameraPosition();
        map.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                new CameraPosition.Builder(position).bearing(bearing).build()));
    }

    private void showMap(boolean offline) {
        pinSource = null;
        MapLibre.setConnected(offline ? Boolean.FALSE : null);
        getPreferences(MODE_PRIVATE).edit().putBoolean("openOffline", offline).apply();
        banner.setText(offline ? "Offline map · Hold to save a pin" : "Online map · Save an area from Map tools");
        map.setStyle(new Style.Builder().fromUri(MapDownloads.STYLE), style -> {
            filters.install(style);
            pinSource = new GeoJsonSource("pins");
            style.addSource(pinSource);
            style.addLayer(new CircleLayer("pin-dots", "pins").withProperties(
                    circleRadius(8f), circleColor("#BC462C"), circleStrokeWidth(2f), circleStrokeColor("#FFFFFF")));
            updatePins();
        });
    }

    private void openOffline(LatLng center) {
        getPreferences(MODE_PRIVATE).edit()
                .putLong("mapLat", Double.doubleToLongBits(center.getLatitude()))
                .putLong("mapLon", Double.doubleToLongBits(center.getLongitude())).apply();
        map.setCameraPosition(new CameraPosition.Builder(map.getCameraPosition()).target(center).zoom(14).build());
        showMap(true);
    }

    private void chooseRadius(LatLng center) {
        new AlertDialog.Builder(this).setTitle("Walking area · internet required now")
                .setItems(new String[]{"1 km radius", "2 km radius", "3 km radius"}, (dialog, index) -> {
                    var network = getSystemService(android.net.ConnectivityManager.class);
                    var capabilities = network.getNetworkCapabilities(network.getActiveNetwork());
                    if (capabilities == null || !capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        Toast.makeText(this, "Connect to internet to download. Saved areas still work offline.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    MapLibre.setConnected(null);
                    downloads.download(center, index + 1, () -> openOffline(center));
                }).show();
    }

    private void locate() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION}, 9);
            return;
        }
        var locations = getSystemService(android.location.LocationManager.class);
        if (android.os.Build.VERSION.SDK_INT < 30 || !locations.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) {
            Toast.makeText(this, "Enable GPS or choose the map center.", Toast.LENGTH_LONG).show();
            return;
        }
        locationRequest = new android.os.CancellationSignal();
        var request = locationRequest;
        AlertDialog finding = new AlertDialog.Builder(this).setMessage("Looking for a GPS fix…")
                .setNegativeButton("Cancel", (dialog, button) -> request.cancel())
                .setOnCancelListener(dialog -> request.cancel()).create();
        finding.show();
        locations.getCurrentLocation(android.location.LocationManager.GPS_PROVIDER, request, getMainExecutor(), fix -> {
            if (request.isCanceled() || isDestroyed()) return;
            finding.dismiss();
            if (fix == null) Toast.makeText(this, "No GPS fix. Try outside or choose the map center.", Toast.LENGTH_LONG).show();
            else chooseRadius(new LatLng(fix.getLatitude(), fix.getLongitude()));
        });
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == 9 && grants.length > 0 && grants[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) locate();
    }

    private void addPin(LatLng position) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint("Point name");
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
    @Override protected void onResume() {
        super.onResume();
        mapView.onResume();
        resumed = true;
        applyHeadingMode();
    }
    @Override protected void onPause() {
        resumed = false;
        heading.stop();
        mapView.onPause();
        super.onPause();
    }
    @Override protected void onStop() { mapView.onStop(); super.onStop(); }
    @Override protected void onDestroy() {
        if (locationRequest != null) locationRequest.cancel();
        downloads.stop();
        mapView.onDestroy();
        super.onDestroy();
    }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        mapView.onSaveInstanceState(state);
    }
}
