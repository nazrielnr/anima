package id.anima;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import btools.router.Hints;
import btools.router.OsmNodeNamed;
import btools.router.OsmPathElement;
import btools.router.OsmTrack;
import btools.router.RoutingContext;
import btools.router.RoutingEngine;

/**
 * Finds the way with BRouter, inside this app and without a network: nobody learns where the car
 * goes. Needs the road data of the area as files, one per 5 x 5 degrees. No Android classes.
 */
final class Router {
    static final class Failed extends Exception {
        /** The road data file that is missing, or null. */
        final String missing;
        Failed(String why, String missing) {
            super(why);
            this.missing = missing;
        }
    }

    private final File profile, roads;
    private volatile RoutingEngine running;

    /** profile: mobil.brf, with lookups.dat beside it. */
    Router(File profile, File roads) {
        this.profile = profile;
        this.roads = roads;
    }

    void cancel() {
        RoutingEngine e = running;
        if (e != null) e.terminate();
    }

    /** heading: compass direction the car moves in, or negative if it stands. Takes seconds: not for the UI thread. */
    Route find(double lat1, double lon1, double lat2, double lon2, float heading, boolean noToll) throws Failed {
        for (double[] p : new double[][]{{lat1, lon1}, {lat2, lon2}}) {
            String f = file(p[0], p[1]);
            if (!new File(roads, f).exists()) throw new Failed("no road data", f);
        }
        List<OsmNodeNamed> ends = new ArrayList<>();
        ends.add(node("from", lat1, lon1));
        ends.add(node("to", lat2, lon2));
        RoutingContext c = new RoutingContext();
        c.localFunction = profile.getPath();
        c.memoryclass = 96;
        Map<String, String> with = new HashMap<>();
        with.put("avoid_toll", noToll ? "1" : "0");
        with.put("avoid_motorways", noToll ? "1" : "0");
        c.keyValues = with;
        if (heading >= 0) {
            c.startDirection = Math.round(heading) % 360;
            c.startDirectionValid = c.forceUseStartDirection = true;
        }
        RoutingEngine e = new RoutingEngine(null, null, roads, ends, c);
        e.quite = true;
        tags(c.expctxWay);
        running = e;
        try {
            e.doRun(120_000);
        } finally {
            running = null;
        }
        OsmTrack t = e.getFoundTrack();
        if (e.getErrorMessage() != null || t == null || t.nodes.size() < 2) throw new Failed(String.valueOf(e.getErrorMessage()), null);
        return read(t, roads, c);
    }

    /** What the pictures of the road need. BRouter leaves out every tag that the profile does not ask for. */
    static void tags(btools.expressions.BExpressionContextWay all) {
        for (String t : new String[]{"lanes", "bridge", "tunnel", "junction"}) {
            int i = all.getLookupNameIdx(t);
            if (i >= 0) all.markLookupIdxUsed(i);
        }
    }

    static String file(double lat, double lon) {
        int x = (int) Math.floor(lon / 5) * 5, y = (int) Math.floor(lat / 5) * 5;
        return (x < 0 ? "W" + -x : "E" + x) + "_" + (y < 0 ? "S" + -y : "N" + y) + ".rd5";
    }

    private static OsmNodeNamed node(String name, double lat, double lon) {
        OsmNodeNamed n = new OsmNodeNamed();
        n.name = name;
        n.ilat = (int) ((lat + 90) * 1_000_000 + .5);
        n.ilon = (int) ((lon + 180) * 1_000_000 + .5);
        return n;
    }

    private static Route read(OsmTrack t, File roads, RoutingContext rules) {
        int n = t.nodes.size();
        Route r = new Route();
        r.lat = new double[n];
        r.lon = new double[n];
        r.at = new float[n];
        r.time = new float[n];
        r.energy = new float[n];
        boolean[] toll = new boolean[n], round = new boolean[n];
        for (int i = 0; i < n; i++) {
            OsmPathElement e = t.nodes.get(i);
            r.lat[i] = e.getILat() / 1e6 - 90;
            r.lon[i] = e.getILon() / 1e6 - 180;
            if (i > 0) r.at[i] = r.at[i - 1] + (float) Route.distance(r.lat[i - 1], r.lon[i - 1], r.lat[i], r.lon[i]);
            r.time[i] = e.getTime();
            r.energy[i] = e.getEnergy() / 3.6e6f;
            String way = Hints.way(t, i);
            toll[i] = way.contains("toll=yes") || way.contains("highway=motorway ") || way.endsWith("highway=motorway");
            r.toll |= toll[i];
            round[i] = way.contains("junction=roundabout");
        }
        List<Route.Step> steps = new ArrayList<>();
        for (int i = 0; i < Hints.count(t); i++) {
            Route.Step s = new Route.Step();
            s.index = Math.min(Hints.index(t, i), n - 1);
            s.exit = Hints.exit(t, i);
            s.turn = turn(Hints.command(t, i));
            s.at = r.at[s.index];
            int after = Math.min(s.index + 1, n - 1);
            s.ontoToll = toll[after] && !toll[s.index];
            s.offToll = !toll[after] && toll[s.index];
            s.from = Route.Way.of(Hints.way(t, s.index));
            s.onto = Route.Way.of(Hints.way(t, after));
            if (s.turn == Route.ROUNDABOUT) {
                int in = s.index, out;
                while (in < n - 1 && in < s.index + 3 && !round[in]) in++;
                for (out = in; out < n - 1 && round[out + 1]; ) out++;
                s.ring = r.circle(Math.max(0, in - 1), out);
            }
            float[] angle = Hints.otherAngles(t, i);
            s.others = new Route.Way[angle.length];
            for (int k = 0; k < angle.length; k++) {
                s.others[k] = Route.Way.of(Hints.otherWay(t, i, k));
                s.others[k].angle = angle[k];
            }
            if (s.turn == Route.STRAIGHT && !s.ontoToll && !s.offToll) continue;
            steps.add(s);
        }
        merge(steps, r);
        Around.fill(r, steps, roads, rules);
        Route.Step end = new Route.Step();
        end.index = n - 1;
        end.turn = Route.ARRIVE;
        end.at = r.at[n - 1];
        steps.add(end);
        r.steps = steps.toArray(new Route.Step[0]);
        return r;
    }

    /**
     * A corner is sometimes drawn with two bends a few metres apart, such as across a divided road. For the driver
     * that is one turn: "belok kanan, lalu belok kanan, 10 m" helps nobody.
     */
    private static void merge(List<Route.Step> steps, Route r) {
        for (int i = 0; i + 1 < steps.size(); ) {
            Route.Step a = steps.get(i), b = steps.get(i + 1);
            int side = bend(a.turn);
            if (side == 0 || side != bend(b.turn) || b.at - a.at > 22 || a.ontoToll || a.offToll) {
                i++;
                continue;
            }
            int from = r.before(Math.max(0, a.at - 20)), to = Math.min(r.before(b.at + 20) + 1, r.size() - 1);
            float all = Guide.turnBetween(Route.bearing(r.lat[from], r.lon[from], r.lat[a.index], r.lon[a.index]), Route.bearing(r.lat[b.index], r.lon[b.index], r.lat[to], r.lon[to]));
            // Beyond half a circle the angle changes its sign.
            float round = all * side < -90 ? 360 - Math.abs(all) : all * side;
            boolean right = side > 0, slight = a.turn == Route.SLIGHT_LEFT || a.turn == Route.SLIGHT_RIGHT;
            // Back on the other side of the same road, or into another street after all?
            boolean back = right && round > 155 && a.from.oneway && b.onto.oneway && !b.onto.link && a.from.size == b.onto.size;
            if (round > 155 && !back && !slight) {
                i++;
                continue;
            }
            a.turn = round < 50 ? right ? Route.SLIGHT_RIGHT : Route.SLIGHT_LEFT : round < 115 ? right ? Route.RIGHT : Route.LEFT
                    : back ? Route.BACK : right ? Route.SHARP_RIGHT : Route.SHARP_LEFT;
            a.onto = b.onto;
            a.ontoToll = b.ontoToll;
            a.offToll = b.offToll;
            steps.remove(i + 1);
        }
    }

    private static int bend(int turn) {
        return turn == Route.LEFT || turn == Route.SLIGHT_LEFT || turn == Route.SHARP_LEFT ? -1 : turn == Route.RIGHT || turn == Route.SLIGHT_RIGHT || turn == Route.SHARP_RIGHT ? 1 : 0;
    }

    /** BRouter's numbers, see its class VoiceHint. */
    private static int turn(int command) {
        switch (command) {
            case 2: return Route.LEFT;
            case 3: return Route.SLIGHT_LEFT;
            case 4: return Route.SHARP_LEFT;
            case 5: return Route.RIGHT;
            case 6: return Route.SLIGHT_RIGHT;
            case 7: return Route.SHARP_RIGHT;
            case 8: case 17: return Route.KEEP_LEFT;
            case 9: case 18: return Route.KEEP_RIGHT;
            case 10: case 11: case 15: return Route.BACK;
            case 13: case 14: return Route.ROUNDABOUT;
            default: return Route.STRAIGHT;
        }
    }
}
