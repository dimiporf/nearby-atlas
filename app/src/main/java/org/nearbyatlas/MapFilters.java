package org.nearbyatlas;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.expressions.Expression;
import org.maplibre.android.style.layers.CircleLayer;
import org.maplibre.android.style.layers.SymbolLayer;
import static org.maplibre.android.style.expressions.Expression.*;
import static org.maplibre.android.style.layers.PropertyFactory.*;
import static org.maplibre.android.style.layers.Property.NONE;
import static org.maplibre.android.style.layers.Property.VISIBLE;
import static org.maplibre.android.style.layers.Property.TEXT_ANCHOR_TOP;

final class MapFilters {
    static final String DOTS = "atlas-poi-dots";
    static final String LABELS = "atlas-poi-labels";
    private static final String[] NAMES = {"Public transport", "Food and groceries", "Fuel and charging",
            "Public services", "Parks and recreation", "Street names and route numbers"};
    private static final String[][] EXTRA = {
            {"bus", "rail", "ferry", "station", "bus_stop"},
            {"grocery", "supermarket", "bakery", "restaurant", "cafe", "fast_food", "convenience"},
            {"fuel", "charging_station"},
            {"townhall", "post_office", "toilets", "community_centre"},
            {"park", "playground", "sports_centre", "picnic_site"}
    };
    private static final String[] HEALTH = {"pharmacy", "hospital", "clinic", "doctors"};
    private static final String[] WATER = {"drinking_water"};
    private static final String[] RESPONSE = {"fire_station", "police", "ambulance_station", "emergency_phone"};
    private static final String[] CIVIL = {"civil_defense_shelter", "bomb_shelter", "emergency_assembly_point"};
    private static final int STREET_LABELS = 1 << EXTRA.length;
    private final SharedPreferences prefs;

    MapFilters(SharedPreferences prefs) { this.prefs = prefs; }

    void install(Style style, boolean dark) {
        for (var layer : style.getLayers()) {
            String id = layer.getId();
            boolean road = (id.startsWith("road_") || id.startsWith("bridge_") || id.startsWith("tunnel_"))
                    && !id.contains("rail");
            boolean core = id.equals("background") || streetLabel(id) ||
                    id.startsWith("water") || road;
            if (!core) layer.setProperties(visibility(NONE));
            else if (dark) {
                if (layer instanceof org.maplibre.android.style.layers.BackgroundLayer)
                    layer.setProperties(backgroundColor("#202820"));
                else if (layer instanceof org.maplibre.android.style.layers.FillLayer && id.startsWith("water"))
                    layer.setProperties(fillColor("#294954"));
                else if (layer instanceof org.maplibre.android.style.layers.LineLayer)
                    layer.setProperties(lineColor(id.startsWith("water") ? "#457781"
                            : id.contains("casing") ? "#333930" : "#9A947A"));
                else if (layer instanceof SymbolLayer)
                    layer.setProperties(textColor("#E5DFC8"), textHaloColor("#252B23"));
            }
        }
        if (style.getSource("openmaptiles") == null) return;
        var dots = new CircleLayer(DOTS, "openmaptiles").withSourceLayer("poi").withProperties(
                circleRadius(6f), circleColor(switchCase(
                        matches(HEALTH), tint("#AD4038"), matches(WATER), tint("#287DB0"),
                        matches(RESPONSE), tint("#A65C20"), matches(CIVIL), tint("#775393"), tint("#656C5B"))),
                circleStrokeColor("#FFFFFF"), circleStrokeWidth(1.5f));
        dots.setMinZoom(13);
        style.addLayer(dots);
        var labels = new SymbolLayer(LABELS, "openmaptiles").withSourceLayer("poi").withProperties(
                textField(coalesce(get("name"), get("subclass"), get("class"))),
                textFont(new String[]{"Noto Sans Regular"}), textSize(12f),
                textColor(dark ? "#F5F0DA" : "#252A24"), textHaloColor(dark ? "#202820" : "#FFFFFF"), textHaloWidth(1.2f),
                textOffset(new Float[]{0f, 0.7f}), textAnchor(TEXT_ANCHOR_TOP));
        labels.setMinZoom(16);
        style.addLayer(labels);
        apply(style);
    }

    void select(AtlasActivity activity, Style style) {
        boolean[] checks = new boolean[NAMES.length];
        int current = prefs.getInt("poiFilters", 0);
        for (int i = 0; i < checks.length; i++) checks[i] = (current & (1 << i)) != 0;
        new AlertDialog.Builder(activity).setTitle("Map details")
                .setMultiChoiceItems(NAMES, checks, (dialog, which, checked) -> checks[which] = checked)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (dialog, button) -> {
                    int mask = 0;
                    for (int i = 0; i < checks.length; i++) if (checks[i]) mask |= 1 << i;
                    prefs.edit().putInt("poiFilters", mask).apply();
                    apply(style);
                }).show();
    }

    private void apply(Style style) {
        java.util.List<String> visible = new java.util.ArrayList<>(java.util.Arrays.asList(HEALTH));
        visible.addAll(java.util.Arrays.asList(WATER));
        visible.addAll(java.util.Arrays.asList(RESPONSE));
        visible.addAll(java.util.Arrays.asList(CIVIL));
        int mask = prefs.getInt("poiFilters", 0);
        for (var layer : style.getLayers()) {
            if (streetLabel(layer.getId())) layer.setProperties(visibility((mask & STREET_LABELS) != 0 ? VISIBLE : NONE));
        }
        for (int i = 0; i < EXTRA.length; i++) {
            if ((mask & (1 << i)) != 0) visible.addAll(java.util.Arrays.asList(EXTRA[i]));
        }
        Expression filter = matches(visible.toArray(new String[0]));
        CircleLayer dots = style.getLayerAs(DOTS);
        SymbolLayer labels = style.getLayerAs(LABELS);
        if (dots != null) dots.setFilter(filter);
        if (labels != null) labels.setFilter(matches(java.util.stream.Stream.of(HEALTH, WATER, RESPONSE, CIVIL)
                .flatMap(java.util.Arrays::stream).toArray(String[]::new)));
    }

    private static Expression matches(String[] categories) {
        Expression[] terms = new Expression[categories.length * 2];
        for (int i = 0; i < categories.length; i++) {
            terms[i * 2] = eq(get("class"), categories[i]);
            terms[i * 2 + 1] = eq(get("subclass"), categories[i]);
        }
        return any(terms);
    }

    private static boolean streetLabel(String id) {
        return id.startsWith("highway-name-") || id.startsWith("highway-shield-") || id.equals("road_shield_us");
    }

    private static Expression tint(String value) {
        return color(android.graphics.Color.parseColor(value));
    }
}
