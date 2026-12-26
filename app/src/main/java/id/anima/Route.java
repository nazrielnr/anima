package id.anima;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A way to a place: its points with distance, time and energy up to each, and the turns on it. */
final class Route {
    static final int STRAIGHT = 0, LEFT = 1, RIGHT = 2, SLIGHT_LEFT = 3, SLIGHT_RIGHT = 4, SHARP_LEFT = 5, SHARP_RIGHT = 6,
            KEEP_LEFT = 7, KEEP_RIGHT = 8, BACK = 9, ROUNDABOUT = 10, ARRIVE = 11;

    static final class Step {
        /** The point where to turn. */
        int index;
        int turn;
        /** Which way out of a roundabout, counted from 1. */
        int exit;
        /** Metres from the start of the route. */
        float at;
        /** Name of the road after the turn, once it is known. */
        String road;
        /** The road after the turn is a toll road and the one before is not, and the other way round. */
        boolean ontoToll, offToll;
        /** The road before and after the turn, and the others that meet there. */
        Way from = new Way(), onto = new Way();
        Way[] others = {};
        /** The streets around the turn with their real shape, or null if the road data does not give them. */
        Street[] streets;
        /** Middle and radius of a roundabout: latitude, longitude, metres; or null. */
        double[] ring;
        /** What the road signs say, as far as it is known: Signs fills this in. */
        Sign sign, otherSign;
        /** What is painted on the lanes before the turn, from left to right as in "left|through|through", or null. */
        String lanes;
        /** Number and name of a motorway exit, or null. */
        String exitNumber, exitName;

        Step() { }

        /** The same turn at another place of another route. */
        Step(Step s, int index, float at) {
            this.index = index;
            this.at = at;
            turn = s.turn;
            exit = s.exit;
            road = s.road;
            ontoToll = s.ontoToll;
            offToll = s.offToll;
            from = s.from;
            onto = s.onto;
            others = s.others;
            streets = s.streets;
            ring = s.ring;
            sign = s.sign;
            otherSign = s.otherSign;
            lanes = s.lanes;
            exitNumber = s.exitNumber;
            exitName = s.exitName;
        }
    }

    /** One road at a turn. */
    static final class Way {
        static final int SMALL = 0, MIDDLE = 1, LARGE = 2, MOTORWAY = 3;
        /** No roads: a railway, and a river or a canal, see Land.nature. */
        static final int RAIL = 4, WATER = 5;
        /** Degrees from the direction of travel, right is positive; only for the others. */
        float angle;
        int lanes = 2, size = SMALL;
        /** How likely that number of lanes is, 0 to 1. */
        float sure = 1;
        /** From one edge to the other, metres. */
        float width = 6;
        /** link: a ramp between two roads. ring: a part of a roundabout. */
        boolean oneway, link, bridge, tunnel, ring;

        /**
         * Kinds of road, how likely each number of lanes is where none is written down, and metres of one lane. Counted on
         * 90,000 km of road in Java: of the roads of that kind whose lanes are known, so many have one, two, three and four.
         */
        private static final String[] KINDS = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential", "living_street", "service", "track", "path"};
        private static final float[][] ONE_WAY = {{0, .50f, .39f, .11f}, {.04f, .66f, .22f, .08f}, {.07f, .60f, .24f, .09f}, {.24f, .58f, .11f, .07f}, {.37f, .58f, .04f, .01f}, {.54f, .41f, .03f, .02f}, {.83f, .17f}, {.96f, .04f}, {.8f, .2f}, {1}, {1}},
                BOTH_WAYS = {{0, .7f, 0, .3f}, {0, .28f, 0, .72f}, {.09f, .75f, .01f, .15f}, {.17f, .79f, 0, .04f}, {.23f, .76f, 0, .01f}, {.53f, .47f}, {.84f, .16f}, {.96f, .04f}, {.85f, .15f}, {1}, {1}},
                RAMP = {{.65f, .29f, .05f, .01f}};
        private static final float[] LANE = {3.6f, 3.5f, 3.5f, 3.3f, 3.1f, 2.8f, 2.6f, 2.3f, 2.4f, 2.2f, 1.8f},
                /** A road without lines, which cars going both ways share. */
                ALONE = {5, 5, 5, 4.8f, 4.6f, 4.2f, 3.8f, 2.8f, 3.2f, 2.6f, 2},
                /** A single lane one way: on a main street there is room to pass, and it has to look like one. */
                SINGLE = {5, 7, 6.8f, 6.4f, 5.4f, 4.2f, 3.6f, 2.8f, 3, 2.6f, 2};

        /** A railway or a river from its tags, or null if nothing of it is to be seen. */
        static Way nature(String tags) {
            Way w = new Way();
            String rail = "", water = "";
            for (String t : tags.split(" ")) {
                if (t.startsWith("railway=")) rail = t.substring(8);
                else if (t.startsWith("waterway=")) water = t.substring(9);
                else if (t.startsWith("bridge=") && !t.endsWith("=no")) w.bridge = true;
                else if (t.startsWith("tunnel=") && !t.endsWith("=no") && (!t.endsWith("passage") && !t.endsWith("covered") || !water.isEmpty())) w.tunnel = true;
                else if (t.equals("service=yard") || t.equals("service=crossover")) return null;
            }
            boolean runs = "rail light_rail narrow_gauge preserved tram monorail subway funicular".contains(rail) && !rail.isEmpty(), flows = water.equals("river") || water.equals("canal");
            if (!runs && !flows || w.tunnel || flows && w.bridge) return null;
            w.size = runs ? RAIL : WATER;
            w.lanes = 1;
            w.width = runs ? 3.8f : water.equals("river") ? 12 : 6;
            return w;
        }

        /** From tags such as "highway=primary lanes=4 oneway=yes". */
        static Way of(String tags) {
            Way w = new Way();
            String kind = "";
            int lanes = 0;
            for (String t : tags.split(" ")) {
                if (t.startsWith("highway=")) kind = t.substring(8);
                else if (t.equals("oneway=yes") || t.equals("oneway=-1")) w.oneway = true;
                else if (t.equals("junction=roundabout")) w.oneway = w.ring = true;
                else if (t.startsWith("bridge=") && !t.endsWith("=no")) w.bridge = true;
                else if (t.startsWith("tunnel=") && !t.endsWith("=no") && !t.endsWith("culvert") && !t.endsWith("passage") && !t.endsWith("covered")) w.tunnel = true;
                else if (t.startsWith("lanes=") && t.length() > 6 && Character.isDigit(t.charAt(6))) lanes = t.charAt(6) - '0';
            }
            boolean link = w.link = kind.endsWith("_link");
            w.size = kind.startsWith("motorway") ? MOTORWAY : kind.startsWith("trunk") || kind.startsWith("primary") ? LARGE : kind.startsWith("secondary") || kind.startsWith("tertiary") ? MIDDLE : SMALL;
            w.oneway |= w.size == MOTORWAY || link;
            int k = 6;
            for (int i = 0; i < KINDS.length; i++) if (kind.startsWith(KINDS[i])) k = i;
            if (lanes > 0) {
                w.lanes = Math.min(lanes, 6);
                w.sure = .96f;
            } else {
                float[] share = link ? RAMP[0] : w.oneway ? ONE_WAY[k] : BOTH_WAYS[k];
                w.sure = 0;
                for (int i = 0; i < share.length; i++) if (share[i] > w.sure) {
                    w.sure = share[i];
                    w.lanes = i + 1;
                }
            }
            w.width = w.lanes == 1 ? !w.oneway ? ALONE[k] : link ? 4.8f : SINGLE[k] : w.lanes * LANE[k] + (w.size == SMALL ? .3f : .9f);
            return w;
        }
    }

    /** A piece of road between two crossings near a turn. */
    static final class Street {
        Way way;
        double[] lat, lon;
        /** Metres one has to drive from the turn to get to its first point. */
        float from;
        /** A driveway, the lane of a car park, a farm track. */
        boolean minor;
        /** No way leads there from the turn: it passes above or below. */
        boolean apart;

        /** Its first or last point as one number. */
        long end(int which) { return key(lat[which == 0 ? 0 : lat.length - 1], lon[which == 0 ? 0 : lon.length - 1]); }
    }

    static final class Sign {
        /** Places, as on the sign from top to bottom. */
        String[] places = {};
        /** Numbers of the roads it leads to. */
        String[] roads = {};
    }

    double[] lat, lon;
    /** Metres, seconds and kWh from the start up to each point. */
    float[] at, time, energy;
    Step[] steps;
    boolean toll;

    int size() { return lat.length; }
    float length() { return at[at.length - 1]; }
    float seconds() { return time[time.length - 1]; }

    /** A place as one number: the road data gives the same crossing always with the same digits. */
    static long key(double lat, double lon) { return Math.round((lat + 90) * 1e6) << 32 | Math.round((lon + 180) * 1e6); }

    /** Metres between two places, exact enough for a city and for a country. */
    static double distance(double lat1, double lon1, double lat2, double lon2) {
        double x = Math.toRadians(lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2)), y = Math.toRadians(lat2 - lat1);
        return Math.sqrt(x * x + y * y) * 6_371_000;
    }

    /** Metres from a place to the line between two others. */
    static double aside(double lat, double lon, double lat1, double lon1, double lat2, double lon2) {
        double perLat = 111_195, perLon = perLat * Math.cos(Math.toRadians(lat));
        double ax = (lon1 - lon) * perLon, ay = (lat1 - lat) * perLat, dx = (lon2 - lon1) * perLon, dy = (lat2 - lat1) * perLat, length = dx * dx + dy * dy;
        double k = length == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / length));
        return Math.hypot(ax + dx * k, ay + dy * k);
    }

    /** Compass direction from one place to another, 0 to 360. */
    static float bearing(double lat1, double lon1, double lat2, double lon2) {
        double x = Math.toRadians(lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2)), y = Math.toRadians(lat2 - lat1);
        return (float) ((Math.toDegrees(Math.atan2(x, y)) + 360) % 360);
    }

    /** This way, and from its end on the rest of another one, which has to start at that point. */
    Route join(Route rest, int from) {
        int n = size(), more = rest.size() - from - 1;
        Route r = new Route();
        r.lat = Arrays.copyOf(lat, n + more);
        r.lon = Arrays.copyOf(lon, n + more);
        System.arraycopy(rest.lat, from + 1, r.lat, n, more);
        System.arraycopy(rest.lon, from + 1, r.lon, n, more);
        r.at = join(at, rest.at, from);
        r.time = join(time, rest.time, from);
        r.energy = join(energy, rest.energy, from);
        r.toll = toll || rest.toll;
        List<Step> all = new ArrayList<>(Arrays.asList(steps).subList(0, steps.length - 1));
        for (Step s : rest.steps) {
            if (s.index <= from) continue;
            int index = s.index - from - 1 + n;
            all.add(new Step(s, index, r.at[index]));
        }
        r.steps = all.toArray(new Step[0]);
        return r;
    }

    private static float[] join(float[] a, float[] rest, int from) {
        float[] r = Arrays.copyOf(a, a.length + rest.length - from - 1);
        float shift = a[a.length - 1] - rest[from];
        for (int i = from + 1; i < rest.length; i++) r[a.length + i - from - 1] = rest[i] + shift;
        return r;
    }

    /** The circle through the points from i to k and one between them, as latitude, longitude and metres; null if they are too much in line. */
    double[] circle(int i, int k) {
        int m = (i + k) / 2;
        if (m == i || m == k) return null;
        double perLat = 111_195, perLon = perLat * Math.cos(Math.toRadians(lat[i]));
        double bx = (lon[m] - lon[i]) * perLon, by = (lat[m] - lat[i]) * perLat, cx = (lon[k] - lon[i]) * perLon, cy = (lat[k] - lat[i]) * perLat;
        double d = 2 * (bx * cy - by * cx), b = bx * bx + by * by, c = cx * cx + cy * cy;
        if (Math.abs(d) < 8) return null;
        double x = (cy * b - by * c) / d, y = (bx * c - cx * b) / d, radius = Math.hypot(x, y);
        return radius < 5 || radius > 120 ? null : new double[]{lat[i] + y / perLat, lon[i] + x / perLon, radius};
    }

    /** One of the running totals, at a distance that may lie between two points. */
    float upTo(float[] total, float metres) {
        int i = before(metres);
        if (i >= at.length - 1) return total[total.length - 1];
        float part = at[i + 1] - at[i];
        return Mat.lerp(total[i], total[i + 1], part <= 0 ? 0 : Mat.clamp((metres - at[i]) / part, 0, 1));
    }

    /** The last point at or before a distance. */
    int before(float metres) {
        int lo = 0, hi = at.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (at[mid] <= metres) lo = mid; else hi = mid - 1;
        }
        return lo;
    }
}
