package id.anima;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import btools.expressions.BExpressionContextWay;
import btools.mapaccess.GeometryDecoder;
import btools.mapaccess.NodesCache;
import btools.mapaccess.OsmLink;
import btools.mapaccess.OsmNode;
import btools.router.ProfileCache;
import btools.router.RoutingContext;

/**
 * The real streets around each turn, bend by bend, from the same road data as the route. The turn hints only tell
 * the angle at which the other roads leave. No Android classes.
 */
final class Around {
    /** Metres of road from the turn up to which streets are followed, and the most of them at one turn. */
    private static final float REACH = 170, FAST = 330;
    private static final int MOST = 160;
    /** Metres within which also those are shown that no way leads to. */
    private static final float CLOSE = 75;

    private static final class Reached {
        final OsmNode node;
        final float metres;
        Reached(OsmNode n, float m) { node = n; metres = m; }
    }

    /** Fills in the streets of every turn. Without them the picture is only a guess, but the route is as good as before. */
    static void fill(Route r, List<Route.Step> steps, File roads, RoutingContext rules) {
        NodesCache cache = null;
        try {
            ProfileCache.parseProfile(rules); // the search has given it back
            BExpressionContextWay tags = rules.expctxWay;
            Router.tags(tags);
            for (Route.Step s : steps) {
                if (s.turn == Route.ARRIVE || s.turn == Route.BACK) continue;
                // A cache gives every crossing only once, so each turn needs its own; the open files go on to the next.
                cache = new NodesCache(roads, tags, false, 24L << 20, cache, false);
                s.streets = at(roads, cache, tags, r, s);
            }
        } catch (RuntimeException e) {
            // The road data is damaged there; the turns left without streets are not drawn.
        } finally {
            if (cache != null) cache.close();
            ProfileCache.releaseProfile(rules);
        }
    }

    private static Route.Street[] at(File roads, NodesCache cache, BExpressionContextWay tags, Route r, Route.Step s) {
        long x = Math.round((r.lon[s.index] + 180) * 1e6), y = Math.round((r.lat[s.index] + 90) * 1e6);
        OsmNode start = cache.nodesMap.get((int) x, (int) y);
        Land.Finder near = new Land.Finder(r.lat[s.index], r.lon[s.index], CLOSE);
        if (start == null) {
            start = new OsmNode(x << 32 | y);
            start.setHollow();
            cache.nodesMap.put(start);
            cache.waypointMatcher = near;
            Land.load(cache, (int) x, (int) y);
            cache.waypointMatcher = null;
        }
        if (start == null || !cache.obtainNonHollowNode(start)) return null;
        float reach = s.from.size == Route.Way.MOTORWAY || s.onto.size == Route.Way.MOTORWAY ? FAST : REACH;
        List<Route.Street> found = new ArrayList<>();
        Map<OsmNode, Float> best = new HashMap<>();
        Set<OsmLink> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        PriorityQueue<Reached> next = new PriorityQueue<>(16, (a, b) -> Float.compare(a.metres, b.metres));
        next.add(new Reached(start, 0));
        best.put(start, 0f);
        GeometryDecoder shapes = new GeometryDecoder();
        while (!next.isEmpty() && found.size() < MOST) {
            Reached at = next.poll();
            if (at.metres > best.get(at.node)) continue;
            for (OsmLink l = at.node.firstlink; l != null; l = l.getNext(at.node)) {
                OsmNode to = l.getTarget(at.node);
                if (to == null || l.descriptionBitmap == null || !seen.add(l) || !cache.obtainNonHollowNode(to)) continue;
                Route.Street w = Land.street(tags, shapes, l, at.node, to);
                if (w == null) continue;
                float metres = at.metres;
                for (int i = 1; i < w.lat.length; i++) metres += (float) Route.distance(w.lat[i - 1], w.lon[i - 1], w.lat[i], w.lon[i]);
                w.from = at.metres;
                found.add(w);
                Float old = best.get(to);
                if (metres < reach && (old == null || metres < old)) {
                    best.put(to, metres);
                    next.add(new Reached(to, metres));
                }
            }
        }
        // What passes above or below, which one cannot turn into: a flyover, or the street under it.
        Set<Long> reached = new HashSet<>();
        for (OsmNode n : best.keySet()) reached.add(n.getIdFromPos());
        List<long[]> apart = new ArrayList<>();
        for (long[] e : near.found) if (!reached.contains(e[0]) && !reached.contains(e[1])) apart.add(e);
        boolean above = false;
        for (Route.Street w : found) above |= w.way.bridge && w.from < CLOSE;
        List<Route.Street> more = Land.read(roads, tags, apart);
        Set<Long> bridge = new HashSet<>(); // where one ends, the road that goes on
        for (Route.Street w : more) if (w.way.bridge) for (int i = 0; i < 2; i++) bridge.add(w.end(i));
        for (Route.Street w : more) if (!w.minor && !w.way.tunnel && (above || w.way.bridge || bridge.contains(w.end(0)) || bridge.contains(w.end(1)))) {
            w.apart = true;
            found.add(w);
        }
        return found.toArray(new Route.Street[0]);
    }

    private Around() { }
}
