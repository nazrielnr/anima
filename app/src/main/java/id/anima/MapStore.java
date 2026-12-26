package id.anima;

import android.content.Context;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.offline.OfflineManager;
import org.maplibre.android.offline.OfflineRegion;
import org.maplibre.android.offline.OfflineRegionError;
import org.maplibre.android.offline.OfflineRegionStatus;
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Parts of the map, with their buildings, that stay on the disk. What has been seen lately stays there anyway; this is for land without a network. UI thread. */
final class MapStore {
    /** The same tiles as those of the launcher's own style, which cannot be named here because it is no address. */
    private static final String STYLE = "https://tiles.openfreemap.org/styles/liberty";
    private static final int FROM = 5, TO = 14;
    /** Bytes of one tile, on average over a city and the land around it; see docs/COUNTRIES.md. */
    private static final int TILE = 42_000;
    /** So many tiles at most, out of regard for a server that others pay for. */
    static final int MOST = 24_000;

    static final class Area {
        OfflineRegion region;
        String name = "";
        long bytes, tiles, wanted;
        boolean running;
    }

    private final OfflineManager manager;
    private final Runnable changed;
    final List<Area> areas = new ArrayList<>();
    String trouble;

    MapStore(Context c, Runnable changed) {
        manager = OfflineManager.getInstance(c);
        this.changed = changed;
        list();
    }

    /** Tiles of the map around a place, so many kilometres in each direction. */
    static long tiles(double lat, double km) {
        long all = 0;
        for (int z = FROM; z <= TO; z++) {
            double wide = 40075 * Math.cos(Math.toRadians(lat)) / (1 << z), n = Math.ceil(2 * km / wide) + 1;
            all += (long) (n * n);
        }
        return all;
    }
    static long bytes(double lat, double km) { return tiles(lat, km) * TILE; }

    private void list() {
        manager.listOfflineRegions(new OfflineManager.ListOfflineRegionsCallback() {
            @Override public void onList(OfflineRegion[] all) {
                areas.clear();
                if (all != null) for (OfflineRegion r : all) areas.add(area(r));
                changed.run();
            }
            @Override public void onError(String why) { failed(why); }
        });
    }

    private Area area(OfflineRegion r) {
        Area a = new Area();
        a.region = r;
        try {
            a.name = new JSONObject(new String(r.getMetadata(), StandardCharsets.UTF_8)).optString("name");
        } catch (JSONException | RuntimeException ignored) { }
        r.getStatus(new OfflineRegion.OfflineRegionStatusCallback() {
            @Override public void onStatus(OfflineRegionStatus s) {
                if (s != null) status(a, s);
            }
            @Override public void onError(String why) { }
        });
        r.setObserver(new OfflineRegion.OfflineRegionObserver() {
            @Override public void onStatusChanged(OfflineRegionStatus s) { status(a, s); }
            @Override public void onError(OfflineRegionError e) { Log.i(HomeActivity.TAG, "map area: " + e.getReason()); }
            @Override public void mapboxTileCountLimitExceeded(long limit) { failed(String.valueOf(limit)); }
        });
        return a;
    }

    private void status(Area a, OfflineRegionStatus s) {
        a.bytes = s.getCompletedResourceSize();
        a.tiles = s.getCompletedResourceCount();
        a.wanted = s.getRequiredResourceCount();
        a.running = s.getDownloadState() == OfflineRegion.STATE_ACTIVE && !s.isComplete();
        if (s.isComplete()) a.region.setDownloadState(OfflineRegion.STATE_INACTIVE);
        changed.run();
    }

    private void failed(String why) {
        trouble = why;
        changed.run();
    }

    void add(String name, double lat, double lon, double km) {
        double up = km / 111.2, side = up / Math.max(.05, Math.cos(Math.toRadians(lat)));
        LatLngBounds b = new LatLngBounds.Builder().include(new LatLng(Math.min(85, lat + up), Math.min(180, lon + side))).include(new LatLng(Math.max(-85, lat - up), Math.max(-180, lon - side))).build();
        byte[] about;
        try {
            about = new JSONObject().put("name", name).toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            about = new byte[0];
        }
        trouble = null;
        manager.createOfflineRegion(new OfflineTilePyramidRegionDefinition(STYLE, b, FROM, TO, 1), about, new OfflineManager.CreateOfflineRegionCallback() {
            @Override public void onCreate(OfflineRegion r) {
                Area a = area(r);
                a.name = name;
                a.running = true;
                areas.add(a);
                r.setDownloadState(OfflineRegion.STATE_ACTIVE);
                changed.run();
            }
            @Override public void onError(String why) { failed(why); }
        });
    }

    void run(Area a, boolean on) {
        a.region.setDownloadState(on ? OfflineRegion.STATE_ACTIVE : OfflineRegion.STATE_INACTIVE);
        a.running = on;
    }

    void remove(Area a) {
        a.region.setDownloadState(OfflineRegion.STATE_INACTIVE);
        a.region.delete(new OfflineRegion.OfflineRegionDeleteCallback() {
            @Override public void onDelete() { list(); }
            @Override public void onError(String why) { failed(why); }
        });
    }
}
