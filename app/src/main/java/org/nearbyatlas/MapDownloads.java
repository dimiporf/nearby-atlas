package org.nearbyatlas;

import android.os.Handler;
import android.widget.Toast;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import okhttp3.*;
import org.maplibre.android.geometry.*;
import org.maplibre.android.module.http.HttpRequestUtil;
import org.maplibre.android.offline.*;

final class MapDownloads {
    static final String STYLE = "https://tiles.openfreemap.org/styles/liberty";
    private static final long MAX_BYTES = 50_000_000;
    private static volatile Budget budget;
    private static boolean configured;
    private final AtlasActivity screen;
    private final OfflineManager manager;
    private final Handler main = new Handler(android.os.Looper.getMainLooper());
    private OfflineRegion active;

    MapDownloads(AtlasActivity screen) {
        this.screen = screen;
        manager = OfflineManager.getInstance(screen);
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
            if (++requests > 3000) throw new IOException("Offline request limit reached");
        }
        synchronized Response account(Response response) throws IOException {
            var body = response.body();
            long remaining = MAX_BYTES - bytes;
            var source = body.source();
            if (remaining <= 0 || source.request(remaining + 1)) {
                bytes = MAX_BYTES;
                throw new IOException("Offline download reached the 50 MB limit");
            }
            byte[] data = body.bytes();
            bytes += data.length;
            return response.newBuilder().body(ResponseBody.create(body.contentType(), data)).build();
        }
    }

    void download(LatLng center, int km, Runnable ready) {
        if (budget != null) { notice("A download is already running"); return; }
        double lat = center.getLatitude(), lon = center.getLongitude();
        double dy = km / 110.5;
        double dx = dy / Math.cos(Math.toRadians(lat));
        if (Math.abs(lat) + dy >= 85 || Math.abs(lon) + dx >= 180) {
            notice("This area crosses the supported map limits"); return;
        }
        LatLngBounds area = LatLngBounds.from(lat + dy, lon + dx, lat - dy, lon - dx);
        var definition = new OfflineTilePyramidRegionDefinition(STYLE, area, 10, 16, 1f);
        budget = new Budget();
        MapPanel progress = new MapPanel(screen, "Downloading offline map");
        android.widget.TextView detail = new android.widget.TextView(screen);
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
                        if (budget == null || !progress.isShowing()) { delete(region); return; }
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
                        budget = null;
                        progress.dismiss();
                        notice("Could not start download");
                    }
                });
    }

    void saved(java.util.function.Consumer<OfflineRegion> open) {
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
                if (screen.isFinishing() || screen.isDestroyed()) return;
                MapPanel.choose(screen, "Saved offline maps", names.toArray(new String[0]), index -> {
                            OfflineRegion region = saved.get(index);
                            region.getStatus(new OfflineRegion.OfflineRegionStatusCallback() {
                                @Override public void onStatus(OfflineRegionStatus status) {
                                    if (status.isComplete()) open.accept(region);
                                    else if (!screen.isFinishing() && !screen.isDestroyed()) {
                                        MapPanel incomplete = new MapPanel(screen, "Incomplete download");
                                        incomplete.action("Remove", () -> {
                                            delete(region);
                                            incomplete.dismiss();
                                        });
                                        incomplete.action("Back", incomplete::dismiss);
                                        incomplete.show();
                                    }
                                }
                                @Override public void onError(String error) { notice("Could not read saved map"); }
                            });
                        });
            }
            @Override public void onError(String error) { notice("Could not list saved maps"); }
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
        region.delete(new OfflineRegion.OfflineRegionDeleteCallback() {
            @Override public void onDelete() {}
            @Override public void onError(String error) { notice("Could not remove incomplete map"); }
        });
    }

    private void notice(String value) { Toast.makeText(screen, value, Toast.LENGTH_LONG).show(); }
}
