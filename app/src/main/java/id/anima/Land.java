package id.anima;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import btools.codec.WaypointMatcher;
import btools.expressions.BExpressionContextWay;
import btools.expressions.BExpressionMetaData;
import btools.mapaccess.GeometryDecoder;
import btools.mapaccess.NodesCache;
import btools.mapaccess.OsmLink;
import btools.mapaccess.OsmNode;
import btools.mapaccess.OsmTransferNode;

/**
 * All streets around a place, from the road data of the route, also those that no way leads to from there: the other
 * half of a toll road, or what passes below a flyover. No Android classes.
 */
final class Land {
    /** Half a cell of the road data, and the cells around it: a toll road goes on for kilometres without a crossing. */
    private static final int STEP = 12_500;

    /** Looks at the shape of every street while a cell is read, and remembers where those begin that come near enough. */
    static final class Finder implements WaypointMatcher {
        private final double lat, lon, reach;
        private long from, to;
        private int x, y;
        private boolean near;
        /** The two ends of each street that was found. */
        final List<long[]> found = new ArrayList<>();

        Finder(double lat, double lon, double reach) {
            this.lat = lat;
            this.lon = lon;
            this.reach = reach;
        }

        private void line(int toX, int toY) {
            near |= Route.aside(lat, lon, y / 1e6 - 90, x / 1e6 - 180, toY / 1e6 - 90, toX / 1e6 - 180) < reach;
            x = toX;
            y = toY;
        }

        @Override public boolean start(int x1, int y1, int x2, int y2, boolean start) {
            x = x1;
            y = y1;
            from = (long) x1 << 32 | y1;
            to = (long) x2 << 32 | y2;
            near = false;
            return true;
        }

        @Override public void transferNode(int toX, int toY) { line(toX, toY); }

        @Override public void end() {
            line((int) (to >> 32), (int) to);
            if (near) found.add(new long[]{from, to});
        }

        @Override public boolean hasMatch(int x, int y) { return false; }
    }

    private final File roads;
    private final BExpressionContextWay tags;

    /** profile: as for Router. With its own copy of the rules, because this runs beside the search for a way. */
    Land(File profile, File roads) {
        this.roads = roads;
        BExpressionMetaData all = new BExpressionMetaData();
        tags = new BExpressionContextWay(all);
        all.readMetaData(new File(profile.getParentFile(), "lookups.dat"));
        tags.parseFile(profile, "global", new HashMap<>(java.util.Collections.singletonMap("pictures", "1")));
        Router.tags(tags);
    }

    /** Whether the road data of that area is there. */
    boolean knows(double lat, double lon) { return new File(roads, Router.file(lat, lon)).exists(); }

    /** The railways and rivers that the last look around has found. */
    final List<Route.Street> nature = new ArrayList<>();

    /** The streets that come nearer than so many metres. */
    List<Route.Street> around(double lat, double lon, double reach) {
        Finder f = new Finder(lat, lon, reach);
        NodesCache cache = new NodesCache(roads, tags, false, 24L << 20, null, false);
        try {
            cache.waypointMatcher = f;
            int x = (int) Math.round((lon + 180) * 1e6), y = (int) Math.round((lat + 90) * 1e6);
            int n = Math.max(1, (int) Math.ceil(reach / 1500)); // half a cell is some 1400 m
            for (int i = -n; i <= n; i++) for (int k = -n; k <= n; k++) load(cache, x + i * STEP, y + k * STEP);
        } finally {
            cache.close();
        }
        List<Route.Street> all = read(roads, tags, f.found);
        nature.clear();
        for (Route.Street s : all) if (s.way.size >= Route.Way.RAIL) nature.add(s);
        all.removeIf(s -> s.way.size >= Route.Way.RAIL);
        return all;
    }

    /** One cell; whether that was a new one. */
    static boolean load(NodesCache cache, int x, int y) {
        try {
            cache.loadSegmentFor(x, y);
            return true;
        } catch (ClassCastException e) { // it was there already: BRouter then expects its own matcher
            return false;
        } catch (RuntimeException e) { // the next file is not there
            return false;
        }
    }

    /** The streets between those ends. Every node has to be asked for before its cell is read, or it is thrown away. */
    static List<Route.Street> read(File roads, BExpressionContextWay tags, Collection<long[]> ends) {
        List<Route.Street> all = new ArrayList<>();
        if (ends.isEmpty()) return all;
        NodesCache cache = new NodesCache(roads, tags, false, 24L << 20, null, false);
        try {
            Map<Long, OsmNode> node = new HashMap<>();
            Map<Long, Set<Long>> to = new HashMap<>();
            for (long[] e : ends) {
                to.computeIfAbsent(e[0], k -> new HashSet<>()).add(e[1]);
                node.computeIfAbsent(e[0], k -> {
                    OsmNode n = new OsmNode(k);
                    n.setHollow();
                    cache.nodesMap.put(n);
                    return n;
                });
            }
            Set<OsmLink> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            GeometryDecoder shapes = new GeometryDecoder();
            for (Map.Entry<Long, OsmNode> e : node.entrySet()) {
                OsmNode n = e.getValue();
                if (!cache.obtainNonHollowNode(n)) continue;
                for (OsmLink l = n.firstlink; l != null; l = l.getNext(n)) {
                    OsmNode far = l.getTarget(n);
                    if (far == null || !to.get(e.getKey()).contains(far.getIdFromPos()) || !seen.add(l)) continue;
                    Route.Street s = street(tags, shapes, l, n, far);
                    if (s != null) all.add(s);
                }
            }
        } finally {
            cache.close();
        }
        return all;
    }

    /** A piece of road between two nodes in the direction in which it may be driven, or null if it is none. */
    static Route.Street street(BExpressionContextWay tags, GeometryDecoder shapes, OsmLink l, OsmNode from, OsmNode to) {
        if (l.descriptionBitmap == null) return null;
        boolean reverse = l.isReverse(from);
        String kind = tags.getKeyValueDescription(reverse, l.descriptionBitmap);
        if (kind == null) return null;
        Route.Way way = kind.contains("highway=") ? Route.Way.of(kind) : Route.Way.nature(kind);
        if (way == null) return null;
        List<int[]> p = new ArrayList<>();
        p.add(new int[]{from.ilat, from.ilon});
        if (l.geometry != null) for (OsmTransferNode n = shapes.decodeGeometry(l.geometry, from, to, reverse); n != null; n = n.next) p.add(new int[]{n.ilat, n.ilon});
        p.add(new int[]{to.ilat, to.ilon});
        if (reverse != kind.contains("oneway=-1")) Collections.reverse(p);
        Route.Street w = new Route.Street();
        w.way = way;
        w.minor = kind.contains("service=") || kind.contains("highway=track");
        w.lat = new double[p.size()];
        w.lon = new double[p.size()];
        for (int i = 0; i < p.size(); i++) {
            w.lat[i] = p.get(i)[0] / 1e6 - 90;
            w.lon[i] = p.get(i)[1] / 1e6 - 180;
        }
        return w;
    }
}
