package org.nearbyatlas;

import android.os.Handler;
import android.widget.Toast;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import okhttp3.*;
import org.maplibre.android.geometry.*;
import org.maplibre.android.module.http.HttpRequestUtil;
import org.maplibre.android.offline.*;

/** Downloads bounded offline map regions and manages the saved areas owned by MapLibre. */
final class MapDownloads {
    static final String STYLE = "https://tiles.openfreemap.org/styles/liberty";
    // Keep an offline download bounded in both response bytes and request count.
    private static final long MAX_BYTES = 50_000_000;
    private static final int MAX_REQUESTS = 3_000;
    // Approximation used to convert a radius in kilometers to latitude degrees.
    private static final double KM_PER_LATITUDE_DEGREE = 110.5;
    private static final double MAX_SUPPORTED_LATITUDE = 85;
    private static final double MAX_SUPPORTED_LONGITUDE = 180;
    private static volatile Budget budget;
    private static boolean configured;
    private final AtlasActivity activity;
    private final OfflineManager manager;
    private final Handler main = new Handler(android.os.Looper.getMainLooper());
    private OfflineRegion active;
    private final java.util.Set<OfflineRegion> replacing =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    MapDownloads(AtlasActivity activity) {
        this.activity = activity;
        manager = OfflineManager.getInstance(activity);
        // MapLibre uses this shared client for tile requests across the app.
        configureHttp();
    }

    private static synchronized void configureHttp() {
        if (configured) return;
        Dispatcher dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(4);
        dispatcher.setMaxRequestsPerHost(4);
        HttpRequestUtil.setOkHttpClient(new OkHttpClient.Builder().dispatcher(dispatcher)
                .addInterceptor(chain -> {
                    Budget current = budget;
                    Request request = chain.request().newBuilder()
                            .header("User-Agent", "ATLAS-Android/0.2 (github.com/dimiporf/nearby-atlas)").build();
                    if (current != null) current.reserve();
                    Response response = chain.proceed(request);
                    if (current == null || response.body() == null) return response;
                    try {
                        return current.account(response);
                    } catch (IOException error) {
                        response.close();
                        throw error;
                    }
                }).build());
        configured = true;
    }

    private static final class Budget {
        private int requests;
        private long bytes;

        synchronized void reserve() throws IOException {
            if (++requests > MAX_REQUESTS) throw new IOException("Offline request limit reached");
        }

        synchronized Response account(Response response) throws IOException {
            var responseBody = response.body();
            long remainingBytes = MAX_BYTES - bytes;
            // Probe one byte past the remaining allowance before buffering the response.
            if (remainingBytes <= 0 || responseBody.source().request(remainingBytes + 1)) {
                bytes = MAX_BYTES;
                throw new IOException("Offline download reached the 50 MB limit");
            }
            byte[] data = responseBody.bytes();
            bytes += data.length;
            return response.newBuilder().body(ResponseBody.create(responseBody.contentType(), data)).build();
        }
    }

    boolean supports(LatLng center, int km) {
        double dy = km / KM_PER_LATITUDE_DEGREE;
        double lat = center.getLatitude();
        double dx = dy / Math.cos(Math.toRadians(lat));
        // Keep the full download bounds inside the supported latitude/longitude range.
        return Math.abs(lat) + dy < MAX_SUPPORTED_LATITUDE
                && Math.abs(center.getLongitude()) + dx < MAX_SUPPORTED_LONGITUDE;
    }

    interface AreaDownload {
        void start(LatLng center, int km, Runnable ready);
    }

    void download(LatLng center, int km, Runnable ready) {
        if (budget != null) { notice("A download is already running"); return; }
        double lat = center.getLatitude(), lon = center.getLongitude();
        double dy = km / KM_PER_LATITUDE_DEGREE;
        double dx = dy / Math.cos(Math.toRadians(lat));
        if (Math.abs(lat) + dy >= MAX_SUPPORTED_LATITUDE
                || Math.abs(lon) + dx >= MAX_SUPPORTED_LONGITUDE) {
            notice("This area crosses the supported map limits"); return;
        }
        LatLngBounds area = LatLngBounds.from(lat + dy, lon + dx, lat - dy, lon - dx);
        var definition = new OfflineTilePyramidRegionDefinition(STYLE, area, 10, 16, 1f);
        Budget session = new Budget();
        budget = session;
        MapPanel progress = new MapPanel(activity, "Downloading offline map");
        android.widget.TextView detail = new android.widget.TextView(activity);
        detail.setTextColor(progress.ink);
        detail.setText("Preparing " + km + " km around the selected point…");
        progress.content.addView(detail);
        progress.action("Cancel", () -> {
            stop();
            progress.dismiss();
        });
        progress.setCancelable(false);
        progress.show();
        manager.createOfflineRegion(definition, (km + " km").getBytes(StandardCharsets.UTF_8),
                new OfflineManager.CreateOfflineRegionCallback() {
                    @Override public void onCreate(OfflineRegion region) {
                        if (budget != session || !progress.isShowing()) { delete(region); return; }
                        active = region;
                        region.setObserver(new OfflineRegion.OfflineRegionObserver() {
                            @Override public void onStatusChanged(OfflineRegionStatus status) {
                                main.post(() -> {
                                    if (active != region) return;
                                    if (status.isComplete()) {
                                        finish(region);
                                        progress.dismiss();
                                        notice("Offline map ready");
                                        ready.run();
                                    } else detail.setText("Saved " + status.getCompletedResourceCount() +
                                            " resources · " + status.getCompletedResourceSize() / 1024 + " KB");
                                });
                            }
                            @Override public void onError(OfflineRegionError error) {
                                main.post(() -> { if (active == region) {
                                    stop(); progress.dismiss(); notice("Download interrupted. Retry with internet.");
                                }});
                            }
                            @Override public void mapboxTileCountLimitExceeded(long limit) {
                                main.post(() -> { if (active == region) {
                                    stop(); progress.dismiss(); notice("Tile limit reached. Choose a smaller area.");
                                }});
                            }
                        });
                        region.setDownloadState(OfflineRegion.STATE_ACTIVE);
                    }
                    @Override public void onError(String error) {
                        if (budget != session) return;
                        budget = null;
                        progress.dismiss();
                        notice("Could not start download");
                    }
                });
    }

    void saved(java.util.function.Consumer<LatLng> open, AreaDownload download, java.util.function.Consumer<LatLngBounds> removed) {
        manager.listOfflineRegions(new OfflineManager.ListOfflineRegionsCallback() {
            @Override public void onList(OfflineRegion[] regions) {
                java.util.List<OfflineRegion> saved = new java.util.ArrayList<>();
                java.util.List<String> names = new java.util.ArrayList<>();
                if (regions != null) for (OfflineRegion region : regions) {
                    if (region == active) continue;
                    saved.add(region);
                    var center = region.getDefinition().getBounds().getCenter();
                    names.add(String.format(java.util.Locale.ROOT, "%s · %.3f, %.3f",
                            new String(region.getMetadata(), StandardCharsets.UTF_8),
                            center.getLatitude(), center.getLongitude()));
                }
                if (saved.isEmpty()) { notice("No saved maps yet"); return; }
                if (activity.isFinishing() || activity.isDestroyed()) return;
                MapPanel.choose(activity, "Saved offline maps", names.toArray(new String[0]),
                        index -> manage(saved.get(index), open, download, removed));
            }
            @Override public void onError(String error) { notice("Could not list saved maps"); }
        });
    }

    void restoreSaved(java.util.function.Consumer<LatLng> open, AreaDownload download,
                      java.util.function.Consumer<LatLngBounds> removed,
                      double latitude, double longitude, String radius) {
        manager.listOfflineRegions(new OfflineManager.ListOfflineRegionsCallback() {
            @Override public void onList(OfflineRegion[] regions) {
                if (regions != null) for (OfflineRegion region : regions) {
                    LatLng center = region.getDefinition().getBounds().getCenter();
                    String savedRadius = new String(region.getMetadata(), StandardCharsets.UTF_8);
                    if (savedRadius.equals(radius) && Math.abs(center.getLatitude() - latitude) < 0.00001
                            && Math.abs(center.getLongitude() - longitude) < 0.00001) {
                        manage(region, open, download, removed);
                        return;
                    }
                }
                saved(open, download, removed);
            }
            @Override public void onError(String error) { saved(open, download, removed); }
        });
    }

    private void manage(OfflineRegion region, java.util.function.Consumer<LatLng> open,
                        AreaDownload download, java.util.function.Consumer<LatLngBounds> removed) {
        region.getStatus(new OfflineRegion.OfflineRegionStatusCallback() {
            @Override public void onStatus(OfflineRegionStatus status) {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                LatLngBounds bounds = region.getDefinition().getBounds();
                LatLng center = bounds.getCenter();
                String radius = new String(region.getMetadata(), StandardCharsets.UTF_8);
                MapPanel sheet = new MapPanel(activity,
                        status.isComplete() ? "Saved area · " + radius : "Incomplete download",
                        460, "saved-area");
                sheet.savedCenter = center;
                sheet.savedRadius = radius;
                if (status.isComplete()) {
                    sheet.action("Open offline", () -> { sheet.dismiss(); open.accept(center); });
                }
                sheet.action("Change radius", () -> {
                    sheet.dismiss();
                    MapPanel.choose(activity, "New radius", new String[]{"1 km", "2 km", "3 km"}, index -> {
                        int km = index + 1;
                        if (status.isComplete() && radius.equals(km + " km")) {
                            open.accept(center);
                            return;
                        }
                        if (replacing.contains(region)) return;
                        replacing.add(region);
                        download.start(center, km, () -> {
                            if (!replacing.remove(region)) return;
                            delete(region, () -> open.accept(center));
                        });
                        if (budget == null && active == null) replacing.remove(region);
                    });
                });
                sheet.action("Delete area", () -> {
                    sheet.dismiss();
                    MapPanel confirm = new MapPanel(activity, "Delete saved area?");
                    confirm.action("Delete offline map", () -> {
                        confirm.dismiss();
                        delete(region, () -> { notice("Saved map deleted"); removed.accept(bounds); });
                    });
                    confirm.action("Cancel", confirm::dismiss);
                    confirm.show();
                });
                sheet.action("Back", () -> { sheet.dismiss(); saved(open, download, removed); });
                sheet.setOnCancelListener(dialog -> {
                    if (!activity.isChangingConfigurations()) saved(open, download, removed);
                });
                sheet.show();
            }
            @Override public void onError(String error) { notice("Could not read saved map"); }
        });
    }

    private void finish(OfflineRegion region) {
        region.setObserver(null);
        region.setDownloadState(OfflineRegion.STATE_INACTIVE);
        active = null;
        budget = null;
    }

    void stop() {
        if (active != null) {
            OfflineRegion region = active;
            finish(region);
            delete(region);
        } else budget = null;
    }

    private void delete(OfflineRegion region) {
        delete(region, () -> {});
    }

    private void delete(OfflineRegion region, Runnable success) {
        if (region == active) {
            finish(region);
            if (budget != null) budget = null;
        }
        region.delete(new OfflineRegion.OfflineRegionDeleteCallback() {
            @Override public void onDelete() {
                if (!activity.isFinishing() && !activity.isDestroyed()) success.run();
            }
            @Override public void onError(String error) { notice("Could not delete the saved area"); }
        });
    }

    private void notice(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}
