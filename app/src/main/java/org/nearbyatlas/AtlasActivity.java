package org.nearbyatlas;

import android.app.Activity;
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

/** Displays online or downloaded maps and manages local pins, location, and map layers. */
public final class AtlasActivity extends Activity {
    private MapView mapView;
    private JSONArray pins;
    private GeoJsonSource pinSource;
    private MapLibreMap map;
    private MapDownloads downloads;
    private MapAreaPicker areaPicker;
    private boolean areaPickerFirst;
    private TextView banner;
    private android.widget.Button filterButton, addPinButton;
    private boolean placingPin, offlineMap;
    private EditText pinName;
    private LatLng draftPoint;
    private android.widget.ImageButton compass, recenter;
    private MapHeading heading;
    private LivePosition position;
    private TextView gpsStatus;
    private android.widget.PopupWindow caption;
    private MapFilters filters;
    private boolean followHeading;
    private boolean resumed;
    private boolean mapTouched;
    private double pendingBearing = Double.NaN;
    private android.os.CancellationSignal locationRequest;
    private static final int FIRST_MAP_LOCATION = 19;
    private static final String DEFAULT_AREA_SET = "defaultAreaSet";
    private final java.util.Set<MapPanel> panels = new java.util.HashSet<>();

    void trackPanel(MapPanel panel, boolean shown) {
        if (shown) panels.add(panel);
        else panels.remove(panel);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        MapLibre.getInstance(this);
        downloads = new MapDownloads(this);
        filters = new MapFilters(getPreferences(MODE_PRIVATE));
        position = new LivePosition(this, this::refreshLocation);
        followHeading = getPreferences(MODE_PRIVATE).getBoolean("followHeading", true);
        heading = new MapHeading(this, bearing -> {
            pendingBearing = bearing;
            position.heading(bearing);
            if (map != null && followHeading && !mapTouched) setBearing(position.trueBearing(bearing));
        });
        try {
            pins = new JSONArray(getSharedPreferences(AtlasActivity.class.getSimpleName(), MODE_PRIVATE).getString("pins", "[]"));
        } catch (JSONException error) {
            pins = new JSONArray();
            Toast.makeText(this, "Saved pins could not be read", Toast.LENGTH_LONG).show();
        }

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        AtlasLayout.inset(this, page, 12);
        page.setBackground(new FieldCamo(this, false, 0));
        LinearLayout header = new LinearLayout(this);
        header.addView(AtlasLayout.title(this, "ATLAS · Maps"), new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.Button menu = new android.widget.Button(this);
        menu.setText("Map tools");
        menu.setEnabled(false);
        AtlasLayout.icon(this, menu, R.drawable.ic_map_tools);
        menu.setOnClickListener(view -> openMenu());
        header.addView(menu);
        page.addView(header);
        compass = mapControl(R.drawable.ic_compass);
        var needle = new android.graphics.drawable.RotateDrawable();
        needle.setDrawable(getDrawable(R.drawable.ic_compass));
        needle.setFromDegrees(0);
        needle.setToDegrees(-360);
        compass.setImageDrawable(needle);
        compass.setOnClickListener(view -> {
            followHeading = !followHeading;
            getPreferences(MODE_PRIVATE).edit().putBoolean("followHeading", followHeading).apply();
            applyHeadingMode();
        });
        boolean wide = getResources().getConfiguration().screenWidthDp >= 520;
        LinearLayout controls = wide ? header : new LinearLayout(this);
        filterButton = new android.widget.Button(this);
        filterButton.setEnabled(false);
        filterButton.setText("Filters");
        AtlasLayout.icon(this, filterButton, R.drawable.ic_filter);
        filterButton.setOnClickListener(view -> {
            if (caption != null) caption.dismiss();
            if (map != null) map.getStyle(style -> filters.select(this, style));
        });
        controls.addView(filterButton, new LinearLayout.LayoutParams(wide ? -2 : -1, -2));
        if (!wide) page.addView(controls);
        gpsStatus = new TextView(this); gpsStatus.setGravity(android.view.Gravity.CENTER);
        int lcdInset = AtlasLayout.dp(this, 10);
        gpsStatus.setPadding(lcdInset, lcdInset, lcdInset, lcdInset);
        gpsStatus.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        gpsStatus.setTextColor(0xff2e2116);
        gpsStatus.setBackgroundResource(R.drawable.field_lcd);
        LinearLayout readouts = new LinearLayout(this);
        readouts.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        readouts.setGravity(android.view.Gravity.CENTER_VERTICAL);
        readouts.addView(gpsStatus, new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0));
        banner = new TextView(this); banner.setGravity(android.view.Gravity.CENTER);
        banner.setPadding(AtlasLayout.dp(this, wide ? 12 : 0), 0, 0, AtlasLayout.dp(this, wide ? 0 : 8));
        banner.setText("Loading map…");
        readouts.addView(banner, new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0));
        page.addView(readouts);
        mapView = new MapView(this);
        mapView.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) mapTouched = true;
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                mapTouched = false;
                if (followHeading && map != null && Double.isFinite(pendingBearing)) {
                    view.post(() -> {
                        if (!mapTouched && resumed && followHeading) setBearing(position.trueBearing(pendingBearing));
                    });
                }
            }
            return false;
        });
        android.widget.FrameLayout mapFrame = new android.widget.FrameLayout(this);
        mapFrame.addView(mapView, new android.widget.FrameLayout.LayoutParams(-1, -1));
        addPinButton = new android.widget.Button(this);
        addPinButton.setText("Add pin");
        addPinButton.setEnabled(false);
        addPinButton.setMinHeight(AtlasLayout.dp(this, 48));
        addPinButton.setOnClickListener(v -> setPlacingPin(!placingPin));
        var pinBounds = new android.widget.FrameLayout.LayoutParams(-2, -2,
                android.view.Gravity.TOP | android.view.Gravity.START);
        pinBounds.topMargin = AtlasLayout.dp(this, 12);
        pinBounds.setMarginStart(AtlasLayout.dp(this, 12));
        mapFrame.addView(addPinButton, pinBounds);
        placeControl(mapFrame, compass, android.view.Gravity.TOP | android.view.Gravity.END, 12, 12);
        recenter = mapControl(R.drawable.ic_crosshair);
        recenter.setContentDescription("Center on my position");
        recenter.setTooltipText("Center on my position");
        recenter.setOnClickListener(view -> centerOnPosition());
        boolean compactHeight = getResources().getConfiguration().screenHeightDp < 420;
        placeControl(mapFrame, recenter, (compactHeight ? android.view.Gravity.TOP
                : android.view.Gravity.BOTTOM) | android.view.Gravity.END,
                compactHeight ? 12 : 24, compactHeight ? 72 : 12);
        page.addView(mapFrame, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        mapView.addOnDidFailLoadingMapListener(error ->
                banner.setText("Map unavailable · Open Map tools to choose another map"));
        mapView.onCreate(state);
        mapView.getMapAsync(ready -> {
            map = ready;
            menu.setEnabled(true);
            map.getUiSettings().setRotateGesturesEnabled(true);
            map.getUiSettings().setTiltGesturesEnabled(true);
            map.getUiSettings().setCompassEnabled(false);
            var prefs = getPreferences(MODE_PRIVATE);
            boolean cached = prefs.getBoolean("openOffline", false);
            if (state == null) map.setCameraPosition(new CameraPosition.Builder()
                    .target(new LatLng(Double.longBitsToDouble(prefs.getLong("mapLat", Double.doubleToLongBits(52.52))),
                            Double.longBitsToDouble(prefs.getLong("mapLon", Double.doubleToLongBits(13.40)))))
                    .zoom(readCamera("mapZoom", 14))
                    .tilt(readCamera("mapTilt", 0))
                    .bearing(followHeading ? readCamera("mapBearing", 0) : 0).build());
            // Build a fresh style before installing sources tied to that style instance.
            showMap(cached);
            applyHeadingMode();
            Bundle panelState = state == null ? null : state.getBundle("mapPanelState");
            if (panelState != null) {
                mapView.post(() -> restorePanel(panelState));
            } else if ((state == null || state.getBundle("mapPanelState") == null)
                    && !cached && !prefs.getBoolean(DEFAULT_AREA_SET, false)) {
                mapView.post(this::startDefaultArea);
            }
            map.addOnMapLongClickListener(position -> {
                if (pinSource == null) return false;
                setPlacingPin(false);
                addPin(position);
                return true;
            });
            map.addOnMapClickListener(position -> {
                if (placingPin && pinSource != null) {
                    setPlacingPin(false);
                    addPin(position);
                    return true;
                }
                var hits = map.queryRenderedFeatures(map.getProjection().toScreenLocation(position),
                        "pin-names", "pin-dots", MapFilters.DOTS, MapFilters.LABELS);
                if (hits.isEmpty()) return false;
                var hit = hits.get(0);
                String name = hit.getStringProperty("name");
                if (name == null) name = hit.getStringProperty("subclass");
                if (name == null) name = hit.getStringProperty("class");
                showCaption(name == null ? "Saved point" : name);
                return true;
            });
        });
    }

    private android.widget.ImageButton mapControl(int icon) {
        android.widget.ImageButton button = new android.widget.ImageButton(this);
        int padding = AtlasLayout.dp(this, 13);
        button.setPadding(padding, padding, padding, padding);
        button.setImageResource(icon);
        button.setColorFilter(GlassPanel.dark(this) ? 0xffe6dca9 : 0xff61472d);
        button.setBackgroundResource(R.drawable.field_key);
        button.setElevation(AtlasLayout.dp(this, 4));
        return button;
    }

    private void placeControl(android.widget.FrameLayout frame, android.view.View control, int gravity,
                              int verticalMargin, int endMargin) {
        int size = AtlasLayout.dp(this, 52);
        var params = new android.widget.FrameLayout.LayoutParams(size, size, gravity);
        params.setMarginEnd(AtlasLayout.dp(this, endMargin));
        params.topMargin = params.bottomMargin = AtlasLayout.dp(this, verticalMargin);
        frame.addView(control, params);
    }

    private double readCamera(String key, double fallback) {
        return Double.longBitsToDouble(getPreferences(MODE_PRIVATE).getLong(key, Double.doubleToLongBits(fallback)));
    }

    private void saveCamera() {
        if (map == null) return;
        var camera = map.getCameraPosition();
        if (camera.target == null) return;
        getPreferences(MODE_PRIVATE).edit()
                .putLong("mapLat", Double.doubleToLongBits(camera.target.getLatitude()))
                .putLong("mapLon", Double.doubleToLongBits(camera.target.getLongitude()))
                .putLong("mapZoom", Double.doubleToLongBits(camera.zoom))
                .putLong("mapTilt", Double.doubleToLongBits(camera.tilt))
                .putLong("mapBearing", Double.doubleToLongBits(camera.bearing)).apply();
    }

    private void openMenu() {
        if (map == null) return;
        String[] options = {"Download around my location", "Download around map center",
                "Saved offline maps", "Online map", "Set area by city or coordinates"};
        MapPanel.choose(this, "Map tools", options, index -> {
            switch (index) {
                case 0: locate(); break;
                case 1: chooseRadius(map.getCameraPosition().target); break;
                case 2: downloads.saved(this::openOffline, this::downloadArea, bounds -> {
                    if (canShowSetup() && getPreferences(MODE_PRIVATE).getBoolean("openOffline", false)
                            && bounds.contains(map.getCameraPosition().target)) showMap(false);
                }); break;
                case 3: showMap(false); break;
                case 4: chooseAreaCenter(false); break;
                default: break;
            }
        });
    }

    private void applyHeadingMode() {
        String label = followHeading ? "Compass: following phone. Tap to lock north."
                : "Compass: north locked. Tap to follow phone.";
        compass.setSelected(!followHeading);
        compass.setContentDescription(label);
        compass.setTooltipText(label);
        compass.setColorFilter(GlassPanel.dark(this) ? (followHeading ? 0xffe6dca9 : 0xff94d29e) : (followHeading ? 0xff61472d : 0xff80582e));
        if (map == null) return;
        map.getUiSettings().setRotateGesturesEnabled(false);
        if (!followHeading) setBearing(0);
        if (resumed && !heading.start() && followHeading) {
            compass.setContentDescription("Compass sensor unavailable");
        }
    }

    private void setBearing(double bearing) {
        compass.setImageLevel((int) Math.round(((bearing % 360 + 360) % 360) * 10000 / 360));
        var position = map.getCameraPosition();
        map.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                new CameraPosition.Builder(position).bearing(bearing).build()));
    }

    private void showMap(boolean offline) {
        offlineMap = offline;
        placingPin = false;
        addPinButton.setText("Add pin");
        addPinButton.setEnabled(false);
        pinSource = null;
        position.detach();
        MapLibre.setConnected(offline ? Boolean.FALSE : null);
        getPreferences(MODE_PRIVATE).edit().putBoolean("openOffline", offline).apply();
        filterButton.setEnabled(false);
        banner.setText(offline ? "Loading offline map…" : "Loading online map…");
        map.setStyle(new Style.Builder().fromUri(MapDownloads.STYLE), style -> {
            // Style changes discard custom layers and sources, so recreate them after each load.
            filters.install(style, GlassPanel.dark(this));
            pinSource = new GeoJsonSource("pins");
            style.addSource(pinSource);
            style.addLayer(new CircleLayer("pin-dots", "pins").withProperties(
                    circleRadius(12f), circleColor("#A54021"),
                    circleStrokeWidth(3f), circleStrokeColor("#FFF4D8")));
            style.addLayer(new CircleLayer("pin-centers", "pins").withProperties(
                    circleRadius(3.5f), circleColor("#FFF4D8")));
            style.addLayer(new org.maplibre.android.style.layers.SymbolLayer("pin-names", "pins").withProperties(
                    textField(org.maplibre.android.style.expressions.Expression.get("name")),
                    textFont(new String[]{"Noto Sans Regular"}), textSize(15f),
                    textAnchor("top"), textOffset(new Float[]{0f, 1.15f}),
                    textColor("#32271D"), textHaloColor("#FFF4D8"), textHaloWidth(2f)));
            updatePins();
            position.install(style);
            filters.apply(style);
            filterButton.setEnabled(true);
            addPinButton.setEnabled(true);
            setPlacingPin(false);
        });
    }

    private void showCaption(String name) {
        if (caption != null) caption.dismiss();
        TextView label = new TextView(this);
        int p = AtlasLayout.dp(this, 12);
        label.setPadding(p, p / 2, p, p / 2);
        label.setText(name);
        label.setTextColor(GlassPanel.dark(this) ? 0xfff5f3e9 : 0xff213026);
        label.setBackground(GlassPanel.surface(this, GlassPanel.dark(this) ? 0xd028332a : 0xfaf7eddb,
                0x88748470, 16));
        caption = new android.widget.PopupWindow(label, -2, -2, false);
        caption.setTouchable(false);
        caption.showAtLocation(mapView, android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL,
                0, AtlasLayout.dp(this, 96));
        var bubble = caption;
        label.postDelayed(bubble::dismiss, 3500);
    }

    private void refreshLocation() {
        var fix = position.current();
        if (!position.permitted()) {
            gpsStatus.setText("GPS · Precise location permission needed");
        } else if (fix == null) {
            gpsStatus.setText(position.mapFix() == null
                    ? "GPS · Acquiring position" : "GPS · Last known position");
        } else if (fix.hasAccuracy()) {
            gpsStatus.setText("GPS · ±" + Math.round(fix.getAccuracy()) + " m");
        } else {
            gpsStatus.setText("GPS · accuracy unavailable");
        }
    }

    private final Runnable gpsTick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            refreshLocation();
            if (position.current() == null) position.update();
            gpsStatus.postDelayed(this, 2000);
        }
    };

    private void centerOnPosition() {
        if (!position.permitted()) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION}, 12);
            return;
        }
        var fix = position.mapFix();
        if (fix != null && map != null) map.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLng(
                new LatLng(fix.getLatitude(), fix.getLongitude())));
        else Toast.makeText(this, "Waiting for GPS. Check that location is enabled.", Toast.LENGTH_SHORT).show();
    }

    private void openOffline(LatLng center) {
        getPreferences(MODE_PRIVATE).edit()
                .putLong("mapLat", Double.doubleToLongBits(center.getLatitude()))
                .putLong("mapLon", Double.doubleToLongBits(center.getLongitude())).apply();
        map.setCameraPosition(new CameraPosition.Builder(map.getCameraPosition()).target(center).zoom(14).build());
        showMap(true);
    }

    private void chooseRadius(LatLng center) {
        MapPanel.choose(this, "Walking area", new String[]{"1 km radius", "2 km radius", "3 km radius"},
                index -> downloadArea(center, index + 1, () -> openOffline(center)));
    }

    private void downloadArea(LatLng center, int radius, Runnable ready) {
        if (!downloads.supports(center, radius)) {
            Toast.makeText(this, "This area crosses the supported map limits.", Toast.LENGTH_LONG).show();
            return;
        }
        var network = getSystemService(android.net.ConnectivityManager.class);
        var capabilities = network.getNetworkCapabilities(network.getActiveNetwork());
        if (capabilities == null || !capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            Toast.makeText(this, "Connect to internet to download. Saved areas still work offline.", Toast.LENGTH_LONG).show();
            return;
        }
        MapLibre.setConnected(null);
        downloads.download(center, radius, ready);
    }

    private void startDefaultArea() {
        if (!canShowSetup()) return;
        var prefs = getPreferences(MODE_PRIVATE);
        if (prefs.contains("pendingAreaLat") && prefs.contains("pendingAreaLon")) {
            useDefaultArea(new LatLng(Double.longBitsToDouble(prefs.getLong("pendingAreaLat", 0)),
                    Double.longBitsToDouble(prefs.getLong("pendingAreaLon", 0))));
            return;
        }
        var locations = getSystemService(android.location.LocationManager.class);
        if (!locations.isLocationEnabled()) {
            chooseAreaCenter(true);
        } else if (!position.permitted()) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION}, FIRST_MAP_LOCATION);
        } else {
            findDefaultArea(locations);
        }
    }

    private boolean canShowSetup() {
        return !isFinishing() && !isDestroyed() && map != null;
    }

    private void findDefaultArea(android.location.LocationManager locations) {
        if (!canShowSetup()) return;
        if (!position.permitted() || !locations.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) {
            chooseAreaCenter(true);
            return;
        }
        var fix = position.current();
        if (fix == null) {
            fix = locations.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER);
            if (fix != null && (android.os.SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos() > 120_000_000_000L || fix.getAccuracy() > 500)) {
                fix = null;
            }
        }
        if (fix != null) {
            useDefaultArea(new LatLng(fix.getLatitude(), fix.getLongitude()));
            return;
        }
        if (android.os.Build.VERSION.SDK_INT < 30) {
            chooseAreaCenter(true);
            return;
        }
        var request = new android.os.CancellationSignal();
        locationRequest = request;
        MapPanel finding = new MapPanel(this, "Finding your first map");
        Runnable manual = () -> {
            if (request.isCanceled()) return;
            request.cancel();
            finding.dismiss();
            if (canShowSetup()) chooseAreaCenter(true);
        };
        finding.action("Enter location", manual);
        finding.setOnCancelListener(dialog -> manual.run());
        finding.show();
        // Fall back to manual selection if the one-shot GPS request takes too long.
        mapView.postDelayed(manual, 8_000);
        locations.getCurrentLocation(android.location.LocationManager.GPS_PROVIDER, request, getMainExecutor(), current -> {
            if (request.isCanceled() || !canShowSetup()) return;
            mapView.removeCallbacks(manual);
            if (current == null) {
                manual.run();
            } else {
                request.cancel();
                finding.dismiss();
                useDefaultArea(new LatLng(current.getLatitude(), current.getLongitude()));
            }
        });
    }

    private void useDefaultArea(LatLng center) {
        if (!downloads.supports(center, 3)) {
            chooseAreaCenter(true);
            return;
        }
        map.setCameraPosition(new CameraPosition.Builder(map.getCameraPosition()).target(center).zoom(14).build());
        getPreferences(MODE_PRIVATE).edit()
                .putLong("pendingAreaLat", Double.doubleToLongBits(center.getLatitude()))
                .putLong("pendingAreaLon", Double.doubleToLongBits(center.getLongitude())).apply();
        saveCamera();
        downloadArea(center, 3, () -> {
            finishDefaultArea();
            openOffline(center);
        });
    }

    private void chooseAreaCenter(boolean first) {
        chooseAreaCenter(first, null);
    }

    private void chooseAreaCenter(boolean first, Bundle state) {
        if (!canShowSetup()) return;
        areaPickerFirst = first;
        areaPicker = new MapAreaPicker(this, first, center -> {
            areaPicker = null;
            if (first) useDefaultArea(center);
            else chooseRadius(center);
        }, () -> {
            areaPicker = null;
            if (first) finishDefaultArea();
        });
        if (state != null) areaPicker.restore(state);
        areaPicker.show();
    }

    private void finishDefaultArea() {
        getPreferences(MODE_PRIVATE).edit().remove("pendingAreaLat").remove("pendingAreaLon")
                .putBoolean(DEFAULT_AREA_SET, true).apply();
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
        MapPanel finding = new MapPanel(this, "Looking for a GPS fix…");
        finding.action("Cancel", finding::cancel);
        finding.setOnCancelListener(dialog -> request.cancel());
        finding.show();
        locations.getCurrentLocation(android.location.LocationManager.GPS_PROVIDER, request, getMainExecutor(), fix -> {
            // Cancellation also prevents a late callback from opening UI after the user leaves this request.
            if (request.isCanceled() || isDestroyed()) return;
            finding.dismiss();
            if (fix == null) Toast.makeText(this, "No GPS fix. Try outside or choose the map center.", Toast.LENGTH_LONG).show();
            else chooseRadius(new LatLng(fix.getLatitude(), fix.getLongitude()));
        });
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == FIRST_MAP_LOCATION && canShowSetup()) {
            if (position.permitted()) {
                position.start();
                findDefaultArea(getSystemService(android.location.LocationManager.class));
            } else chooseAreaCenter(true);
        }
        if (code == 9 && grants.length > 0 && grants[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) locate();
        if (code == 12) { position.start(); refreshLocation(); }
    }

    private void setPlacingPin(boolean placing) {
        placingPin = placing;
        addPinButton.setText(placing ? "Cancel pin" : "Add pin");
        if (placing) {
            banner.setText("Tap the map to place your pin");
        } else if (offlineMap) {
            banner.setText("Offline · Hold to save a pin");
        } else {
            banner.setText("Online · Hold to save a pin");
        }
    }

    private void addPin(LatLng position) {
        addPin(position, "Pin " + (pins.length() + 1));
    }

    private void addPin(LatLng position, String draft) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        input.setHint("Point name");
        MapPanel sheet = new MapPanel(this, "Save offline pin");
        input.setTextColor(sheet.ink);
        input.setHintTextColor(sheet.muted);
        TextView coordinates = new TextView(this);
        coordinates.setText(String.format(java.util.Locale.getDefault(), "%.5f°, %.5f°",
                position.getLatitude(), position.getLongitude()));
        coordinates.setTextColor(sheet.muted);
        sheet.content.addView(coordinates);
        input.setText(draft);
        input.setSelectAllOnFocus(true);
        input.setBackground(GlassPanel.surface(this, GlassPanel.dark(this) ? 0xff30372c : 0xfffbf4e7, sheet.muted, 6));
        int pad = AtlasLayout.dp(this, 12);
        input.setPadding(pad, pad, pad, pad);
        input.setContentDescription("Pin name");
        pinName = input;
        draftPoint = position;
        sheet.setOnDismissListener(dialog -> {
            if (pinName == input) { pinName = null; draftPoint = null; }
        });
        sheet.content.addView(input);
        sheet.actionPair("Save pin", () -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                input.setError("Enter a point name");
                return;
            }
            try {
                JSONObject geometry = new JSONObject().put("type", "Point")
                        .put("coordinates", new JSONArray().put(position.getLongitude()).put(position.getLatitude()));
                pins.put(new JSONObject().put("type", "Feature").put("geometry", geometry)
                        .put("properties", new JSONObject().put("name", name)));
                // Preferences keep pins available when the map style is recreated or the app restarts.
                getSharedPreferences(AtlasActivity.class.getSimpleName(), MODE_PRIVATE).edit()
                        .putString("pins", pins.toString()).apply();
                if (pinSource != null) updatePins();
                sheet.dismiss();
                showCaption("Saved · " + name);
            } catch (JSONException error) {
                Toast.makeText(this, "Pin could not be saved", Toast.LENGTH_SHORT).show();
            }
        }, "Cancel", sheet::dismiss);
        sheet.show();
    }

    private void updatePins() {
        pinSource.setGeoJson("{\"type\":\"FeatureCollection\",\"features\":" + pins + "}");
    }

    // Keep MapView and location/sensor work aligned with the host activity lifecycle.
    @Override protected void onStart() { super.onStart(); mapView.onStart(); }
    @Override protected void onResume() {
        super.onResume();
        mapView.onResume();
        resumed = true;
        position.start();
        gpsTick.run();
        applyHeadingMode();
    }
    @Override protected void onPause() {
        // Stop recurring UI and sensor work while the map is not visible.
        saveCamera();
        resumed = false;
        mapTouched = false;
        gpsStatus.removeCallbacks(gpsTick);
        position.stop();
        if (caption != null) caption.dismiss();
        heading.stop();
        mapView.onPause();
        super.onPause();
    }
    @Override protected void onStop() { mapView.onStop(); super.onStop(); }
    @Override protected void onDestroy() {
        // Cancel one-shot location work and dismiss panels before destroying their host activity.
        if (locationRequest != null) locationRequest.cancel();
        downloads.stop();
        for (MapPanel panel : new java.util.ArrayList<>(panels)) panel.dismiss();
        mapView.onDestroy();
        super.onDestroy();
    }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        // Keep transient panel input separate from the durable camera and pin preferences.
        saveCamera();
        super.onSaveInstanceState(state);
        mapView.onSaveInstanceState(state);
        Bundle pickerState = areaPicker == null ? null : areaPicker.snapshot();
        if (pickerState != null) {
            pickerState.putBoolean("first", areaPickerFirst);
            state.putBundle("areaPicker", pickerState);
        }
        Bundle panelState = snapshotPanelState();
        if (panelState != null) state.putBundle("mapPanelState", panelState);
    }

    private Bundle snapshotPanelState() {
        if (areaPicker != null) {
            Bundle pickerState = areaPicker.snapshot();
            if (pickerState != null) {
                pickerState.putString("type", "picker");
                return pickerState;
            }
        }
        if (pinName != null && draftPoint != null) {
            Bundle draft = new Bundle();
            draft.putString("type", "pin");
            draft.putString("name", pinName.getText().toString());
            draft.putDouble("lat", draftPoint.getLatitude());
            draft.putDouble("lon", draftPoint.getLongitude());
            return draft;
        }
        MapPanel active = panels.stream().filter(MapPanel::isShowing).findFirst().orElse(null);
        if (active == null) return null;
        Bundle snapshot = new Bundle();
        if (active.panelKind.equals("saved-area")) {
            snapshot.putString("type", "saved");
            snapshot.putDouble("lat", active.savedCenter.getLatitude());
            snapshot.putDouble("lon", active.savedCenter.getLongitude());
            snapshot.putString("radius", active.savedRadius);
            return snapshot;
        }
        return null;
    }

    private void restorePanel(Bundle state) {
        if (state == null || !canShowSetup()) return;
        String type = state.getString("type", "picker");
        if (type.equals("pin")) {
            addPin(new LatLng(state.getDouble("lat"), state.getDouble("lon")), state.getString("name", ""));
        } else if (type.equals("picker")) {
            areaPickerFirst = state.getBoolean("first");
            areaPicker = new MapAreaPicker(this, areaPickerFirst, center -> {
                if (areaPickerFirst) useDefaultArea(center);
                else chooseRadius(center);
            }, () -> {
                areaPicker = null;
                if (areaPickerFirst) finishDefaultArea();
            });
            areaPicker.restore(state);
            areaPicker.show();
        } else if (type.equals("saved")) {
            downloads.restoreSaved(this::openOffline, this::downloadArea, bounds -> {
                if (canShowSetup() && getPreferences(MODE_PRIVATE).getBoolean("openOffline", false)
                        && bounds.contains(map.getCameraPosition().target)) showMap(false);
            }, state.getDouble("lat"), state.getDouble("lon"), state.getString("radius", ""));
        }
    }
}
