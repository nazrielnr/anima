package id.anima;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds out on which road the car drives and what that road looks like ahead, and how sure that is. GPS is off by some
 * metres and the map by some more, so every street nearby has a probability, which each new position changes. What is
 * not likely enough stays as it is on a plain road. Runs on its own thread. No Android classes.
 */
final class Lanes {
    /** What the road looks like from behind the car to far ahead, every Lay.STEP metres. */
    static final class Plan {
        static final float FROM = -20;
        static final int MOST = 66;
        final float[] v = new float[MOST * Lay.F];
        final int n = MOST;
        /** How likely the car is on this road. */
        float sure;
        /** Metres to the right of its usual lane at which the car drives, because its route leaves the road there; and how far ahead that ends. */
        float aside, until = 9999;
        Route.Way way;
        Lay.Board board;
        float boardAt;
        /** The kind of road it stands over, as in Route.Way. */
        int boardRoad;
        final List<Lay.Thing> things = new ArrayList<>();
        /** The other streets nearby. */
        final List<Lay.Strip> strips = new ArrayList<>();
        /** Metres to the east and north from where GPS has the car to the line of this road. */
        float east, north;
        /** On which street, for the tests. */
        long from, to;
    }

    /** Below this nothing is shown, and what has been shown stays down to the second. A sign tells more, so it has to be surer. */
    static final float SHOW = .6f, KEEP = .45f, SIGN = .75f;
    /**
     * Metres. How far ahead an exit is looked for at least, and after how many the streets are read anew. Where the country puts up
     * the first sign farther before an exit, one looks so much farther: see far.
     */
    private static final float NEAR = 1000, AGAIN = 240;
    /** How far that is for the streets that have been read. The streets are read to far + 480 around, the way is followed for far + 240. */
    private float far = NEAR;
    /** The kind of road the car is on, as in Route.Way. */
    private int road;
    /** Metres to the other half of a road at most, and to a ramp. */
    private static final float APART = 14, RAMP = 23, GAP = 4.5f;

    /** One way along a street: back if against the order of its points. */
    private static final class Guess {
        Piece on;
        boolean back;
        /** Metres from its beginning, in the direction of travel. */
        float at;
        /** The nearest place on it. */
        float x, y;
        double p;
        long id() { return on.a * 31 + on.b * 17 + (back ? 1 : 0); }
    }

    private final Land land;
    private double lat = Double.NaN, lon, perLon;
    private static final double PER_LAT = 111_195;
    private List<Piece> pieces = new ArrayList<>();
    private Map<Long, List<Piece>> ends = new HashMap<>();
    private List<Guess> guesses = new ArrayList<>();
    private boolean shown;
    private final Map<Long, List<String[]>> signAt = new HashMap<>();
    /** Milliseconds that the last reading of the map took. */
    long took;

    /** Traffic keeps to the right here: all of this is then worked out in the mirror, see Twin. */
    private final boolean right;

    Lanes(Land land) { this(land, false); }
    Lanes(Land land, boolean right) {
        this.land = land;
        this.right = right;
    }

    /** Of which part of the country the signs are known now. */
    private java.util.Set<Long> cells = new java.util.HashSet<>();

    /** Reads what the packs say about the land around a place, if that has not been read yet. */
    void know(java.io.File packs, double lat, double lon) {
        java.util.Set<Long> need = Atlas.cells(lat, lon, .05);
        if (cells.containsAll(need)) return;
        cells = Atlas.cells(lat, lon, .3);
        signAt.clear();
        next.clear();
        postAt.clear();
        gateAt.clear();
        Atlas.read(packs, Atlas.SIGNS, cells, this::sign);
        Atlas.read(packs, Atlas.TOLLS, cells, this::toll);
    }

    private void sign(String line) {
        if (line.startsWith("L")) return;
        String[] f = line.split("\t", -1);
        if (right) {
            Twin.number(f, 2);
            if (f[0].equals("S")) Twin.number(f, 4);
        }
        signAt.computeIfAbsent(Route.key(Integer.parseInt(f[1]) / 1e6, Integer.parseInt(f[2]) / 1e6), k -> new ArrayList<>()).add(f);
    }

    private void toll(String line) {
        String[] f = line.split("\t", -1);
        if (right) {
            Twin.number(f, 2);
            if (f[0].equals("K")) f[4] = String.valueOf(Math.round(Twin.heading(Float.parseFloat(f[4]))));
        }
        double lat = Integer.parseInt(f[1]) / 1e6, lon = Integer.parseInt(f[2]) / 1e6;
        if (f[0].equals("G")) gateAt.computeIfAbsent(cell(lat, lon, 0, 0), k -> new ArrayList<>()).add(f);
        else if (f[0].equals("N")) next.put(Route.key(lat, lon), f[3].split(";"));
        else postAt.computeIfAbsent(cell(lat, lon, 0, 0), k -> new ArrayList<>()).add(f);
    }

    /** The route that was given last, and its mirror picture. */
    private Route seen, twin;

    private static final double CELL = .01;
    private static long cell(double lat, double lon, int y, int x) { return (Math.round(lat / CELL) + y) * 100_000 + Math.round(lon / CELL) + x; }

    /** What comes behind an exit, and the kilometre posts in cells of about a kilometre. */
    private final Map<Long, String[]> next = new HashMap<>();
    private final Map<Long, List<String[]>> postAt = new HashMap<>(), gateAt = new HashMap<>();
    /** Near the car: the posts, and where ramps leave or join a toll road, in metres from the middle. */
    private final List<String[]> posts = new ArrayList<>(), gates = new ArrayList<>();
    private final List<float[]> parts = new ArrayList<>();
    /** Metres from there within which a toll road has street lamps. */
    private static final float LAMPS = 230;

    private float x(double lon) { return (float) ((lon - this.lon) * perLon); }
    private float y(double lat) { return (float) ((lat - this.lat) * PER_LAT); }

    private void read(double lat, double lon) {
        long t = System.nanoTime();
        List<Route.Street> all = land.around(lat, right ? -lon : lon, far + 480);
        // Far away only the roads count on which such an exit can lie: the others would only cost time.
        double at = right ? -lon : lon;
        if (far > NEAR) all.removeIf(s -> s.way.size < road && !s.way.link && !within(s, lat, at, NEAR + 480));
        if (right) {
            Twin.turn(all);
            Twin.turn(land.nature);
        }
        this.lat = lat;
        this.lon = lon;
        perLon = PER_LAT * Math.cos(Math.toRadians(lat));
        pieces = new ArrayList<>();
        ends = new HashMap<>();
        Map<Long, Piece> known = new HashMap<>();
        for (Route.Street s : all) {
            Piece p = piece(s);
            pieces.add(p);
            known.put(p.a * 31 + p.b, p);
            ends.computeIfAbsent(p.a, k -> new ArrayList<>()).add(p);
            if (p.b != p.a) ends.computeIfAbsent(p.b, k -> new ArrayList<>()).add(p);
        }
        nature = new ArrayList<>();
        natureEnds = new HashMap<>();
        for (Route.Street s : land.nature) {
            Piece p = piece(s);
            // Where a railway crosses a road both have the same point on the map, even one above the other: here it is another one.
            p.a = ~p.a;
            p.b = ~p.b;
            nature.add(p);
            for (long node : new long[]{p.a, p.b}) natureEnds.computeIfAbsent(node, k -> new ArrayList<>()).add(p);
        }
        // Railways lead over roads and roads over railways; a river stays where it is.
        List<Piece> high = new ArrayList<>(pieces);
        Map<Long, List<Piece>> meet = new HashMap<>();
        for (Piece p : nature) if (p.way.size == Route.Way.RAIL) high.add(p);
        for (Piece p : high) {
            meet.computeIfAbsent(p.a, k -> new ArrayList<>()).add(p);
            if (p.b != p.a) meet.computeIfAbsent(p.b, k -> new ArrayList<>()).add(p);
        }
        Levels.solve(high, meet);
        wide(high);
        parts.clear();
        for (Piece p : pieces) if (p.way.link) for (long node : new long[]{p.a, p.b}) for (Piece q : ends.get(node)) if (q.way.size == Route.Way.MOTORWAY && !q.way.link) {
            int i = node == p.a ? 0 : p.x.length - 1;
            parts.add(new float[]{p.x[i], p.y[i]});
            break;
        }
        posts.clear();
        gates.clear();
        for (int i = -1; i < 2; i++) for (int k = -1; k < 2; k++) {
            posts.addAll(postAt.getOrDefault(cell(lat, lon, i, k), java.util.Collections.emptyList()));
            gates.addAll(gateAt.getOrDefault(cell(lat, lon, i, k), java.util.Collections.emptyList()));
        }
        for (Guess g : guesses) g.on = known.get(g.on.a * 31 + g.on.b);
        guesses.removeIf(g -> g.on == null);
        for (Fork f : recent) {
            f.other = known.get(f.other.a * 31 + f.other.b);
            f.own = known.get(f.own.a * 31 + f.own.b);
        }
        recent.removeIf(f -> f.other == null || f.own == null);
        took = (System.nanoTime() - t) / 1_000_000;
    }

    /** The railways and rivers around, and which of them meet where; they are only seen, nobody drives there. */
    private List<Piece> nature = new ArrayList<>();
    private Map<Long, List<Piece>> natureEnds = new HashMap<>();

    private Piece piece(Route.Street s) {
        Piece p = new Piece();
        p.of = s;
        p.way = s.way;
        p.x = new float[s.lat.length];
        p.y = new float[p.x.length];
        for (int i = 0; i < p.x.length; i++) {
            p.x[i] = x(s.lon[i]);
            p.y[i] = y(s.lat[i]);
            if (i > 0) p.length += (float) Math.hypot(p.x[i] - p.x[i - 1], p.y[i] - p.y[i - 1]);
            p.x0 = Math.min(p.x0, p.x[i]);
            p.x1 = Math.max(p.x1, p.x[i]);
            p.y0 = Math.min(p.y0, p.y[i]);
            p.y1 = Math.max(p.y1, p.y[i]);
        }
        p.a = s.end(0);
        p.b = s.end(1);
        return p;
    }

    /** Where two lines cross: how far along the first one, 0 to 1, and the sine of the angle between them; or null. */
    static float[] hit(float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy) {
        float ux = bx - ax, uy = by - ay, vx = dx - cx, vy = dy - cy, n = ux * vy - uy * vx;
        if (Math.abs(n) < 1e-4f) return null;
        float t = ((cx - ax) * vy - (cy - ay) * vx) / n, s = ((cx - ax) * uy - (cy - ay) * ux) / n;
        return t < 0 || t >= 1 || s < 0 || s >= 1 ? null : new float[]{t, (float) (Math.abs(n) / Math.hypot(ux, uy) / Math.hypot(vx, vy))};
    }

    /** The map does not say how wide a river is, but how long the bridges over it are. */
    private void wide(List<Piece> over) {
        Map<Piece, Float> known = new java.util.IdentityHashMap<>();
        for (Piece w : nature) if (w.way.size == Route.Way.WATER) for (Piece b : over) {
            if (!b.way.bridge || b.length > 160 || b.x0 > w.x1 || w.x0 > b.x1 || b.y0 > w.y1 || w.y0 > b.y1) continue;
            for (int i = 1; i < b.x.length; i++) for (int k = 1; k < w.x.length; k++) {
                float[] h = hit(b.x[i - 1], b.y[i - 1], b.x[i], b.y[i], w.x[k - 1], w.y[k - 1], w.x[k], w.y[k]);
                if (h != null) known.merge(w, Mat.clamp(b.length * h[1] * .8f, 4, 44), Math::min);
            }
        }
        // The next piece of the same river is as wide.
        for (int turn = 0; turn < 4; turn++) for (Piece w : nature) if (w.way.size == Route.Way.WATER && !known.containsKey(w)) for (long node : new long[]{w.a, w.b}) for (Piece q : natureEnds.get(node)) {
            if (q != w && known.containsKey(q) && q.way.width == w.way.width) known.putIfAbsent(w, known.get(q));
        }
        for (Map.Entry<Piece, Float> e : known.entrySet()) e.getKey().way.width = e.getValue();
    }

    /** Where the way leads over a river there is a bridge, also if the map has none, and before a railway there are its signs. */
    private void crossings(Plan p, float sure) {
        final int F = Lay.F;
        for (int i = 1; i < line.size() && line.get(i)[2] < 330; i++) {
            float[] a = line.get(i - 1), b = line.get(i);
            Piece on = along.get(i);
            if (b[2] < Plan.FROM || sure * likely.get(i) < .5f || on == null) continue;
            for (Piece c : nature) {
                if (c.x0 > Math.max(a[0], b[0]) || c.x1 < Math.min(a[0], b[0]) || c.y0 > Math.max(a[1], b[1]) || c.y1 < Math.min(a[1], b[1])) continue;
                for (int k = 1; k < c.x.length; k++) {
                    float[] h = hit(a[0], a[1], b[0], b[1], c.x[k - 1], c.y[k - 1], c.x[k], c.y[k]);
                    if (h == null) continue;
                    float s = Mat.lerp(a[2], b[2], h[0]), high = height(s);
                    if (c.way.size == Route.Way.WATER) {
                        if (Math.abs(high) > 1.5f || h[1] < .3f || on.way.tunnel) continue;
                        float half = c.way.width / 2 / h[1] + 1.5f;
                        for (int r = 0; r < p.n; r++) {
                            float d = Math.abs(Plan.FROM + r * Lay.STEP - s);
                            if (d < half + 2.5f) p.v[r * F + Lay.WALL] = .9f;
                            // A low bridge: the land goes down to the water only a little.
                            if (d < 70 && p.v[r * F + Lay.HIGH] < 1 && p.v[r * F + Lay.SINK] > 1.2f) p.v[r * F + Lay.SINK] = 1.2f;
                        }
                    } else if (c.lift == 0 && on.lift == 0 && Math.abs(high) < 1 && h[1] > .3f && on.way.size < Route.Way.MOTORWAY) {
                        float at = s - 1.9f / h[1] - 3.5f;
                        boolean second = false; // the other track of the same railway
                        for (Lay.Thing o : p.things) second |= o.kind == Lay.Thing.RAILS && Math.abs(o.at - at) < 40;
                        if (second || at < 0 || sure * likely.get(i) < SIGN) continue;
                        boolean gate = on.way.size > Route.Way.SMALL;
                        String id = Long.toString(c.a + c.b);
                        thing(p, Lay.Thing.RAILS, gate ? 1 : 0, id, at);
                        float before = at - (on.way.size >= Route.Way.LARGE ? 70 : 45);
                        boolean free = before > 0;
                        for (Lay.Thing o : p.things) free &= Math.abs(o.at - before) > 12;
                        if (free) thing(p, Lay.Thing.WARN, gate ? Lay.Thing.TRAINS : Lay.Thing.TRAIN, id, before);
                    }
                }
            }
        }
    }

    /** Nothing is known any more, for example because the car has been parked. */
    void forget() {
        guesses.clear();
        recent.clear();
        leftAt = 0;
        shown = false;
        drawn.clear();
    }

    /** The streets of the last plan. They stay while the car is less sure for a moment, as before a fork: otherwise all of them would go and come back. */
    private final Set<Long> drawn = new HashSet<>();
    private static final float NEW = .5f, STAYS = .2f;

    /**
     * A new position. heading: compass direction, or below 0 if unknown; accuracy in metres, 0 if unknown. r: the route the car
     * is on, and how much of it lies behind, or null. Returns what the road looks like, or null if that is not sure enough.
     */
    Plan update(double atLat, double atLon, float heading, float kmh, float accuracy, Route r, float done) {
        if (!land.knows(atLat, atLon)) {
            forget();
            return null;
        }
        if (right) {
            atLon = -atLon;
            heading = Twin.heading(heading);
            if (r != null && r != seen) twin = Twin.of(seen = r);
            if (r != null) r = twin;
        }
        float wanted = Math.max(NEAR, Country.now.farthest(road));
        if (Double.isNaN(lat) || Route.distance(lat, lon, atLat, atLon) > AGAIN || wanted > far) {
            far = wanted;
            read(atLat, atLon);
        }
        Set<Long> way = way(r, done);
        locate(x(atLon), y(atLat), heading, kmh, accuracy, way);
        Guess best = null;
        for (Guess g : guesses) if (best == null || g.p > best.p) best = g;
        if (best == null) {
            shown = false;
            return null;
        }
        road = Math.max(Route.Way.SMALL, Math.min(Route.Way.MOTORWAY, best.on.way.size));
        // All that look alike count together: it does not matter on which of two equal pieces the car is.
        float sure = 0;
        for (Guess g : guesses) if (alike(g.on, best.on)) sure += g.p;
        shown = sure >= (shown ? KEEP : SHOW);
        Plan p = shown ? plan(best, sure, way, r != null) : null;
        if (p != null) {
            p.east = (best.x - x(atLon)) * (right ? -1 : 1);
            p.north = best.y - y(atLat);
        }
        return p;
    }

    private static boolean alike(Piece a, Piece b) { return a == b || a.way.size == b.way.size && a.way.lanes == b.way.lanes && a.way.oneway == b.way.oneway && a.way.bridge == b.way.bridge && Math.abs(a.way.width - b.way.width) < .5f; }

    /** The pieces of the route near the car, both ends as one number. */
    private Set<Long> way(Route r, float done) {
        Set<Long> all = new HashSet<>();
        if (r != null) for (int i = r.before(Math.max(0, done - 80)); i < r.size() - 1 && r.at[i] < done + far - 100; i++) all.add(pair(Route.key(r.lat[i], r.lon[i]), Route.key(r.lat[i + 1], r.lon[i + 1])));
        return all;
    }

    private static long pair(long a, long b) { return a * 1_000_003 + b; }

    /** Whether the route takes this street in that direction. */
    private static boolean on(Set<Long> way, Piece p, boolean back) {
        if (way.isEmpty()) return false;
        int n = p.x.length;
        for (int i = 1; i < n; i++) {
            long a = Route.key(p.of.lat[i - 1], p.of.lon[i - 1]), b = Route.key(p.of.lat[i], p.of.lon[i]);
            if (way.contains(back ? pair(b, a) : pair(a, b))) return true;
        }
        return false;
    }

    private static boolean within(Route.Street s, double lat, double lon, float metres) {
        for (int i = 0; i < s.lat.length; i++) if (Route.distance(lat, lon, s.lat[i], s.lon[i]) < metres) return true;
        return false;
    }

    // ---- on which road

    private void locate(float x, float y, float heading, float kmh, float accuracy, Set<Long> way) {
        float off = Mat.clamp(accuracy, 5, 25), reach = 28 + off;
        boolean knows = heading >= 0 && kmh > 7;
        List<Guess> next = new ArrayList<>();
        double sum = 0;
        for (Piece p : pieces) {
            float near = reach, at = 0, gone = 0, turned = 0, onX = 0, onY = 0;
            for (int i = 1; i < p.x.length; i++) {
                float dx = p.x[i] - p.x[i - 1], dy = p.y[i] - p.y[i - 1], l = (float) Math.hypot(dx, dy);
                if (l < .01f) continue;
                float t = Mat.clamp(((x - p.x[i - 1]) * dx + (y - p.y[i - 1]) * dy) / (l * l), 0, 1), d = (float) Math.hypot(p.x[i - 1] + dx * t - x, p.y[i - 1] + dy * t - y);
                if (d < near) {
                    near = d;
                    at = gone + t * l;
                    onX = p.x[i - 1] + dx * t;
                    onY = p.y[i - 1] + dy * t;
                    turned = (float) Math.toDegrees(Math.atan2(dx, dy));
                }
                gone += l;
            }
            if (near >= reach) continue;
            for (int k = 0; k < 2; k++) {
                boolean back = k == 1;
                float turn = knows ? Math.abs(Guide.turnBetween(back ? turned + 180 : turned, heading)) : 0;
                // The line runs in the middle of the road, the car beside it: within the road every place is as good.
                float aside = Math.max(0, near - p.way.width / 3) / off, wrong = turn / 22;
                double e = Math.exp(-.5 * aside * aside - .5 * wrong * wrong) + 1e-6;
                if (back && p.way.oneway) e *= .02;
                if (p.of.minor) e *= .35;
                float fast = kmh - (p.way.size == Route.Way.SMALL ? 45 : p.way.size == Route.Way.MIDDLE ? 70 : p.way.size == Route.Way.LARGE ? 95 : 140);
                if (fast > 0) e *= Math.exp(-.5 * (fast / 18) * (fast / 18));
                if (p.way.size == Route.Way.MOTORWAY && !p.way.link && kmh > 1 && kmh < 25) e *= .6;
                if (on(way, p, back)) e *= 5;
                Guess g = new Guess();
                g.on = p;
                g.back = back;
                g.at = back ? p.length - at : at;
                g.x = onX;
                g.y = onY;
                // From where the car was: the same street or the next one, seldom any other.
                double from = 0;
                for (Guess o : guesses) from += o.p * (o.on == p ? o.back == back ? 1 : .03 : leads(o, p, back) ? .9 : .02);
                g.p = e * (guesses.isEmpty() ? 1 : from);
                sum += g.p;
                next.add(g);
            }
        }
        // It may also be on none of them: a car park, a road that nobody has drawn yet.
        sum += .012;
        double all = sum;
        for (Guess g : next) g.p /= all;
        next.removeIf(g -> g.p < .001);
        guesses = next;
    }

    /** Whether a street begins where another one ends, or one more lies between them. */
    private boolean leads(Guess from, Piece to, boolean back) {
        long end = from.back ? from.on.a : from.on.b, begin = back ? to.b : to.a;
        if (end == begin) return true;
        List<Piece> here = ends.get(end);
        if (here != null) for (Piece q : here) if (q.length < 45 && (q.a == end && q.b == begin || q.b == end && q.a == begin && !q.way.oneway)) return true;
        return false;
    }

    // ---- what it looks like

    /** The way ahead as points, metres from the car at each, on which street each piece is and how likely the car gets there. */
    private final List<float[]> line = new ArrayList<>();
    private final List<Piece> along = new ArrayList<>();
    /** Metres of each point from the beginning of its street, and whether that is driven against the order of its points. */
    private final List<Float> from = new ArrayList<>();
    private final List<Boolean> against = new ArrayList<>();
    private final List<Float> likely = new ArrayList<>();

    /** A place where the road divides or another one joins: metres from the car, and the street that is not taken. */
    private static final class Fork {
        float at;
        Piece other, own;
        /** The other one leads away from there, not towards it. */
        boolean away, back;
        long node;
        /** See side; worked out once. */
        float side = Float.NaN;
    }

    /** Forks right before the car or passed a moment ago: the ramp still runs beside the road there. */
    private final List<Fork> recent = new ArrayList<>();
    /** Metres behind a fork within which the ramp is shown. */
    private static final float BESIDE = 150;

    private static float[] point(Piece p, boolean back, int i) {
        int k = back ? p.x.length - 1 - i : i;
        return new float[]{p.x[k], p.y[k]};
    }

    /** The direction in which one enters a street, over its first metres. */
    private static float[] sets(Piece p, boolean back) {
        float[] a = point(p, back, 0), b = a;
        float d = 0;
        for (int i = 1; i < p.x.length && d < 14; i++) {
            b = point(p, back, i);
            d = (float) Math.hypot(b[0] - a[0], b[1] - a[1]);
        }
        d = Math.max(d, .01f);
        return new float[]{(b[0] - a[0]) / d, (b[1] - a[1]) / d};
    }

    private Plan plan(Guess g, float sure, Set<Long> way, boolean guided) {
        line.clear();
        along.clear();
        from.clear();
        against.clear();
        likely.clear();
        List<Fork> forks = new ArrayList<>();
        // Behind the car.
        float need = 30 - g.at, gone = 0;
        List<float[]> behind = new ArrayList<>();
        Piece before = need > 0 ? straight(g.on, g.back, true) : null;
        if (before != null) {
            boolean back = before.a == (g.back ? g.on.b : g.on.a) && before.b != before.a;
            for (int i = 0; i < before.x.length; i++) behind.add(point(before, back, i));
            behind.remove(behind.size() - 1);
        }
        float gone0 = 0;
        for (int i = 0; i < behind.size(); i++) {
            if (i > 0) gone0 += (float) Math.hypot(behind.get(i)[0] - behind.get(i - 1)[0], behind.get(i)[1] - behind.get(i - 1)[1]);
            add(behind.get(i), before, 1, gone0, before.a == (g.back ? g.on.b : g.on.a) && before.b != before.a);
        }
        Piece on = g.on;
        boolean back = g.back;
        float q = 1, all = -g.at;
        int zero = line.size();
        for (int k = 0; k < 400 && all < far + 240; k++) {
            float gone1 = 0;
            for (int i = 0; i < on.x.length; i++) {
                float[] p = point(on, back, i);
                if (i > 0) gone1 += (float) Math.hypot(p[0] - point(on, back, i - 1)[0], p[1] - point(on, back, i - 1)[1]);
                if (i > 0 || k == 0) add(p, on, q, gone1, back);
            }
            all += on.length;
            long node = back ? on.a : on.b;
            List<Piece> here = ends.get(node);
            float[] in = sets(on, !back);
            Piece best = null;
            boolean bestBack = false;
            double sum = 0, most = 0;
            boolean routed = false;
            for (Piece p : here) for (int e = 0; e < 2; e++) {
                boolean b = e == 1;
                if ((b ? p.b : p.a) != node || p == on || b && p.way.oneway) continue;
                float[] d = sets(p, b);
                double turn = Math.toDegrees(Math.acos(Mat.clamp(-(in[0] * d[0] + in[1] * d[1]), -1, 1))), w = Math.exp(-.5 * turn / 24 * turn / 24);
                w *= p.way.size == on.way.size ? 1 : p.way.size > on.way.size ? .6 : .3;
                if (p.way.link && !on.way.link) w *= .3;
                if (p.of.minor) w *= .1;
                boolean r = on(way, p, b);
                if (r) w = 50;
                sum += w;
                if (w > most) {
                    most = w;
                    best = p;
                    bestBack = b;
                    routed = r;
                }
            }
            if (best == null || most < .02) break;
            q *= routed ? 1 : (float) (most / (sum + .02));
            for (Piece p : here) if (p != on && p != best && (p.way.link || p.main() || on.way.size == p.way.size)) for (int e = 0; e < 2; e++) {
                // Away from here, or towards here from the side.
                boolean b = e == 1, away = (b ? p.b : p.a) == node;
                if ((b ? p.a : p.b) != node && !away || p.way.oneway && b) continue;
                float[] d = sets(p, away ? b : !b), o = away ? new float[]{-in[0], -in[1]} : in;
                if (d[0] * o[0] + d[1] * o[1] < .72f || !p.way.oneway) continue;
                Fork f = new Fork();
                f.at = all;
                f.other = p;
                f.own = best;
                f.away = away;
                f.back = b;
                f.node = node;
                forks.add(f);
            }
            on = best;
            back = bestBack;
        }
        // Metres at each point, 0 at the car.
        float length = 0;
        for (int i = 0; i < line.size(); i++) {
            if (i > 0) length += (float) Math.hypot(line.get(i)[0] - line.get(i - 1)[0], line.get(i)[1] - line.get(i - 1)[1]);
            line.get(i)[2] = length;
            if (i == zero) gone = length + g.at;
        }
        for (float[] p : line) p[2] -= gone;
        passed(forks, g);
        return look(sure, forks, way, guided, g);
    }

    /** Adds the forks that the car has just passed, and remembers those it is about to. */
    private void passed(List<Fork> forks, Guess g) {
        float[] here = new float[2], on = new float[2];
        place(0, here);
        place(10, on);
        for (Fork r : recent) {
            boolean known = false;
            for (Fork f : forks) known |= f.away && f.node == r.node;
            float[] at = point(r.other, r.back, 0);
            float dx = at[0] - here[0], dy = at[1] - here[1], d = (float) Math.hypot(dx, dy);
            if (known || d > BESIDE + 10 || dx * (on[0] - here[0]) + dy * (on[1] - here[1]) > 0) continue;
            List<Piece> side = chain(r.other, r.back, true);
            if (side.contains(g.on)) { // the car is on what seemed to be the other one
                Piece was = r.other;
                r.other = r.own;
                r.own = was;
                r.back = r.other.a != r.node;
                r.side = -r.side;
                if (!r.other.way.oneway) continue;
            }
            r.at = -d;
            forks.add(r);
        }
        recent.clear();
        for (Fork f : forks) if (f.away && f.at < 90) {
            side(f);
            recent.add(f);
        }
    }

    /** Metres above the land that the way lies there. */
    private float height(float s) {
        int i = 0;
        while (i < line.size() - 2 && line.get(i + 1)[2] < s) i++;
        Piece p = along.get(i + 1);
        float t = from.get(i + 1) - (line.get(i + 1)[2] - s);
        return p.even(against.get(i + 1) ? p.length - t : t);
    }

    private void add(float[] p, Piece on, float q, float gone, boolean back) {
        from.add(gone);
        against.add(back);
        line.add(new float[]{p[0], p[1], 0});
        along.add(on);
        likely.add(q);
    }

    /** The street from which one comes straight into another, or into which it goes on; null if there is none. back: against the order of its points. */
    private Piece straight(Piece p, boolean back, boolean before) {
        long node = before == back ? p.b : p.a;
        float[] d = sets(p, before == back); // from there along it
        Piece best = null;
        float most = .8f;
        List<Piece> here = (p.way.size >= Route.Way.RAIL ? natureEnds : ends).get(node);
        if (here != null) for (Piece q : here) {
            if (q == p || q.a == q.b || q.way.oneway && node != (before ? q.b : q.a)) continue;
            float[] e = sets(q, q.a != node);
            float s = -(d[0] * e[0] + d[1] * e[1]) * (q.way.size == p.way.size ? 1 : .9f);
            if (s > most) {
                most = s;
                best = q;
            }
        }
        return best;
    }

    /** Fills in x, y and the direction (east, north) of the way at a distance; returns the point before it. */
    private int place(float s, float[] out) {
        int i = 0;
        while (i < line.size() - 2 && line.get(i + 1)[2] < s) i++;
        float[] a = line.get(i), b = line.get(i + 1);
        float d = b[2] - a[2], t = d <= 0 ? 0 : Mat.clamp((s - a[2]) / d, 0, 1);
        out[0] = Mat.lerp(a[0], b[0], t);
        out[1] = Mat.lerp(a[1], b[1], t);
        return i;
    }

    /** Metres to the right of the way at which a street passes a place on it, or not a number; dir: along the way (1) or against it. */
    private static float aside(Piece p, float x, float y, float hx, float hy, int dir, float least) {
        float best = Float.NaN;
        for (int i = 1; i < p.x.length; i++) {
            float ax = p.x[i - 1] - x, ay = p.y[i - 1] - y, bx = p.x[i] - x, by = p.y[i] - y, ua = ax * hx + ay * hy, ub = bx * hx + by * hy;
            if (ua > 0 == ub > 0) continue;
            float d = ub - ua, l = (float) Math.hypot(bx - ax, by - ay);
            if (d * dir < .8f * l) continue;
            float t = -ua / d, off = Mat.lerp(ax * hy - ay * hx, bx * hy - by * hx, t);
            if (off < least) continue;
            if (Float.isNaN(best) || Math.abs(off) < Math.abs(best)) best = off;
        }
        return best;
    }

    /** A one way street and what follows on it, or leads to it. */
    private List<Piece> chain(Piece from, boolean back, boolean away) {
        List<Piece> c = new ArrayList<>();
        c.add(from);
        float l = from.length;
        for (Piece last = from; l < BESIDE + 20 && c.size() < 5; back = false) {
            last = straight(last, back, !away);
            if (last == null || c.contains(last) || !last.way.oneway) break;
            c.add(last);
            l += last.length;
        }
        return c;
    }

    private Plan look(float sure, List<Fork> forks, Set<Long> way, boolean guided, Guess g) {
        Plan p = new Plan();
        p.sure = sure;
        p.way = g.on.way;
        p.from = g.back ? g.on.b : g.on.a;
        p.to = g.back ? g.on.a : g.on.b;
        final int n = p.n, F = Lay.F;
        float[] at = new float[2], a = new float[2], b = new float[2];
        float end = line.get(line.size() - 1)[2], start = line.get(0)[2];

        // The fork that the route takes, for which the car has to be in the outermost lane.
        Fork takes = null;
        for (Fork f : forks) if (f.away && f.at > 0 && f.own.way.link && !f.other.way.link && guided && on(way, f.own, false) && (takes == null || f.at < takes.at)) takes = f;
        int leaves = takes == null || takes.at > READY ? 0 : side(takes) > 0 ? -1 : 1; // what is not taken lies at the right
        float until = takes == null ? 9999 : takes.at, slow = takes == null ? 0 : slows(takes);
        if (leaves != 0) {
            leftAt = takes.node;
            leftTo = leaves;
        } else for (Fork f : forks) if (f.away && f.node == leftAt && f.at <= 0 && f.at > -70 && !f.own.way.link) leaves = leftTo; // it did not leave after all: still in that lane, for a moment

        Map<Fork, List<Piece>> chain = new HashMap<>();
        for (Fork f : forks) chain.put(f, chain(f.other, f.back, f.away));

        bends();
        boolean lost = false;
        middles = new float[n];
        used.clear();
        for (int i = 0; i < n; i++) {
            int o = i * F;
            float s = Plan.FROM + i * Lay.STEP;
            Lay.plain(p.v, o);
            if (i > 0) middles[i] = middles[i - 1];
            int k = place(Mat.clamp(s, start, end), at);
            Piece on = along.get(Math.min(k + 1, along.size() - 1));
            float q = sure * likely.get(Math.min(k + 1, likely.size() - 1));
            if (s > end || q < KEEP) lost = true;
            if (lost && i > 0) { // nobody knows how it goes on: as it is here, and straight
                System.arraycopy(p.v, o - F, p.v, o, F);
                p.v[o + Lay.TRUST] = 0;
                p.v[o + Lay.LV] = p.v[o + Lay.RV] = 1;
                for (int f = Lay.LP; f <= Lay.LQ; f++) p.v[o + f] = p.v[o + Lay.L];
                for (int f = Lay.RP; f <= Lay.RQ; f++) p.v[o + f] = p.v[o + Lay.R];
                continue;
            }
            // Its direction over some metres: the corners of the map are not those of the road.
            place(Mat.clamp(s - 7, start, end), a);
            place(Mat.clamp(s + 7, start, end), b);
            float hx = b[0] - a[0], hy = b[1] - a[1], h = Math.max(.01f, (float) Math.hypot(hx, hy));
            hx /= h;
            hy /= h;
            float turn = s < start || s > end ? 0 : -bends.bend(s);
            p.v[o + Lay.TURN] = turn;
            p.v[o + Lay.TRUST] = Math.abs(turn) < 1 / 28f ? Mat.clamp((q - .4f) / .3f, 0, 1) : 0;

            boolean bent = Math.abs(turn) > 1 / 40f;
            float middle = lanes(p.v, o, on.way, s < until ? leaves : 0);
            float high = height(Mat.clamp(s, start, end));
            middles[i] = middle;
            if (on.way.ring) {
                Lay.plain(p.v, o);
                p.v[o + Lay.TRUST] = 0;
                continue;
            }
            // From here on in metres from the car, which is not in the middle of its road.
            float right = p.v[o + Lay.R];
            for (Fork f : forks) {
                if (bent || q < .5f || (f.away ? s < f.at - 2 || s > f.at + BESIDE : s > f.at + 2 || s < f.at - 130)) continue;
                for (Piece c : chain.get(f)) {
                    float d = aside(c, at[0], at[1], hx, hy, 1, -99);
                    if (Float.isNaN(d) || Math.abs(d) > RAMP) continue;
                    float half = half(c), in = d - middle;
                    if (side(f) < 0 ? p.v[o + Lay.L] - in - half > GAP : in - half - right > GAP) continue; // so far away it is a street of its own
                    // Once it leads up or down it is a street of its own.
                    boolean level = Math.abs(there(c, at[0], at[1], hx, hy) - high) < LEVEL;
                    if (level) used(c)[i] = true;
                    if (side(f) < 0) {
                        float edge = p.v[o + Lay.L], outer = Math.min(edge, in - half);
                        if (outer < p.v[o + Lay.LQ]) {
                            p.v[o + Lay.LQ] = outer;
                            p.v[o + Lay.LP] = Math.min(edge, in + half);
                            p.v[o + Lay.LV] = level ? 1 : 0;
                        }
                    } else {
                        float outer = Math.max(right, in + half);
                        if (outer > p.v[o + Lay.RQ]) {
                            p.v[o + Lay.RQ] = outer;
                            p.v[o + Lay.RP] = Math.max(right, in - half);
                            p.v[o + Lay.RV] = level ? 1 : 0;
                        }
                    }
                    break;
                }
            }
            if (p.v[o + Lay.RV] > 0) right = Math.max(right, p.v[o + Lay.RQ]);
            if (on.way.oneway && !on.way.link && !bent) {
                // The other half: a street the other way at the right, of the same kind.
                float best = 99;
                Piece other = null;
                for (Piece c : pieces) {
                    if (!c.way.oneway || c.way.link || c.of.minor || c == on || Math.abs(c.way.size - on.way.size) > 1) continue;
                    if (Math.min(c.x[0], c.x[c.x.length - 1]) - c.length > at[0] + 40 || Math.max(c.x[0], c.x[c.x.length - 1]) + c.length < at[0] - 40) continue;
                    float d = aside(c, at[0], at[1], hx, hy, -1, 2);
                    if (d < best && Math.abs(there(c, at[0], at[1], hx, hy) - high) < 1.2f) {
                        best = d;
                        other = c;
                    }
                }
                if (other != null) {
                    int m = Math.min(other.way.lanes, 4);
                    float half = m == 1 ? Math.max(2.4f, other.way.width / 2) : m * Lay.LANE / 2, from = Math.max(right + 1, best - middle - half), gap = from - right;
                    float chance = q * other.way.sure * (other.way.size == on.way.size ? 1 : .8f) * Mat.clamp((APART + 5 - gap) / 5, 0, 1);
                    if (chance > .5f) {
                        used(other)[i] = true;
                        p.v[o + Lay.A] = from;
                        p.v[o + Lay.B] = from + 2 * half;
                        p.v[o + Lay.MID] = .16f;
                        if (on.way.size == Route.Way.MOTORWAY || gap < 1.6f) p.v[o + Lay.RAIL] = .85f;
                    }
                }
            }
            p.v[o + Lay.HIGH] = high;
            p.v[o + Lay.GUARD] = on.way.size == Route.Way.MOTORWAY && !on.way.tunnel ? 1 : 0;
            p.v[o + Lay.SINK] = Math.max(0, high);
            p.v[o + Lay.WALL] = Mat.clamp(high - .8f, 0, .9f);
            if (on.way.bridge) {
                p.v[o + Lay.SINK] = Math.max(high, 2.6f);
                p.v[o + Lay.WALL] = .9f;
            }
            if (high < 0) { // down between walls
                p.v[o + Lay.WALL] = Math.min(4.4f, -high);
                p.v[o + Lay.OPEN] = Mat.clamp(1 + high / 1.5f, 0, 1);
            }
            if (on.way.size == Route.Way.MOTORWAY) {
                float near = 999;
                for (float[] j : parts) near = Math.min(near, (float) Math.hypot(j[0] - at[0], j[1] - at[1]));
                p.v[o + Lay.LIT] = Mat.clamp((LAMPS - near) / 20, 0, 1);
            }
            if (on.way.tunnel) {
                p.v[o + Lay.WALL] = 4.4f;
                p.v[o + Lay.OPEN] = 0;
            }
        }
        p.until = until;
        p.aside = usual(g.on.way, leaves);
        if (takes != null && slow > 0) {
            boolean in = takes.at < slow - 10; // there it has its full width
            int side = side(takes) > 0 ? -1 : 1;
            if (in) p.aside += side * Lay.LANE;
            for (int i = 0; i < n && Plan.FROM + i * Lay.STEP < until; i++) {
                int o = i * F;
                float wide = side * Lay.LANE * Mat.clamp((slow + TAPER - until + Plan.FROM + i * Lay.STEP) / TAPER, 0, 1);
                // A ramp on another height is none of its lanes.
                if (side < 0) {
                    if (p.v[o + Lay.LQ] > p.v[o + Lay.L] - .1f || p.v[o + Lay.LV] == 0) p.v[o + Lay.LP] = p.v[o + Lay.LQ] = p.v[o + Lay.L] += wide;
                } else if ((p.v[o + Lay.RQ] < p.v[o + Lay.R] + .1f || p.v[o + Lay.RV] == 0) && (p.v[o + Lay.B] < p.v[o + Lay.A] + .5f || p.v[o + Lay.A] > p.v[o + Lay.R] + 4)) p.v[o + Lay.RP] = p.v[o + Lay.RQ] = p.v[o + Lay.R] += wide;
                if (!in) continue;
                middles[i] += side * Lay.LANE;
                for (int f : Lay.ACROSS) p.v[o + f] -= side * Lay.LANE;
            }
        }
        for (Fork f : forks) if (side(f) < 0) beside(p.v, n, f, Lay.L, Lay.LP, Lay.LQ, -1);
        else beside(p.v, n, f, Lay.R, Lay.RP, Lay.RQ, 1);
        hold(p.v, n, Lay.L, Lay.LP, Lay.LQ, Lay.LV);
        hold(p.v, n, Lay.R, Lay.RP, Lay.RQ, Lay.RV);
        whole(p.v, n);
        crossings(p, sure);
        soften(p.v, n);
        strips(p, g, sure);
        if (sure >= SIGN) {
            board(p, forks, guided);
            things(p, sure);
            warnings(p, forks);
        }
        return p;
    }

    // ---- lanes before a fork, and the other streets

    /** Metres before an exit from which on the car keeps to the outermost lane, the length of the lane that leads to it on a toll road, and of its beginning. */
    private static final float READY = 450, SLOWS = 130, TAPER = 35;
    /** The last fork where the route left, and at which side. */
    private long leftAt;
    private int leftTo;

    /** How long the lane is that leads to the exit taken there; 0 if there is none, or if the map has it already. */
    private float slows(Fork f) {
        Piece before = null;
        for (int i = 1; i < line.size() && line.get(i)[2] < f.at + 1; i++) before = along.get(i);
        if (before == null || before.way.link || before.way.size < Route.Way.LARGE || before.way.lanes > f.other.way.lanes) return 0;
        return before.way.size == Route.Way.MOTORWAY ? SLOWS : SLOWS / 2;
    }

    /** Metres from the usual lane of a road to its outermost one at that side. */
    private static float usual(Route.Way w, int side) {
        float[] a = new float[Lay.F], b = new float[Lay.F];
        lanes(a, 0, w, 0);
        lanes(b, 0, w, side);
        return a[Lay.L] - b[Lay.L];
    }

    /** Up to so many metres higher or lower a ramp still belongs to the road. */
    private static final float LEVEL = .5f;
    /** Metres to the right of the way's line at which the car is, at each place, and which streets have been drawn with the road there. */
    private float[] middles;
    private final Map<Piece, boolean[]> used = new java.util.IdentityHashMap<>();

    private boolean[] used(Piece p) { return used.computeIfAbsent(p, k -> new boolean[Plan.MOST]); }

    private static float half(Piece c) { return c.way.link && c.way.lanes == 1 ? 2.1f : c.way.lanes == 1 ? Math.max(1.6f, c.way.width / 2) : c.way.lanes * Lay.LANE / 2; }

    /** How high a street lies where it passes a place on the way. */
    private static float there(Piece c, float x, float y, float hx, float hy) {
        float gone = 0, best = 999, h = 0;
        for (int i = 1; i < c.x.length; i++) {
            float ax = c.x[i - 1] - x, ay = c.y[i - 1] - y, bx = c.x[i] - x, by = c.y[i] - y, ua = ax * hx + ay * hy, ub = bx * hx + by * hy, l = (float) Math.hypot(bx - ax, by - ay);
            if (ua > 0 != ub > 0) {
                float t = ua / (ua - ub), off = Math.abs(Mat.lerp(ax * hy - ay * hx, bx * hy - by * hx, t));
                if (off < best) {
                    best = off;
                    h = c.even(gone + t * l);
                }
            }
            gone += l;
        }
        return h;
    }

    /**
     * Before a ramp leaves a large road there is a lane from which one gets there, and after one has joined it a lane to get up speed.
     * The map does not have it, except where the road itself loses or gains a lane there. e, in, out: the edge of the road and the ramp's.
     */
    private void beside(float[] v, int n, Fork f, int e, int in, int out, int side) {
        final int F = Lay.F;
        if (f.own.way.size < Route.Way.LARGE || f.own.way.link || !f.other.way.link) return;
        int at = Math.round((f.at - Plan.FROM) / Lay.STEP), way = f.away ? 1 : -1, k = at;
        // Where the two have come apart.
        while (k >= 0 && k < n && Math.abs(k - at) < 24 && side * (v[k * F + in] - v[k * F + e]) < .1f) k += way;
        if (Math.abs(k - at) >= 24) return;
        int before = at - 2 * way, after = at + 2 * way;
        boolean has = before >= 0 && before < n && after >= 0 && after < n && lanes(v, before * F) > lanes(v, after * F) + .5f;
        float all = has ? Math.abs(k - at) * Lay.STEP : f.own.way.size == Route.Way.MOTORWAY ? SLOWS : SLOWS / 2, taper = TAPER;
        for (int i = k - way; i >= 0 && i < n; i -= way) {
            float d = Math.abs(i - k) * Lay.STEP;
            if (d > all + taper) break;
            if (v[i * F + Lay.TRUST] == 0 && Math.abs(v[i * F + Lay.TURN]) > 0) continue;
            float wide = Lay.LANE * Mat.clamp((all + taper - d) / taper, 0, 1), edge = v[i * F + e];
            if (side * (v[i * F + out] - edge) < wide) {
                v[i * F + out] = edge + side * wide;
                v[i * F + in] = edge;
            }
        }
    }

    private static float lanes(float[] v, int o) { return (v[o + Lay.R] - v[o + Lay.L]) / Lay.LANE; }

    /** A ramp that has left goes on as a street of its own: the road keeps its place for a while, but does not show it, instead of drawing it back to its edge. */
    private static void hold(float[] v, int n, int e, int in, int out, int seen) {
        final int F = Lay.F;
        for (int way = 1; way > -2; way -= 2) for (int i = way > 0 ? 1 : n - 2; i >= 0 && i < n; i += way) {
            int o = i * F, was = (i - way) * F;
            float gap = Math.abs(v[was + in] - v[was + e]), wide = Math.abs(v[was + out] - v[was + in]);
            if (gap < 1 || wide < 1 || Math.abs(v[o + out] - v[o + e]) > .01f) continue;
            v[o + in] = v[o + e] + v[was + in] - v[was + e];
            v[o + out] = v[o + e] + v[was + out] - v[was + e];
            v[o + seen] = 0;
        }
    }

    /** Metres between two places of a street, how far around the car they are looked for, and how many there may be. */
    private static final float APART_BY = 4, FAR = 150, WIDE = 62;
    private static final int MOST = 620;
    private static final float BAD = 10_000;
    private static final float BEFORE = -22, UNTIL = 145;

    /** The streets that cross the way or go beside it, above, below or on the same height. */
    private void strips(Plan p, Guess g, float sure) {
        float[] here = new float[2];
        place(0, here);
        Set<Piece> mine = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Set<Long> nodes = new HashSet<>();
        for (int i = 1; i < line.size(); i++) if (line.get(i)[2] > BEFORE - 10 && line.get(i - 1)[2] < UNTIL + 10 && mine.add(along.get(i))) {
            nodes.add(along.get(i).a);
            nodes.add(along.get(i).b);
        }
        // Where the car may be as well: nobody knows on which side of that one it is.
        for (Guess o : guesses) if (o.p > .2) mine.add(o.on);
        List<Piece> near = new ArrayList<>();
        final Map<Piece, Float> first = new java.util.IdentityHashMap<>();
        for (Piece c : pieces) {
            if (c.of.minor && !c.high || mine.contains(c) || c.x0 > here[0] + FAR || c.x1 < here[0] - FAR || c.y0 > here[1] + FAR || c.y1 < here[1] - FAR) continue;
            float d = (float) Math.hypot(Mat.clamp(here[0], c.x0, c.x1) - here[0], Mat.clamp(here[1], c.y0, c.y1) - here[1]);
            first.put(c, d + (c.lift != 0 || c.way.link || nodes.contains(c.a) || nodes.contains(c.b) ? 0 : c.main() ? 40 : 90));
            near.add(c);
        }
        for (Piece c : nature) {
            if (c.x0 > here[0] + FAR || c.x1 < here[0] - FAR || c.y0 > here[1] + FAR || c.y1 < here[1] - FAR) continue;
            first.put(c, 30 + (float) Math.hypot(Mat.clamp(here[0], c.x0, c.x1) - here[0], Mat.clamp(here[1], c.y0, c.y1) - here[1]));
            near.add(c);
        }
        near.sort((a, b) -> Float.compare(first.get(a), first.get(b)));
        Set<Long> now = new HashSet<>();
        int all = 0;
        for (Piece c : near) {
            Lay.Strip s = strip(p, c, here, sure, nodes.contains(c.of.end(0)) || nodes.contains(c.of.end(1)));
            if (s == null) continue;
            if ((all += s.n) > MOST) break;
            p.strips.add(s);
            now.add(s.id);
        }
        drawn.clear();
        drawn.addAll(now);
    }

    private Lay.Strip strip(Plan p, Piece c, float[] here, float sure, boolean meets) {
        final int F = Lay.F;
        int m = Math.max(1, (int) Math.ceil(c.length / APART_BY)), from = Integer.MAX_VALUE, to = Integer.MIN_VALUE;
        float half = half(c), step = c.length / m;
        // One more at each end lies in the next street, so that nothing gapes between the two.
        float[][] at = new float[m + 3][];
        int i = 1;
        float gone = 0;
        for (int j = 0; j <= m; j++) {
            float t = Math.min(c.length, j * step), l;
            while ((l = (float) Math.hypot(c.x[i] - c.x[i - 1], c.y[i] - c.y[i - 1])) + gone < t && i < c.x.length - 1) {
                gone += l;
                i++;
            }
            float u = l <= 0 ? 0 : Mat.clamp((t - gone) / l, 0, 1), x = Mat.lerp(c.x[i - 1], c.x[i], u), y = Mat.lerp(c.y[i - 1], c.y[i], u);
            if (Math.hypot(x - here[0], y - here[1]) > FAR + 20) continue;
            at[j + 1] = beside(x, y);
            if (at[j + 1] == null) continue;
            at[j + 1][2] = c.even(t);
            from = Math.min(from, j + 1);
            to = Math.max(to, j + 1);
        }
        if (from > to || to - from < 1) return null;
        // Round where the map has corners.
        float[][] round = new float[at.length][];
        for (int j = from; j <= to; j++) {
            int far = 3;
            while (far > 0 && (j - far < from || j + far > to || at[j - far] == null || at[j + far] == null)) far--;
            float all0 = 0, x = 0, z = 0;
            for (int k = -far; k <= far; k++) {
                float[] q = at[j + k];
                if (q == null) {
                    all0 = 0;
                    break;
                }
                float w = far + 1 - Math.abs(k);
                all0 += w;
                x += w * q[0];
                z += w * q[1];
            }
            if (all0 > 0) round[j] = new float[]{x / all0, z / all0};
        }
        for (int j = from; j <= to; j++) if (round[j] != null) {
            at[j][0] = round[j][0];
            at[j][1] = round[j][1];
        }
        for (int e = 0; e < 2; e++) if (at[e == 0 ? 1 : m + 1] != null) {
            Piece q = straight(c, false, e == 0);
            if (q == null) continue;
            boolean back = (e == 0 ? c.a : c.b) != q.a;
            float[] d = sets(q, back), node = {e == 0 ? c.x[0] : c.x[c.x.length - 1], e == 0 ? c.y[0] : c.y[c.y.length - 1]}, b = beside(node[0] + 2 * d[0], node[1] + 2 * d[1]);
            if (b == null) continue;
            b[2] = at[e == 0 ? 1 : m + 1][2];
            at[e == 0 ? 0 : m + 2] = b;
            if (e == 0) from = 0;
            else to = m + 2;
        }
        Lay.Strip s = new Lay.Strip(to - from + 1);
        s.id = c.a * 31 + c.b;
        s.from = from;
        s.half = half;
        s.step = step;
        s.lanes = c.way.lanes;
        s.size = c.way.size;
        s.oneway = c.way.oneway;
        boolean busy = false;
        float least = drawn.contains(s.id) ? STAYS : NEW;
        boolean[] with = used.get(c);
        for (int k = 0; k < s.n; k++) {
            float[] a = at[from + k];
            if (a == null) { // out of reach for a moment
                s.x[k] = k > 0 ? s.x[k - 1] : 0;
                s.z[k] = k > 0 ? s.z[k - 1] : 0;
                s.h[k] = k > 0 ? s.h[k - 1] : 0;
                continue;
            }
            float r = Mat.clamp((a[0] - Plan.FROM) / Lay.STEP, 0, p.n - 1.001f), w = r - (int) r;
            int row = (int) r, o = row * F;
            s.x[k] = a[0];
            s.z[k] = a[1] - Mat.lerp(middles[row], middles[row + 1], w);
            s.h[k] = a[2];
            float[] b = at[Math.min(from + k + 1, to)], d = at[Math.max(from + k - 1, from)];
            float dx = b == null || d == null ? 1 : b[0] - d[0], dz = b == null || d == null ? 0 : b[1] - d[1], l = Math.max(.01f, (float) Math.hypot(dx, dz));
            dx = Math.abs(dx / l);
            dz = Math.abs(dz / l);
            s.a[k] = sure * likely(a[0]) < least ? 0 : Mat.clamp((WIDE - Math.abs(a[1])) / 22, 0, 1);
            if (with != null) { // until the road has it all, see soften
                boolean all = true;
                for (int j = Math.max(0, row - 2); j <= Math.min(p.n - 1, row + 3); j++) all &= with[j];
                if (all) s.a[k] = 0;
            }
            float own = Mat.lerp(p.v[o + Lay.HIGH], p.v[o + F + Lay.HIGH], w), above = a[2] - own, left = edge(p.v, o, w, -1), right = edge(p.v, o, w, 1), reach = half * dx + .3f;
            boolean over = s.z[k] > left - reach && s.z[k] < right + reach;
            float t = (from + k - 1) * step;
            if (c.doubt != null && own > 2 && Math.abs(above) < 2) for (float n : c.doubt) if (Math.abs(n - t) < 5 && over) return null; // which of the two is above?
            if (c.steep && Math.abs(above) > LEVEL) s.a[k] = 0;
            // What lies below the land is not seen from above, and nothing goes through the wall of a tunnel.
            if (a[2] < -.3f && above < -.3f || own < -1 && above < 3) s.a[k] = 0;
            boolean water = c.way.size == Route.Way.WATER; // the land and with it the water goes down below a bridge
            if (over && Math.abs(above) > .9f && Math.abs(above) < 4.3f && !water) s.x[k] += BAD; // no car fits there, so it is not true
            else if (over && Math.abs(above) <= .9f && dx > .8f && !meets) {
                // Beside the road, as near as the map is wrong: there is at least a kerb between them.
                float push = s.z[k] < (left + right) / 2 ? left - reach - .6f - s.z[k] : right + reach + .6f - s.z[k];
                if (Math.abs(push) > (water ? half + 5 : 4.5f)) s.a[k] = 0;
                else s.z[k] += push;
            } else if (Math.abs(above) <= .9f && dx > .75f && meets && s.z[k] > left + .8f && s.z[k] < right - .8f) s.a[k] = 0; // it leaves at a small angle: up to the edge it is this road
        }
        for (int k = 0; k < s.n; k++) if (s.x[k] > BAD / 2) {
            s.x[k] -= BAD;
            for (int j = 0; j < s.n; j++) if (Math.abs(j - k) * step < 90) s.a[j] = 0;
        }
        for (int k = 0; k < s.n; k++) busy |= s.a[k] > 0;
        return busy ? s : null;
    }

    /** For the test: whether a street is drawn with the road there. */
    boolean with(long id, float x) {
        int i = Math.round((x - Plan.FROM) / Lay.STEP);
        for (Map.Entry<Piece, boolean[]> e : used.entrySet()) if (e.getKey().a * 31 + e.getKey().b == id) for (int k = Math.max(0, i - 2); k < Math.min(Plan.MOST, i + 3); k++) if (e.getValue()[k]) return true;
        return false;
    }

    /** For the test: how many streets pass above or below the next 90 m of the way, how many of them the plan has, and for how many nobody knows. */
    int[] crossings(Plan p) {
        int[] all = new int[3];
        Set<Piece> done = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int i = 1; i < line.size() && line.get(i)[2] < 95; i++) {
            Piece on = along.get(i);
            if (line.get(i)[2] < 5 || likely.get(i) * p.sure < .55f || !done.add(on)) continue;
            for (Piece q : pieces) if (q != on && !q.of.minor && (on.lift != 0 || q.lift != 0) && on.x0 <= q.x1 && q.x0 <= on.x1 && on.y0 <= q.y1 && q.y0 <= on.y1) {
                float t = Levels.across(on, q);
                if (t < 0) continue;
                float s = line.get(i)[2] + (against.get(i) ? from.get(i) - (on.length - t) : t - from.get(i));
                if (s < 5 || s > 90 || on.way.tunnel || q.way.tunnel) continue;
                all[0]++;
                if (on.lift != 0 && q.lift != 0) all[2]++;
                long id = q.a * 31 + q.b;
                for (Lay.Strip x : p.strips) if (x.id == id) for (int k = 0; k < x.n; k++) if (x.a[k] > .5f && Math.abs(x.x[k] - s) < 14 && Math.abs(x.z[k]) < 14) {
                    all[1]++;
                    k = x.n;
                }
            }
        }
        return all;
    }

    /** For the test: how many railways the next 90 m of the way cross, and how many of them the plan has; the same for rivers. */
    int[] natural(Plan p) {
        int[] all = new int[4];
        for (int i = 1; i < line.size() && line.get(i)[2] < 95; i++) {
            float[] a = line.get(i - 1), b = line.get(i);
            if (b[2] < 5 || likely.get(i) * p.sure < .55f || along.get(i).way.tunnel) continue;
            for (Piece c : nature) for (int k = 1; k < c.x.length; k++) {
                float[] h = hit(a[0], a[1], b[0], b[1], c.x[k - 1], c.y[k - 1], c.x[k], c.y[k]);
                if (h == null || h[1] < .4f) continue;
                float s = Mat.lerp(a[2], b[2], h[0]);
                if (s < 5 || s > 90 || height(s) < -1) continue;
                int o = c.way.size == Route.Way.RAIL ? 0 : 2;
                all[o]++;
                boolean there = false;
                for (Lay.Strip x : p.strips) if (x.id == c.a * 31 + c.b) for (int j = 0; j < x.n; j++) there |= x.a[j] > .5f && Math.abs(x.x[j] - s) < 16 && Math.abs(x.z[j]) < 16;
                if (there) all[o + 1]++;
            }
        }
        return all;
    }

    /** The outer edge of all that is drawn as the road, at the left (-1) or the right. */
    static float edge(float[] v, int o, float w, int side) {
        final int F = Lay.F;
        return Mat.lerp(edge(v, o, side), edge(v, o + F, side), w);
    }

    private static float edge(float[] v, int o, int side) {
        return side < 0 ? Mat.lerp(v[o + Lay.L], Math.min(v[o + Lay.L], v[o + Lay.LQ]), v[o + Lay.LV]) : Math.max(v[o + Lay.B], Mat.lerp(v[o + Lay.R], Math.max(v[o + Lay.R], v[o + Lay.RQ]), v[o + Lay.RV]));
    }

    /** A place as metres along the way and to the right of it, and room for its height; null if it is not beside it. */
    private float[] beside(float x, float y) {
        float best = 90 * 90, s = 0, off = 0;
        for (int i = 1; i < line.size(); i++) {
            float[] a = line.get(i - 1), b = line.get(i);
            if (b[2] < BEFORE - 20) continue;
            if (a[2] > UNTIL + 10) break;
            float dx = b[0] - a[0], dy = b[1] - a[1], l = b[2] - a[2];
            if (l < .01f) continue;
            float t = Mat.clamp(((x - a[0]) * dx + (y - a[1]) * dy) / (l * l), 0, 1), ex = x - a[0] - t * dx, ey = y - a[1] - t * dy, d = ex * ex + ey * ey;
            if (d >= best) continue;
            best = d;
            s = a[2] + t * l;
            off = Math.signum(ex * dy - ey * dx) * (float) Math.sqrt(d);
        }
        return best >= 90 * 90 || s < BEFORE || s > UNTIL || s <= line.get(0)[2] || s >= line.get(line.size() - 1)[2] ? null : new float[]{s, off, 0};
    }

    /** Posts beside the way, and where it becomes a toll road. */
    private void things(Plan p, float sure) {
        for (int i = 1; i < line.size() && line.get(i)[2] < 330; i++) {
            float[] a = line.get(i - 1), b = line.get(i);
            float dx = b[0] - a[0], dy = b[1] - a[1], l = (float) Math.hypot(dx, dy);
            if (l < .01f || b[2] < 0 || sure * likely.get(i) < SIGN) continue;
            if (i > 1 && a[2] > 0 && along.get(i).way.size == Route.Way.MOTORWAY && along.get(i - 1) != null && along.get(i - 1).way.size != Route.Way.MOTORWAY) thing(p, Lay.Thing.TOLL, 0, "", a[2]);
            for (String[] g : gates) gate(p, g, a, dx, dy, l);
            float turned = (float) Math.toDegrees(Math.atan2(dx, dy));
            // Also those of a road right beside or above: the kilometres are the same.
            if (along.get(i).way.size == Route.Way.MOTORWAY && !along.get(i).way.link) for (String[] f : posts) {
                float x = x(Integer.parseInt(f[2]) / 1e6) - a[0], y = y(Integer.parseInt(f[1]) / 1e6) - a[1], t = (x * dx + y * dy) / (l * l);
                if (t < 0 || t >= 1 || Math.abs(x * dy - y * dx) / l > 45 || Math.abs(Guide.turnBetween(turned, Integer.parseInt(f[4]))) > 35) continue;
                thing(p, Lay.Thing.POST, Integer.parseInt(f[3]), f[5], a[2] + t * l);
            }
        }
    }

    /** A toll gate on this piece of the way, with what lies beside it below the same roof. */
    private void gate(Plan p, String[] g, float[] a, float dx, float dy, float l) {
        float x = x(Integer.parseInt(g[2]) / 1e6) - a[0], y = y(Integer.parseInt(g[1]) / 1e6) - a[1], t = (x * dx + y * dy) / (l * l);
        if (t < 0 || t >= 1 || Math.abs(x * dy - y * dx) / l > 2) return;
        Lay.Thing it = thing(p, Lay.Thing.GATE, 0, g[3], a[2] + t * l);
        if (it == null) return;
        for (String[] o : gates) {
            float ox = x(Integer.parseInt(o[2]) / 1e6) - a[0] - x, oy = y(Integer.parseInt(o[1]) / 1e6) - a[1] - y, along = (ox * dx + oy * dy) / l, beside = (ox * dy - oy * dx) / l;
            if (o == g || Math.abs(along) > 25 || Math.abs(beside) < 3 || Math.abs(beside) > 30) continue;
            float half = 2.5f;
            for (Piece c : ends.getOrDefault(Route.key(Integer.parseInt(o[1]) / 1e6, Integer.parseInt(o[2]) / 1e6), java.util.Collections.emptyList())) half = Math.max(half, half(c));
            it.from = Math.min(it.from, beside - half - .5f);
            it.to = Math.max(it.to, beside + half + .5f);
        }
    }

    /** The road at which the car is after so many metres. */
    private Piece piece(float s) {
        int i = 1;
        while (i < line.size() - 1 && line.get(i)[2] < s) i++;
        return along.get(i);
    }

    /** Yellow signs before another road joins, and before this one gets narrower. */
    private void warnings(Plan p, List<Fork> forks) {
        for (Fork f : forks) {
            if (f.away || f.at < 30 || Math.abs(side(f)) < .6f || !f.other.way.link && f.other.way.size < Route.Way.LARGE) continue;
            Piece before = piece(f.at - 1);
            int what = before.way.link && !f.other.way.link ? Lay.Thing.JOINS : f.own.way.lanes > before.way.lanes ? Lay.Thing.ADDED : Lay.Thing.MERGES;
            boolean left = side(f) < 0;
            warn(p, what == Lay.Thing.JOINS != left ? what : -what, f.at, f.node);
        }
        for (int i = 2; i < line.size() - 1 && line.get(i)[2] < 460; i++) {
            Route.Way a = along.get(i).way, b = along.get(i + 1).way;
            float at = line.get(i)[2];
            if (at < 30 || b.lanes >= a.lanes || a.link || b.link || !a.oneway || !b.oneway || a.size != b.size || piece(at - 80).way.lanes < a.lanes || piece(at + 80).way.lanes > b.lanes) continue;
            boolean exit = false; // that lane leaves
            for (Fork f : forks) exit |= f.away && Math.abs(f.at - at) < 80;
            if (!exit) warn(p, Lay.Thing.NARROW, at, along.get(i).a + along.get(i).b);
        }
    }

    /** As far before it as is usual, if nothing else stands there. */
    private void warn(Plan p, int what, float at, long place) {
        Route.Way w = piece(at - 1).way;
        float s = at - (w.size == Route.Way.MOTORWAY ? 110 : 60);
        if (w.size < Route.Way.LARGE || s < 0 || s > 330 || p.sure * likely(at) < SIGN) return;
        for (Lay.Thing o : p.things) if (o.kind == Lay.Thing.WARN ? Math.abs(o.at - s) < 60 : Math.abs(o.at - s) < 10) return;
        thing(p, Lay.Thing.WARN, what, Long.toString(place), s);
    }

    private static Lay.Thing thing(Plan p, int kind, int km, String way, float at) {
        Lay.Thing t = new Lay.Thing();
        t.kind = kind;
        t.km = km;
        t.way = way;
        t.at = at;
        for (Lay.Thing o : p.things) if (o.same(t)) return null;
        p.things.add(t);
        return t;
    }

    /** At which side the other street of a fork lies: below 0 at the left. */
    private float side(Fork f) {
        if (Float.isNaN(f.side)) f.side = aside(f);
        return f.side;
    }

    private float aside(Fork f) {
        float[] at = new float[2], to = new float[2];
        float step = f.away ? 25 : -25;
        place(f.at, at);
        place(f.at + step, to);
        float hx = to[0] - at[0], hy = to[1] - at[1];
        // The other one after as many metres.
        float[] a = point(f.other, f.away ? f.back : !f.back, 0), b = a;
        float gone = 0;
        for (int i = 1; i < f.other.x.length && gone < 25; i++) {
            float[] c = point(f.other, f.away ? f.back : !f.back, i);
            gone += (float) Math.hypot(c[0] - b[0], c[1] - b[1]);
            b = c;
        }
        float right = (b[0] - a[0]) * hy - (b[1] - a[1]) * hx;
        return f.away ? right : -right;
    }

    /** How the way ahead turns; without it a bend would be straight between two points of the map. */
    private Bends bends;

    private void bends() {
        int n = 0;
        float[] at = new float[line.size()];
        double[] heading = new double[at.length];
        for (int i = 0; i < at.length; i++) {
            float[] p = line.get(i);
            if (n > 0 && p[2] - at[n - 1] < .5f) continue;
            at[n++] = p[2];
            if (n > 1) heading[n - 2] = 0;
        }
        for (int i = 0, k = 0; k < n - 1; k++) {
            while (line.get(i)[2] < at[k]) i++;
            int to = i;
            while (line.get(to)[2] < at[k + 1]) to++;
            heading[k] = Math.atan2(line.get(to)[0] - line.get(i)[0], line.get(to)[1] - line.get(i)[1]);
        }
        bends = new Bends(at, heading, n);
    }

    /** The lines of a road by itself. side: the outermost lane at the left (-1) or right (1) is the one to take. Returns where the car is in it, metres to the right of its middle. */
    static float lanes(float[] v, int o, Route.Way w, int side) {
        int lanes = Math.min(w.lanes, w.oneway ? 5 : 8), own = w.oneway ? lanes : (lanes + 1) / 2, there = lanes - own;
        float all;
        if (lanes == 1 || !w.oneway && w.size == Route.Way.SMALL) {
            // An alley or a small street: no lines, as wide as it is, the car at the left if there is room to pass.
            all = w.width - .5f;
            float left = Math.max(1.55f, w.oneway ? Math.min(all / 2, 1.9f) : all > 5 ? all / 4 : Math.min(all / 2, 1.8f));
            v[o + Lay.L] = -left;
            v[o + Lay.R] = Math.max(1.55f, all - left);
            v[o + Lay.PAINT] = w.size == Route.Way.SMALL ? 0 : .5f;
        } else {
            // In the middle of its lanes, of two in the left one.
            int lane = side < 0 ? 0 : side > 0 ? own - 1 : (own - 1) / 2;
            v[o + Lay.L] = -(lane + .5f) * Lay.LANE;
            v[o + Lay.R] = v[o + Lay.L] + own * Lay.LANE;
            v[o + Lay.PAINT] = 1;
        }
        v[o + Lay.A] = v[o + Lay.R];
        v[o + Lay.B] = v[o + Lay.R] + there * Lay.LANE;
        if (lanes == 1 || w.size == Route.Way.SMALL && !w.oneway) v[o + Lay.B] = v[o + Lay.A];
        v[o + Lay.LP] = v[o + Lay.LQ] = v[o + Lay.L];
        v[o + Lay.RP] = v[o + Lay.RQ] = v[o + Lay.R];
        return -(v[o + Lay.L] + v[o + Lay.B]) / 2;
    }

    /** Where the other half is missing for a moment only, the map has a gap and not the road; and what is there for a moment only is none. */
    private static void whole(float[] v, int n) {
        final int F = Lay.F, SHORT = 9;
        for (int pass = 0; pass < 2; pass++) for (int i = 1, from = 0; i <= n; i++) {
            if (i < n && other(v, i) == other(v, i - 1)) continue;
            boolean there = other(v, i - 1);
            if (from > 0 && i < n && i - from < SHORT && there == (pass == 1)) for (int k = from; k < i; k++) for (int f : new int[]{Lay.A, Lay.B, Lay.MID, Lay.RAIL}) {
                float t = (k - from + 1f) / (i - from + 1);
                v[k * F + f] = pass == 0 ? Mat.lerp(v[(from - 1) * F + f], v[i * F + f], t) : f == Lay.A || f == Lay.B ? v[k * F + Lay.R] : 0;
            }
            from = i;
        }
        for (int i = 0; i < n; i++) { // no less than the edge of the road
            int o = i * F;
            float right = v[o + Lay.RV] > 0 ? Math.max(v[o + Lay.R], v[o + Lay.RQ]) : v[o + Lay.R];
            if (v[o + Lay.B] <= right + .5f) v[o + Lay.A] = v[o + Lay.B] = right;
            else if (v[o + Lay.A] > v[o + Lay.R] + .5f) v[o + Lay.A] = Math.max(v[o + Lay.A], right + .8f);
        }
    }

    private static boolean other(float[] v, int i) { return v[i * Lay.F + Lay.B] > v[i * Lay.F + Lay.A] + .5f; }

    /** Roads get wider over some metres, and lead gently up to a bridge. */
    private static void soften(float[] v, int n) {
        float[] was = v.clone();
        for (int i = 0; i < n; i++) for (int f = 0; f < Lay.F; f++) {
            int far = f == Lay.LIT || f == Lay.LV || f == Lay.RV || f == Lay.HIGH ? 2 : f == Lay.TURN || f == Lay.TRUST || f == Lay.WALL || f == Lay.RAIL || f == Lay.MID || f == Lay.OPEN || f == Lay.GUARD || f == Lay.PAINT ? 1 : 4;
            float sum = 0, all = 0;
            for (int k = -far; k <= far; k++) {
                float w = far + 1 - Math.abs(k);
                sum += w * was[Math.max(0, Math.min(n - 1, i + k)) * Lay.F + f];
                all += w;
            }
            v[i * Lay.F + f] = sum / all;
        }
    }

    /** What the road signs at the next fork say, if anything is known about it. */
    private void board(Plan p, List<Fork> forks, boolean guided) {
        for (Fork f : forks) {
            if (!f.away || f.at < 2 || f.at > far + 205 || p.board != null && f.at >= p.boardAt || f.own.way.link == f.other.way.link || p.sure * likely(f.at) < SIGN && !guided
                    || f.at + 30 > line.get(line.size() - 1)[2] || Math.abs(side(f)) < .6f) continue;
            Piece ramp = f.own.way.link ? f.own : f.other, on = f.own.way.link ? f.other : f.own;
            Lay.Board b = new Lay.Board();
            String number = null, name = null;
            for (String[] s : signs(f.node)) if (s[0].equals("J")) {
                number = s[3].isEmpty() ? null : s[3];
                name = s[4].isEmpty() ? null : s[4].replaceFirst("^(Simpang Susun|Exit|Gerbang Tol) ", "");
                b.next = next.get(Route.key(Integer.parseInt(s[1]) / 1e6, Integer.parseInt(s[2]) / 1e6));
            }
            String[] s = sign(chain(ramp, false, true), f.node);
            if (s != null) {
                b.ramp = Signs.sign(s);
                if (!s[5].isEmpty()) number = s[5];
            }
            s = sign(chain(on, on.a != f.node, true), f.node);
            if (s != null) b.on = Signs.sign(s);
            if (b.on != null && b.ramp != null && String.join(";", b.on.places).equals(String.join(";", b.ramp.places))) b.on = null; // says nothing about the two
            boolean toll = on.way.size == Route.Way.MOTORWAY;
            if (toll) {
                b.exit = name;
                b.number = number;
            }
            if (b.ramp == null && b.exit == null && b.number == null) continue; // a car park perhaps
            b.toll = toll;
            b.lanes = Math.max(1, Math.min(3, on.way.lanes));

            b.takes = f.own.way.link;
            b.guided = guided;
            b.left = side(f) < 0 != b.takes;
            p.board = b;
            p.boardAt = f.at;
            p.boardRoad = Math.max(Route.Way.SMALL, Math.min(Route.Way.MOTORWAY, on.way.size));
        }
        // It is announced three times before.
        if (p.board != null) for (int before : Country.now.boards(p.boardRoad)) if (p.boardAt - before > 0 && p.boardAt - before < 330) {
            Lay.Thing t = thing(p, Lay.Thing.OVER, before, "", p.boardAt - before);
            if (t != null) t.board = p.board;
        }
    }

    private float likely(float at) {
        float q = 0; // how likely the car gets there, whichever way it then takes
        for (int i = 0; i < line.size() && line.get(i)[2] < at + .5f; i++) q = likely.get(i);
        return q;
    }

    /** What is noted for a place; the two sources round it a little differently. */
    private List<String[]> signs(long node) {
        List<String[]> all = new ArrayList<>();
        for (int y = -1; y < 2; y++) for (int x = -1; x < 2; x++) {
            List<String[]> l = signAt.get(node + ((long) y << 32) + x);
            if (l != null) all.addAll(l);
        }
        return all;
    }

    /** The first sign for one of those streets, at its beginning. */
    private String[] sign(List<Piece> way, long node) {
        for (Piece p : way) {
            for (String[] s : signs(node)) if (s[0].equals("S") && passes(p, Integer.parseInt(s[3]) / 1e6, Integer.parseInt(s[4]) / 1e6)) return s;
            node = node == p.a ? p.b : p.a;
        }
        return null;
    }

    private static boolean passes(Piece p, double lat, double lon) {
        for (int i = 1; i < p.x.length; i++) if (Route.aside(lat, lon, p.of.lat[i - 1], p.of.lon[i - 1], p.of.lat[i], p.of.lon[i]) < 1.6) return true;
        return false;
    }
}
