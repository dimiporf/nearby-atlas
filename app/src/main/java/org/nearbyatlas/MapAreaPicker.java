package org.nearbyatlas;

import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.location.Address;
import android.location.Geocoder;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.maplibre.android.geometry.LatLng;

/** Lets the user choose a map center by city search, device location, or coordinates. */
final class MapAreaPicker {
    private final AtlasActivity activity;
    private final MapPanel sheet;
    private final Consumer<LatLng> selected;
    private final LinearLayout city, coordinates, results;
    private final Button cityTab, coordinatesTab;
    private final EditText cityName, latitude, longitude;
    private final TextView message;
    private final boolean firstRun;
    private int searchGeneration;
    private final boolean wide, dark;
    private final int panelColor, edgeColor, accentColor;

    MapAreaPicker(AtlasActivity activity, boolean first, Consumer<LatLng> selected, Runnable skipped) {
        this.activity = activity;
        this.selected = selected;
        this.firstRun = first;
        Configuration config = activity.getResources().getConfiguration();
        wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.screenWidthDp >= 620;
        dark = GlassPanel.dark(activity);
        panelColor = dark ? 0xff30372c : 0xfffbf4e7;
        edgeColor = dark ? 0xff757e64 : 0xffb7a382;
        accentColor = dark ? 0xffc4d397 : 0xffe5cea6;
        sheet = new MapPanel(activity, null, wide ? 680 : 460);
        sheet.content.setFocusableInTouchMode(true);
        TextView heading = text(first ? "Set your first offline map" : "Choose map location");
        heading.setTextSize(wide ? 19 : 23);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        heading.setGravity(Gravity.CENTER);
        sheet.content.addView(heading);
        if (first) {
            TextView detail = text("Choose the center of your 3 km offline map.");
            detail.setTextColor(sheet.muted);
            detail.setGravity(Gravity.CENTER);
            addRow(sheet.content, detail, 2);
        }
        LinearLayout tabs = new LinearLayout(activity);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.setBackground(GlassPanel.surface(activity, panelColor, edgeColor, 6));
        cityTab = button("City", () -> selectTab(true));
        coordinatesTab = button("Coordinates", () -> selectTab(false));
        tabs.addView(cityTab, cell(0));
        tabs.addView(coordinatesTab, cell(6));
        addRow(sheet.content, tabs, 8);

        city = column();
        cityName = field("City or city, country", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        Button findCity = button("Find city", this::search);
        cityName.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        cityName.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            search();
            return true;
        });
        if (wide) {
            LinearLayout row = new LinearLayout(activity);
            row.addView(cityName, cell(0));
            addInlineAction(row, findCity);
            city.addView(row);
        } else {
            addRow(city, cityName, 0);
            addRow(city, findCity, 8);
        }
        results = column();
        city.addView(results);
        addRow(sheet.content, city, 10);

        coordinates = column();
        int number = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED;
        latitude = field("Latitude", number);
        longitude = field("Longitude", number);
        latitude.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        longitude.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        longitude.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            useCoordinates();
            return true;
        });
        LinearLayout inputs = new LinearLayout(activity);
        inputs.addView(latitude, cell(0));
        inputs.addView(longitude, cell(8));
        Button useCoordinates = button("Use coordinates", this::useCoordinates);
        if (wide) addInlineAction(inputs, useCoordinates);
        coordinates.addView(inputs);
        if (!wide) addRow(coordinates, useCoordinates, 8);
        addRow(sheet.content, coordinates, 10);

        message = text("");
        message.setGravity(Gravity.CENTER);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addRow(sheet.content, message, 6);
        Button close = button(first ? "Not now" : "Cancel", () -> {
            sheet.dismiss();
            skipped.run();
        });
        styleTab(close, false);
        addRow(sheet.content, close, 8);
        sheet.setOnCancelListener(dialog -> skipped.run());
        selectTab(true);
    }

    void show() { sheet.show(); sheet.content.requestFocus(); }

    android.os.Bundle snapshot() {
        if (!sheet.isShowing()) return null;
        android.os.Bundle state = new android.os.Bundle();
        state.putBoolean("first", firstRun);
        state.putBoolean("cityTab", city.getVisibility() == View.VISIBLE);
        state.putString("cityName", cityName.getText().toString());
        state.putString("latitude", latitude.getText().toString());
        state.putString("longitude", longitude.getText().toString());
        return state;
    }

    void restore(android.os.Bundle state) {
        selectTab(state.getBoolean("cityTab", true));
        cityName.setText(state.getString("cityName"));
        latitude.setText(state.getString("latitude"));
        longitude.setText(state.getString("longitude"));
    }

    private void selectTab(boolean useCity) {
        city.setVisibility(useCity ? View.VISIBLE : View.GONE);
        coordinates.setVisibility(useCity ? View.GONE : View.VISIBLE);
        styleTab(cityTab, useCity);
        styleTab(coordinatesTab, !useCity);
        // Invalidate any geocoder callback that belongs to the previous tab.
        searchGeneration++;
        showMessage("");
    }

    private void styleTab(Button tab, boolean selected) {
        tab.setSelected(selected);
        tab.setTextColor(selected ? 0xff322719 : sheet.ink);
        tab.setBackground(surface(selected ? accentColor : panelColor, edgeColor));
    }

    private RippleDrawable surface(int fill, int edge) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x33ffffff : 0x332e2116),
                GlassPanel.surface(activity, fill, edge, 6), null);
    }

    private void showMessage(String value) {
        message.setText(value);
        message.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void search() {
        String query = cityName.getText().toString().trim();
        if (query.isEmpty()) { showMessage("Enter a city name."); return; }
        if (!Geocoder.isPresent()) { showMessage("City search is unavailable. Use Coordinates."); return; }
        var keyboard = activity.getSystemService(android.view.inputmethod.InputMethodManager.class);
        keyboard.hideSoftInputFromWindow(cityName.getWindowToken(), 0);
        cityName.clearFocus();
        // Only the newest search may update this sheet when its background lookup completes.
        int requestGeneration = ++searchGeneration;
        results.removeAllViews();
        showMessage("Searching…");
        new Thread(() -> {
            List<Address> matches;
            try {
                matches = new Geocoder(activity.getApplicationContext()).getFromLocationName(query, 5);
            } catch (IOException | RuntimeException error) {
                activity.runOnUiThread(() -> showSearchError(requestGeneration));
                return;
            }
            List<Address> places = matches == null ? List.of() : new ArrayList<>(matches);
            activity.runOnUiThread(() -> showPlaces(requestGeneration, query, places));
        }, "atlas-city-search").start();
    }

    private void showSearchError(int requestGeneration) {
        if (sheet.isShowing() && requestGeneration == searchGeneration) {
            showMessage("City search failed. Check internet or use Coordinates.");
        }
    }

    private void showPlaces(int requestGeneration, String query, List<Address> places) {
        // The sheet may have closed or switched tabs while the geocoder ran off the UI thread.
        if (!sheet.isShowing() || requestGeneration != searchGeneration) return;
        for (Address place : places) {
            if (!place.hasLatitude() || !place.hasLongitude()) continue;
            String name = placeName(place, query);
            addRow(results, button(name, () -> use(new LatLng(place.getLatitude(), place.getLongitude()))), 6);
        }
        showMessage(results.getChildCount() == 0 ? "No cities found. Try adding the country." : "");
    }

    private String placeName(Address place, String fallback) {
        String name = place.getLocality() != null ? place.getLocality() : place.getFeatureName();
        if (name == null) name = fallback;
        String region = place.getAdminArea();
        if (region != null && !region.equals(name)) name += ", " + region;
        if (place.getCountryName() != null) name += ", " + place.getCountryName();
        return name;
    }

    private void useCoordinates() {
        // Validate latitude first so the first invalid field receives focus and its own prompt.
        Double lat = coordinate(latitude, 85);
        if (lat == null) return;
        Double lon = coordinate(longitude, 180);
        if (lon != null) use(new LatLng(lat, lon));
    }

    private Double coordinate(EditText field, int exclusiveLimit) {
        try {
            // Accept decimal commas as well as decimal points in manually entered coordinates.
            double value = Double.parseDouble(field.getText().toString().trim().replace(',', '.'));
            if (Double.isFinite(value) && Math.abs(value) < exclusiveLimit) return value;
        } catch (NumberFormatException ignored) {
            // Empty and malformed values use the same field-specific prompt.
        }
        field.requestFocus();
        field.setError(field.getHint() + " must be greater than -" + exclusiveLimit
                + " and less than " + exclusiveLimit + ".");
        return null;
    }

    private void use(LatLng center) {
        sheet.dismiss();
        selected.accept(center);
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(activity);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private TextView text(String value) {
        TextView text = new TextView(activity);
        text.setText(value);
        text.setTextColor(sheet.ink);
        text.setPadding(dp(4), dp(2), dp(4), dp(2));
        return text;
    }

    private EditText field(String hint, int inputType) {
        EditText field = new EditText(activity);
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setHint(hint);
        field.setTextColor(sheet.ink);
        field.setHintTextColor(sheet.muted);
        field.setTextSize(15);
        field.setMinHeight(dp(48));
        field.setPaddingRelative(dp(12), dp(8), dp(12), dp(8));
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused},
                GlassPanel.surface(activity, panelColor, dark ? accentColor : 0xff805f32, 6));
        background.addState(new int[0], GlassPanel.surface(activity, panelColor, edgeColor, 6));
        field.setBackgroundTintList(null);
        field.setBackground(background);
        return field;
    }

    private int dp(int value) { return AtlasLayout.dp(activity, value); }

    private LinearLayout.LayoutParams cell(int margin) {
        var size = new LinearLayout.LayoutParams(0, -2, 1);
        size.setMarginStart(dp(margin));
        return size;
    }

    private void addInlineAction(LinearLayout row, View action) {
        var size = new LinearLayout.LayoutParams(-2, -2);
        size.setMarginStart(dp(8));
        row.addView(action, size);
    }

    private void addRow(LinearLayout parent, View view, int margin) {
        var size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(margin);
        parent.addView(view, size);
    }

    private Button button(String label, Runnable action) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextColor(0xff362a1e);
        button.setBackgroundTintList(null);
        button.setBackground(surface(accentColor, edgeColor));
        button.setPaddingRelative(dp(10), dp(4), dp(10), dp(4));
        button.setMinHeight(AtlasLayout.dp(activity, 48));
        button.setOnClickListener(v -> action.run());
        return button;
    }
}
