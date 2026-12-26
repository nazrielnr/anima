package id.anima;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** A street in metres east and north of a place, and how high it lies. */
final class Piece {
    Route.Street of;
    Route.Way way;
    float[] x, y;
    float length;
    long a, b;
    /** A bridge over another street, or a long one; a low one leads over a brook. top: a railway above such bridges. */
    boolean high, top;
    /** Metres above the land at its ends, and on it if it is a bridge (above 0) or a tunnel (below). */
    float ha, hb, lift;
    /** Where it passes another street and nobody knows which one is above, metres from its beginning; and whether it is too steep to be true. */
    float[] doubt;
    boolean steep;
    float x0 = 1e9f, x1 = -1e9f, y0 = 1e9f, y1 = -1e9f;

    boolean main() { return !of.minor && way.size > Route.Way.SMALL; }

    /** Metres above the land, so many metres from its beginning. */
    float height(float t) {
        float g = Levels.RISE, back = length - t;
        if (lift != 0) {
            float s = Math.signum(lift);
            return s * Math.min(s * lift, Math.min(s * ha + Levels.STEEP * t, s * hb + Levels.STEEP * back));
        }
        if (Math.abs(ha - hb) >= g * length) return Mat.lerp(ha, hb, length <= 0 ? 0 : t / length);
        // Down from both ends as far as there is room for it, or up from a tunnel.
        return Math.max(0, Math.max(ha - g * t, hb - g * back)) + Math.min(0, Math.min(ha + g * t, hb + g * back));
    }

    /** The same without its corners. */
    float even(float t) {
        t = Mat.clamp(t, 0, length);
        float w = Math.min(14, Math.min(t, length - t));
        return (height(t - w) + height(t - w / 2) * 2 + height(t) * 2 + height(t + w / 2) * 2 + height(t + w)) / 8;
    }
}

/**
 * How high every street lies. The map only says what is a bridge or a tunnel; how the streets get up there and down again follows from
 * how steep a road may be, and from what has to stay on the ground. Of 8,012 places in Indonesia where streets pass each other without
 * meeting, 97 of 100 have a bridge or a tunnel on one side only. In the others nobody can tell, and nothing is shown. No Android classes.
 */
final class Levels {
    /** Metres from the land to a road that leads over another one, how fast it rises, and how fast at most, metres for each metre. */
    static final float HIGH = 5.8f, RISE = .055f, STEEP = .12f;

    private final List<Piece> pieces;
    private final Map<Long, List<Piece>> ends;
    private final Map<Long, Float> height = new HashMap<>();

    /** Fills in the heights of all streets. */
    static void solve(List<Piece> pieces, Map<Long, List<Piece>> ends) { new Levels(pieces, ends).solve(); }

    private Levels(List<Piece> pieces, Map<Long, List<Piece>> ends) {
        this.pieces = pieces;
        this.ends = ends;
    }

    private static boolean built(Piece p) { return p.way.bridge || p.way.tunnel; }

    /** The order in which they are worked out: a ramp has to fit the roads that it joins, and a street the motorway. */
    private static int rank(Piece p) { return p.way.size == Route.Way.RAIL ? 6 : p.way.link ? 5 : p.of.minor ? 4 : Route.Way.MOTORWAY - p.way.size; }

    private void solve() {
        for (Piece p : pieces) for (int i = 0; i < p.x.length; i++) {
            p.x0 = Math.min(p.x0, p.x[i]);
            p.x1 = Math.max(p.x1, p.x[i]);
            p.y0 = Math.min(p.y0, p.y[i]);
            p.y1 = Math.max(p.y1, p.y[i]);
        }
        // A bridge is often several pieces: one that is high somewhere is high all along.
        List<List<Piece>> groups = new ArrayList<>();
        Map<Piece, List<Piece>> group = new java.util.IdentityHashMap<>();
        for (Piece p : pieces) if (built(p) && !group.containsKey(p)) {
            List<Piece> g = new ArrayList<>();
            g.add(p);
            group.put(p, g);
            for (int i = 0; i < g.size(); i++) for (long node : new long[]{g.get(i).a, g.get(i).b}) for (Piece q : ends.get(node)) if (q.way.bridge == p.way.bridge && built(q) && !group.containsKey(q)) {
                g.add(q);
                group.put(q, g);
            }
            groups.add(g);
        }
        for (Piece p : pieces) if (built(p)) for (Piece q : pieces) {
            if (p == q || p.x0 > q.x1 || q.x0 > p.x1 || p.y0 > q.y1 || q.y0 > p.y1) continue;
            boolean same = built(q) && q.way.bridge == p.way.bridge;
            if (same && group.get(q) == group.get(p) && (p.a == q.a || p.a == q.b || p.b == q.a || p.b == q.b)) continue;
            float t = across(p, q);
            if (t < 0) continue;
            boolean rail = p.way.size == Route.Way.RAIL, both = rail == (q.way.size == Route.Way.RAIL);
            if (!same) p.high = true;
            else if (both || p.way.tunnel) p.doubt = with(p.doubt, t);
            else if (rail) p.high = p.top = true; // a railway on pillars leads over the bridges of the roads
        }
        for (List<Piece> g : groups) {
            float all = 0;
            boolean high = false, top = false;
            for (Piece p : g) {
                all += p.length;
                high |= p.high;
                top |= p.top;
            }
            high |= all > 90;
            top |= all > 400 && g.get(0).way.size == Route.Way.RAIL;
            for (Piece p : g) {
                p.high = high;
                p.lift = high ? p.way.bridge ? top ? 2 * HIGH : HIGH : -HIGH : 0;
            }
        }
        for (int r = 0; r < 7; r++) rank(r);
        for (Piece p : pieces) {
            p.ha = height.getOrDefault(p.a, 0f);
            p.hb = height.getOrDefault(p.b, 0f);
            p.steep = p.lift == 0 && Math.abs(p.ha - p.hb) > .15f * p.length + .5f;
        }
    }

    private static float[] with(float[] all, float t) {
        float[] n = all == null ? new float[1] : java.util.Arrays.copyOf(all, all.length + 1);
        n[n.length - 1] = t;
        return n;
    }

    private void rank(int r) {
        List<Piece> of = new ArrayList<>();
        Map<Long, Float> fixed = new HashMap<>();
        for (Piece p : pieces) if (rank(p) == r) {
            of.add(p);
            for (long n : new long[]{p.a, p.b}) if (height.containsKey(n)) fixed.put(n, height.get(n));
        }
        Map<Long, Float> up = spread(of, fixed, r, 1), down = spread(of, fixed, r, -1);
        for (Piece p : of) for (long n : new long[]{p.a, p.b}) if (!fixed.containsKey(n)) {
            float u = up.getOrDefault(n, 0f), d = down.getOrDefault(n, 0f);
            height.put(n, u > 0 ? u : -d);
        }
    }

    /** How high the bridges (way 1) or how low the tunnels (-1) and what is known already bring their surroundings. */
    private Map<Long, Float> spread(Collection<Piece> of, Map<Long, Float> fixed, int r, int way) {
        Map<Long, Float> best = new HashMap<>();
        PriorityQueue<double[]> next = new PriorityQueue<>(16, (p, q) -> Double.compare(q[0], p[0]));
        for (Piece p : of) for (long n : new long[]{p.a, p.b}) {
            float v = fixed.containsKey(n) ? way * fixed.get(n) : way * p.lift;
            if (v <= 0 || best.getOrDefault(n, 0f) >= v) continue;
            best.put(n, v);
            next.add(new double[]{v, Double.longBitsToDouble(n)});
        }
        if (best.isEmpty()) return best;
        while (!next.isEmpty()) {
            double[] e = next.poll();
            long n = Double.doubleToRawLongBits(e[1]);
            if (e[0] < best.get(n) || fixed.containsKey(n) && way * fixed.get(n) < e[0]) continue;
            for (Piece p : ends.get(n)) if (rank(p) == r) {
                long to = p.a == n ? p.b : p.a;
                float v = (float) e[0] - RISE * p.length;
                if (v <= .05f || fixed.containsKey(to) || best.getOrDefault(to, 0f) >= v) continue;
                best.put(to, v);
                next.add(new double[]{v, Double.longBitsToDouble(to)});
            }
        }
        // What has to stay lower holds its surroundings down.
        for (Map.Entry<Long, Float> e : best.entrySet()) if (!fixed.containsKey(e.getKey())) e.setValue(Math.min(e.getValue(), room(e.getKey(), fixed, r, way, e.getValue())));
        return best;
    }

    /** The most that a place can have without a road getting too steep from the next one that is fixed. */
    private float room(long from, Map<Long, Float> fixed, int r, int way, float least) {
        Map<Long, Float> far = new HashMap<>();
        PriorityQueue<double[]> next = new PriorityQueue<>(16, (p, q) -> Double.compare(p[0], q[0]));
        far.put(from, 0f);
        next.add(new double[]{0, Double.longBitsToDouble(from)});
        while (!next.isEmpty()) {
            double[] e = next.poll();
            long n = Double.doubleToRawLongBits(e[1]);
            if (e[0] > far.get(n)) continue;
            if (e[0] * STEEP > least) break;
            if (fixed.containsKey(n)) {
                least = Math.min(least, Math.max(0, way * fixed.get(n)) + STEEP * (float) e[0]);
                continue;
            }
            for (Piece p : ends.get(n)) if (rank(p) == r) {
                long to = p.a == n ? p.b : p.a;
                float d = (float) e[0] + p.length;
                if (far.containsKey(to) && far.get(to) <= d) continue;
                far.put(to, d);
                next.add(new double[]{d, Double.longBitsToDouble(to)});
            }
        }
        return least;
    }

    /** Metres from the beginning of the first street at which the second one passes it, or below 0 if it does not. */
    static float across(Piece p, Piece q) {
        float gone = 0;
        for (int i = 1; i < p.x.length; i++) {
            float ax = p.x[i - 1], ay = p.y[i - 1], bx = p.x[i], by = p.y[i], l = (float) Math.hypot(bx - ax, by - ay);
            if (Math.max(ax, bx) >= q.x0 && Math.min(ax, bx) <= q.x1 && Math.max(ay, by) >= q.y0 && Math.min(ay, by) <= q.y1) for (int k = 1; k < q.x.length; k++) {
                float s = cross(ax, ay, bx, by, q.x[k - 1], q.y[k - 1]), t = cross(ax, ay, bx, by, q.x[k], q.y[k]);
                if (s * t >= 0) continue;
                float m = cross(q.x[k - 1], q.y[k - 1], q.x[k], q.y[k], ax, ay), n = cross(q.x[k - 1], q.y[k - 1], q.x[k], q.y[k], bx, by);
                if (m * n < 0 && Math.min(Math.min(Math.abs(s), Math.abs(t)), Math.min(Math.abs(m), Math.abs(n))) > .5f) return gone + l * m / (m - n);
            }
            gone += l;
        }
        return -1;
    }

    private static float cross(float ax, float ay, float bx, float by, float cx, float cy) { return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax); }
}
