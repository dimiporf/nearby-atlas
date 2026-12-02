package org.nearbyatlas;

import android.content.res.ColorStateList;
import android.content.SharedPreferences;
import android.widget.CheckBox;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.expressions.Expression;
import org.maplibre.android.style.layers.CircleLayer;
import org.maplibre.android.style.layers.SymbolLayer;
import static org.maplibre.android.style.expressions.Expression.*;
import static org.maplibre.android.style.layers.PropertyFactory.*;
import static org.maplibre.android.style.layers.Property.NONE;
import static org.maplibre.android.style.layers.Property.VISIBLE;
import static org.maplibre.android.style.layers.Property.TEXT_ANCHOR_TOP;

/** Installs and applies saved visibility filters for map features and position layers. */
final class MapFilters {
    static final String DOTS = "atlas-poi-dots";
    static final String LABELS = "atlas-poi-labels";
    private static final String[] NAMES = {"Public transport", "Food and groceries", "Fuel and charging",
            "Public services", "Parks and recreation", "Street names and route numbers",
            "Roads and paths", "Lakes and rivers", "Hospitals and clinics", "Pharmacies",
            "Drinking water", "Emergency services", "Civil protection sites",
            "Personal pins", "My position and accuracy", "Place names"};
    private static final String[][] EXTRA = {
            {"bus", "rail", "ferry", "station", "bus_stop"},
            {"grocery", "supermarket", "bakery", "restaurant", "cafe", "fast_food", "convenience"},
            {"fuel", "charging_station"},
            {"townhall", "post_office", "toilets", "community_centre"},
            {"park", "playground", "sports_centre", "picnic_site"}
    };
    private static final String[] HEALTH = {"hospital", "clinic", "doctors"};
    private static final String[] PHARMACIES = {"pharmacy"};
    private static final String[] WATER = {"drinking_water"};
    private static final String[] RESPONSE = {"fire_station", "police", "ambulance_station", "emergency_phone"};
    private static final String[] CIVIL = {"civil_defense_shelter", "bomb_shelter", "emergency_assembly_point"};
    private static final int STREET_LABELS = 1 << EXTRA.length;
    private static final int ROADS = 1 << 6;
    private static final int BODIES_OF_WATER = 1 << 7;
    private static final int MEDICAL = 1 << 8;
    private static final int PHARMACY = 1 << 9;
    private static final int POTABLE = 1 << 10;
    private static final int SERVICES = 1 << 11;
    private static final int PROTECTION = 1 << 12;
    private static final int PERSONAL = 1 << 13;
    private static final int POSITION = 1 << 14;
    private static final int PLACE_LABELS = 1 << 15;
    private static final int BASE_MAP = ROADS | BODIES_OF_WATER;
    private static final int INITIAL = BASE_MAP | MEDICAL | PHARMACY | POTABLE
            | SERVICES | PROTECTION | PERSONAL | POSITION | PLACE_LABELS;
    private final SharedPreferences prefs;

    MapFilters(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    void install(Style style, boolean dark) {
        for (var layer : style.getLayers()) {
            String id = layer.getId();
            boolean core = id.equals("background") || streetLabel(id) ||
                    id.startsWith("water") || road(id);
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
                        any(matches(HEALTH), matches(PHARMACIES)), tint(dark ? "#AD4038" : "#846645"),
                        matches(WATER), tint(dark ? "#287DB0" : "#426C82"),
                        matches(RESPONSE), tint(dark ? "#A65C20" : "#AA8143"),
                        matches(CIVIL), tint(dark ? "#775393" : "#746978"), tint(dark ? "#656C5B" : "#87765F"))),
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
    }

    void select(AtlasActivity activity, Style style) {
        boolean[] checks = new boolean[NAMES.length];
        int current = mask();
        MapPanel sheet = new MapPanel(activity, "Map details");
        for (int i = 0; i < checks.length; i++) {
            int index = i;
            checks[i] = (current & (1 << i)) != 0;
            CheckBox row = new CheckBox(activity);
            row.setMinHeight(AtlasLayout.dp(activity, 48));
            row.setText(NAMES[i]);
            row.setTextColor(sheet.ink);
            row.setButtonTintList(ColorStateList.valueOf(sheet.ink));
            row.setChecked(checks[i]);
            row.setOnCheckedChangeListener((button, checked) -> checks[index] = checked);
            sheet.content.addView(row);
        }
        sheet.footerAction("Apply", () -> {
            int mask = 0;
            for (int i = 0; i < checks.length; i++) if (checks[i]) mask |= 1 << i;
            saveAndApply(style, mask);
            sheet.dismiss();
        });
        sheet.action("Hide optional details", () -> {
            saveAndApply(style, BASE_MAP | PERSONAL | POSITION);
            sheet.dismiss();
        });
        sheet.action("Restore defaults", () -> {
            saveAndApply(style, INITIAL);
            sheet.dismiss();
        });
        sheet.action("Cancel", sheet::dismiss);
        sheet.show();
    }

    private int mask() {
        // Migrate the older POI-only setting when the combined map-layer setting is absent.
        int filters = prefs.getInt("mapLayerFilters", INITIAL | prefs.getInt("poiFilters", 0));
        return filters == 0 ? BASE_MAP : filters;
    }

    private void saveAndApply(Style style, int mask) {
        prefs.edit().putInt("mapLayerFilters", mask).apply();
        apply(style);
    }

    void apply(Style style) {
        java.util.List<String> visible = new java.util.ArrayList<>();
        int selectedFilters = mask();
        if ((selectedFilters & MEDICAL) != 0) {
            java.util.Collections.addAll(visible, HEALTH);
        }
        if ((selectedFilters & PHARMACY) != 0) {
            java.util.Collections.addAll(visible, PHARMACIES);
        }
        if ((selectedFilters & POTABLE) != 0) {
            java.util.Collections.addAll(visible, WATER);
        }
        if ((selectedFilters & SERVICES) != 0) {
            java.util.Collections.addAll(visible, RESPONSE);
        }
        if ((selectedFilters & PROTECTION) != 0) {
            java.util.Collections.addAll(visible, CIVIL);
        }
        for (var layer : style.getLayers()) {
            String id = layer.getId();
            int filter = streetLabel(id) ? STREET_LABELS : road(id) ? ROADS
                    : id.startsWith("water") ? BODIES_OF_WATER
                    : id.equals("pin-dots") ? PERSONAL
                    : id.startsWith("atlas-current-") || id.startsWith("atlas-accuracy") ? POSITION : 0;
            if (filter != 0) {
                layer.setProperties(visibility((selectedFilters & filter) != 0 ? VISIBLE : NONE));
            }
        }
        for (int i = 0; i < EXTRA.length; i++) {
            if ((selectedFilters & (1 << i)) != 0) {
                visible.addAll(java.util.Arrays.asList(EXTRA[i]));
            }
        }
        CircleLayer dots = style.getLayerAs(DOTS);
        SymbolLayer labels = style.getLayerAs(LABELS);
        if (dots != null) {
            dots.setProperties(visibility(visible.isEmpty() ? NONE : VISIBLE));
        }
        if (labels != null) {
            labels.setProperties(visibility(visible.isEmpty() || (selectedFilters & PLACE_LABELS) == 0
                    ? NONE : VISIBLE));
        }
        if (!visible.isEmpty()) {
            Expression filter = matches(visible.toArray(new String[0]));
            if (dots != null) dots.setFilter(filter);
            if (labels != null) labels.setFilter(filter);
        }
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

    private static boolean road(String id) {
        return (id.startsWith("road_") || id.startsWith("bridge_") || id.startsWith("tunnel_"))
                && !id.contains("rail");
    }

    private static Expression tint(String value) {
        return color(android.graphics.Color.parseColor(value));
    }
}
