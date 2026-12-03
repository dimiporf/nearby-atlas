package org.nearbyatlas;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.GeomagneticField;
import android.location.*;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import org.json.*;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.*;
import org.maplibre.android.style.sources.GeoJsonSource;
import static org.maplibre.android.style.layers.PropertyFactory.*;
import static org.maplibre.android.style.expressions.Expression.*;

/** Tracks a fresh GPS fix and exposes it as a position marker and accuracy area on the map. */
final class LivePosition implements LocationListener {
    // Ignore cached fixes after 15 seconds so stale positions cannot drive the UI.
    private static final long MAX_FIX_AGE_NANOS = 15_000_000_000L;
    private static final double EARTH_RADIUS_METERS = 6_371_008.8;
    private static final int ACCURACY_RING_SEGMENTS = 48;

    private final Activity screen;
    private final LocationManager gps;
    private final Runnable changed;
    private Location fix;
    private Location lastFix;
    private GeoJsonSource source;
    private double bearing = Double.NaN;
    private boolean registered;

    LivePosition(Activity screen, Runnable changed) {
        this.screen = screen;
        this.changed = changed;
        gps = screen.getSystemService(LocationManager.class);
    }

    void start() {
        if (registered || !permitted()) return;
        try {
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
            registered = true;
        } catch (IllegalArgumentException | SecurityException ignored) {}
        rememberCached(LocationManager.GPS_PROVIDER);
        rememberCached(LocationManager.NETWORK_PROVIDER);
        update();
        changed.run();
    }

    void stop() {
        if (registered) gps.removeUpdates(this);
        registered = false;
        fix = null;
        lastFix = null;
        update();
    }

    boolean permitted() {
        return screen.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    Location current() {
        return fix != null && SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos() < MAX_FIX_AGE_NANOS
                ? new Location(fix) : null;
    }

    private void rememberCached(String provider) {
        try {
            remember(gps.getLastKnownLocation(provider));
        } catch (IllegalArgumentException | SecurityException ignored) {}
    }

    private void remember(Location location) {
        if (location != null && (lastFix == null
                || location.getElapsedRealtimeNanos() > lastFix.getElapsedRealtimeNanos())) {
            lastFix = new Location(location);
        }
    }

    Location mapFix() {
        if (!permitted()) return null;
        Location live = current();
        return live != null ? live : lastFix == null ? null : new Location(lastFix);
    }

    double trueBearing(double magnetic) {
        Location location = mapFix();
        if (location == null) return magnetic;
        GeomagneticField field = new GeomagneticField((float) location.getLatitude(),
                (float) location.getLongitude(), (float) location.getAltitude(), location.getTime());
        return (magnetic + field.getDeclination() + 360) % 360;
    }

    void heading(double value) { bearing = value; update(); }

    void install(Style style) {
        source = new GeoJsonSource("atlas-position");
        style.addSource(source);
        style.addLayer(new FillLayer("atlas-accuracy", "atlas-position")
                .withFilter(eq(geometryType(), "Polygon")).withProperties(fillColor("#327CF0"), fillOpacity(0.18f)));
        style.addLayer(new LineLayer("atlas-accuracy-outline", "atlas-position")
                .withFilter(eq(geometryType(), "Polygon")).withProperties(lineColor("#327CF0"), lineOpacity(0.55f)));
        style.addLayer(new CircleLayer("atlas-current-dot", "atlas-position")
                .withFilter(all(eq(geometryType(), "Point"), not(has("bearing"))))
                .withProperties(circleRadius(7f), circleColor("#266BDE"), circleStrokeWidth(2f), circleStrokeColor("#FFFFFF")));
        Bitmap arrow = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(arrow);
        Path shape = new Path();
        shape.moveTo(24, 4); shape.lineTo(42, 42); shape.lineTo(24, 33); shape.lineTo(6, 42); shape.close();
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(5);
        canvas.drawPath(shape, paint);
        paint.setStyle(Paint.Style.FILL); paint.setColor(0xff266bde); canvas.drawPath(shape, paint);
        style.addImage("atlas-position-arrow", arrow);
        style.addLayer(new SymbolLayer("atlas-current-arrow", "atlas-position")
                .withFilter(all(eq(geometryType(), "Point"), has("bearing")))
                .withProperties(iconImage("atlas-position-arrow"), iconRotate(toNumber(get("bearing"))),
                        iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                        iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                        iconAllowOverlap(true), iconIgnorePlacement(true)));
        update();
    }

    void detach() { source = null; }

    void update() {
        if (source == null) return;
        JSONArray features = new JSONArray();
        Location location = mapFix();
        try {
            if (location != null) {
                double lat = location.getLatitude(), lon = location.getLongitude();
                JSONObject point = new JSONObject();
                if (Double.isFinite(bearing)) point.put("bearing", trueBearing(bearing));
                features.put(feature("Point", new JSONArray().put(lon).put(lat), point));
                if (location.hasAccuracy()) {
                    JSONArray ring = new JSONArray();
                    // Convert the accuracy radius to angular distance for the spherical destination formula.
                    double distance = location.getAccuracy() / EARTH_RADIUS_METERS;
                    double origin = Math.toRadians(lat);
                    for (int i = 0; i < ACCURACY_RING_SEGMENTS; i++) {
                        double angle = 2 * Math.PI * i / ACCURACY_RING_SEGMENTS;
                        double y = Math.asin(Math.sin(origin) * Math.cos(distance) +
                                Math.cos(origin) * Math.sin(distance) * Math.cos(angle));
                        double x = lon + Math.toDegrees(Math.atan2(Math.sin(angle) * Math.sin(distance) * Math.cos(origin),
                                Math.cos(distance) - Math.sin(origin) * Math.sin(y)));
                        ring.put(new JSONArray().put(x).put(Math.toDegrees(y)));
                    }
                    ring.put(ring.get(0));
                    features.put(feature("Polygon", new JSONArray().put(ring), new JSONObject()));
                }
            }
            source.setGeoJson(new JSONObject().put("type", "FeatureCollection").put("features", features).toString());
        } catch (JSONException ignored) {}
    }

    private JSONObject feature(String type, JSONArray coordinates, JSONObject properties) throws JSONException {
        return new JSONObject().put("type", "Feature").put("properties", properties)
                .put("geometry", new JSONObject().put("type", type).put("coordinates", coordinates));
    }

    @Override public void onLocationChanged(Location location) {
        fix = new Location(location);
        remember(location);
        update();
        changed.run();
    }

    @Override public void onProviderDisabled(String provider) {
        fix = null;
        update();
        changed.run();
    }
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
}
