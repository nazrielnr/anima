package id.anima;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The shape of one turn in metres, seen from the car that comes up to it: x to the right, y ahead, the turn
 * at 0, 0. All streets have their real shape. Where the road data does not give them (Step.streets is null),
 * the other roads are straight lines in the right direction. No Android classes.
 */
final class Junction {
    /** Metres of road before and behind the turn, for a city street; everything is larger where one drives faster. */
    private static final float BEFORE = 150, BEHIND = 230, POINT = 1.5f;
    /** Roads are drawn so much wider than they are, all alike, so that an alley stays small beside a main road; and never narrower than this, in metres. */
    private static final float BROAD = 1.24f, THIN = 2.6f, THIN_OWN = 4;
    /** In the picture. Small streets are not widened: they have to be told from the others at a glance, as on the map. */
    private static float broad(Route.Way w) { return w.width * (w.size == Route.Way.SMALL && w.lanes < 2 ? 1 : BROAD); }
    /** Metres: how high a flyover is, and the length of the way up to it. */
    static final float HIGH = 6;
    private static final float CLIMB = 60;

    /** A road as a line of points, x and y by turns, with the metres from the turn at each. */
    static final class Road {
        float[] xy, at;
        /** The direction at each point, x and y by turns, of length 1. */
        float[] dir;
        /** Metres above the ground at each point. */
        float[] up;
        float width;
        int lanes;
        boolean oneway, taken;
        /** How clearly each point is drawn, 0 to CLEAR: only what is near the way matters, the rest fades out. */
        int[] clear;
        int size() { return at.length; }
    }

    /** All roads, the unimportant ones first; road is the one the route takes, line where on it the car should drive. */
    final List<Road> roads = new ArrayList<>();
    final Road road, line;
    /** 1 in the city, about 2 on a motorway: how much of the road the picture has to show. */
    final float scale;
    /** Radius of the place where the roads meet, without which their ends would stick out at a bend. */
    final float middle;
    final int turn;
    /** Metres after a fork in which a ramp leaves the side of the road it comes from. */
    private final float leaving;
    static final int CLEAR = 24;
    /** Metres from the way within which streets are drawn fully, and from which on not at all. What lies ahead of the way counts as nearer: there the picture is empty otherwise. */
    private static final float FULL = 9, GONE = 44, AHEAD = .36f;
    /** Where streets end or meet: x, y, radius of the surface there, how many come together, how clearly it is drawn. */
    final List<float[]> nodes = new ArrayList<>();
    /** How likely the picture is to be true and clear, how much it helps beyond the arrow, and both together; each 0 to 1. */
    final float trust, use, worth;
    /** Metres behind the turn at which the arrow head is: always where it can be seen. */
    final float end;
    /** From this worth on the picture is shown. */
    static final float SHOW = .5f;
    private double sin, cos;

    /** How near a turn has to be for its picture, as in Guide.due(): signs and forks need time, a street corner does not. Never: nothing to show. */
    static int from(Route.Step s) {
        if (s.turn == Route.ARRIVE || s.turn == Route.BACK) return Guide.NOW + 1;
        return JunctionPainter.signed(s) || s.lanes != null || s.from.size == Route.Way.MOTORWAY || s.turn == Route.KEEP_LEFT || s.turn == Route.KEEP_RIGHT || s.turn == Route.ROUNDABOUT ? Guide.FAR : Guide.NEAR;
    }

    Junction(Route r, int step) {
        Route.Step s = r.steps[step];
        turn = s.turn;
        boolean fork = turn == Route.KEEP_LEFT || turn == Route.KEEP_RIGHT || turn == Route.SLIGHT_LEFT || turn == Route.SLIGHT_RIGHT || turn == Route.STRAIGHT;
        scale = s.from.size == Route.Way.MOTORWAY || s.onto.size == Route.Way.MOTORWAY ? 1.7f : fork && s.from.size == Route.Way.LARGE ? 1.35f : turn == Route.ROUNDABOUT ? 1.25f : 1;

        leaving = fork ? 55 * scale : 0;

        // The road the car came from before its last turn is not the one on which it comes up to this turn.
        float since = step == 0 ? s.at : s.at - r.steps[step - 1].at, until = r.steps[step + 1].at - s.at;
        Set<Long> been = new HashSet<>();
        been.add(place(r.lat[s.index], r.lon[s.index]));
        float[][] before = cut(r, s, -1, Math.max(since, 3), been), after = cut(r, s, 1, BEHIND * scale, been);
        // Turned so that the last stretch before the turn goes straight up.
        float back = 0;
        int k = 0;
        while (k < before.length - 1 && back < 28 * scale) {
            k++;
            back += (float) Math.hypot(before[k][0] - before[k - 1][0], before[k][1] - before[k - 1][1]);
        }
        double up = Math.atan2(-before[k][0], -before[k][1]);
        sin = Math.sin(up);
        cos = Math.cos(up);
        for (float[][] half : new float[][][]{before, after}) for (float[] p : half) turn(p);

        // Where the car leaves a wide road, that road is the picture: draw both ways, the narrower one last.
        List<float[]> coming = points(before, true);
        coming.add(new float[]{0, 2}); // a little too far, so that no seam shows where the roads meet
        Road in = road(coming, s.from), out = road(points(after, false), s.onto);
        in.width = Math.max(in.width, THIN_OWN);
        out.width = Math.max(out.width, THIN_OWN);
        // The data lets a ramp begin in the middle of the road, in truth it is the outermost lane that leaves.
        float hug = s.from.oneway && fork ? side(s) * Math.max(0, in.width - out.width) / 2 : 0;
        out = hug == 0 ? out : again(out, beside(out, Float.NaN, hug, 0));
        out.taken = true;
        float slim = 1, slimOut = 1;
        if (s.streets != null) {
            float[] w = streets(r, s, hug != 0, in, out, until);
            slim = w[0];
            slimOut = w[1];
        } else for (Route.Way w : s.others) if (Math.abs(w.angle) < 160) {
            Road o = ray(w);
            float off = s.from.oneway && fork && Math.abs(w.angle) < 60 && w.link ? Math.signum(w.angle) * Math.max(0, in.width - o.width) / 2 : 0;
            roads.add(off == 0 ? o : again(o, beside(o, Float.NaN, off, 0)));
        }
        float widest = out.width;
        for (Road o : roads) widest = Math.max(widest, o.width);
        middle = Math.min(in.width, widest) / 2;
        if (s.streets == null) roads.add(in);
        if (s.streets == null || hug != 0) roads.add(out);

        if (s.ring != null && s.streets == null) {
            double perLat = 111_195, perLon = perLat * Math.cos(Math.toRadians(r.lat[s.index]));
            double ex = (s.ring[1] - r.lon[s.index]) * perLon, ey = (s.ring[0] - r.lat[s.index]) * perLat;
            float mx = (float) (ex * cos - ey * sin), my = (float) (ex * sin + ey * cos);
            List<float[]> p = new ArrayList<>();
            for (int i = 0; i <= 40; i++) p.add(new float[]{mx + (float) (Math.sin(i * Math.PI / 20) * s.ring[2]), my + (float) (Math.cos(i * Math.PI / 20) * s.ring[2])});
            Road o = new Road();
            measure(o, p);
            o.width = Math.max(5.6f, broad(s.onto));
            o.lanes = 1;
            o.taken = true;
            roads.add(o);
        }

        List<float[]> all = new ArrayList<>();
        for (int i = before.length - 1; i > 0; i--) all.add(before[i]);
        for (float[] p : after) all.add(p);
        float corner = turn == Route.ROUNDABOUT ? 3 : Math.min(9, 4 + (in.width + out.width) / 4);
        road = new Road();
        measure(road, round(all, corner));
        road.width = out.width;
        line = new Road();
        measure(line, beside(road, lane(s.from, s, true) * slim, hug, lane(s.onto, s, false) * slimOut));
        for (Road o : new Road[]{road, line, out}) for (int i = 0; !own.isEmpty() && i < o.size(); i++) o.up[i] = height(o.xy[2 * i], o.xy[2 * i + 1]);
        roads.sort((a, b) -> a.taken != b.taken ? a.taken ? 1 : -1 : Float.compare(a.width, b.width));

        float want = (turn == Route.ROUNDABOUT ? 60 : 34) * scale, last = 0;
        for (int i = 0; i < line.size() && line.at[i] <= want; i++) if (line.at[i] > 0) {
            if (!JunctionPainter.seen(this, s, line.xy[2 * i], line.xy[2 * i + 1], line.up[i])) break;
            last = line.at[i];
        }
        end = Math.min(line.at[line.size() - 1] - Math.min(8, want / 4), Math.max(last, 14));

        for (Road o : roads) {
            o.clear = new int[o.size()];
            for (int i = 0; i < o.size(); i++) o.clear[i] = clear(o.xy[2 * i], o.xy[2 * i + 1]);
        }
        roads.removeIf(o -> { for (int v : o.clear) if (v > 0) return false; return true; });
        for (float[] n : nodes) n[4] = clear(n[0], n[1]);

        trust = trust(s, until);
        use = use(s);
        worth = trust * use;
    }

    private int clear(float x, float y) {
        float near = Float.MAX_VALUE;
        for (int i = 0; i < line.size() && line.at[i] <= end + 3; i++) {
            float up = y - line.xy[2 * i + 1];
            near = Math.min(near, (float) Math.hypot(line.xy[2 * i] - x, up > 0 ? up * AHEAD : up));
        }
        return Math.round(CLEAR * (1 - Mat.smooth(Mat.clamp((near / scale - FULL) / (GONE - FULL), 0, 1))));
    }

    private void turn(float[] p) {
        float x = p[0], y = p[1];
        p[0] = (float) (x * cos - y * sin);
        p[1] = (float) (x * sin + y * cos);
    }

    private static long place(double lat, double lon) { return Route.key(lat, lon); }

    // ---- the real streets

    /** One end of a street, at a crossing. */
    private static final class End {
        final int street;
        final boolean last;
        End(int street, boolean last) { this.street = street; this.last = last; }
    }

    /**
     * Adds the streets around the turn. ramp: the road after the turn is drawn by itself, beside its line in the data.
     * Returns how much narrower than usual the roads before and after the turn had to become.
     */
    private float[] streets(Route r, Route.Step s, boolean ramp, Road in, Road out, float until) {
        double perLat = 111_195, perLon = perLat * Math.cos(Math.toRadians(r.lat[s.index]));
        // The pieces of the route, to know which streets it takes.
        Map<Long, Set<Long>> way = new HashMap<>();
        for (int i = r.before(Math.max(0, s.at - 60 * scale)); i < r.size() - 1 && r.at[i] < s.at + 60 * scale; i++) {
            long a = place(r.lat[i], r.lon[i]), b = place(r.lat[i + 1], r.lon[i + 1]);
            way.computeIfAbsent(a, q -> new HashSet<>()).add(b);
            way.computeIfAbsent(b, q -> new HashSet<>()).add(a);
        }
        Set<Long> ramps = new HashSet<>();
        for (int i = s.index; ramp && i < r.size() && r.at[i] - s.at <= Math.min(until, BEHIND * scale); i++) ramps.add(place(r.lat[i], r.lon[i]));

        List<Route.Street> all = new ArrayList<>();
        List<List<float[]>> shape = new ArrayList<>();
        List<Boolean> taken = new ArrayList<>(), besides = new ArrayList<>();
        Map<Long, List<End>> ends = new HashMap<>();
        for (Route.Street w : s.streets) {
            int n = w.lat.length;
            boolean on = false, alone = ramp;
            for (int i = 0; i < n; i++) {
                long a = place(w.lat[i], w.lon[i]);
                alone &= ramps.contains(a);
                if (i == 0) continue;
                Set<Long> to = way.get(place(w.lat[i - 1], w.lon[i - 1]));
                on |= to != null && to.contains(a);
            }
            // Driveways and far alleys only hide what matters, and what lies under the ground is not to be seen.
            if (!on && !alone && (w.minor || w.from > 50 * scale && !w.way.bridge && !w.apart || w.way.tunnel && length(w) > 40)) continue;
            List<float[]> p = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                float[] q = {(float) ((w.lon[i] - r.lon[s.index]) * perLon), (float) ((w.lat[i] - r.lat[s.index]) * perLat)};
                turn(q);
                p.add(q);
            }
            for (int e = 0; e < 2; e++) ends.computeIfAbsent(place(w.lat[e * (n - 1)], w.lon[e * (n - 1)]), q -> new ArrayList<>()).add(new End(all.size(), e == 1));
            all.add(w);
            shape.add(p);
            taken.add(on && !alone);
            besides.add(alone);
        }
        rise(all, shape, ends);
        for (int i = 0; i < all.size(); i++) if (taken.get(i) || besides.get(i)) own.add(shape.get(i));

        // Streets that go straight on into each other are one road.
        int count = all.size();
        End[][] goesOn = new End[count][2];
        for (List<End> here : ends.values()) while (true) {
            float best = .8f;
            End one = null, two = null;
            for (int a = 0; a < here.size(); a++) for (int b = a + 1; b < here.size(); b++) {
                End p = here.get(a), q = here.get(b);
                if (goesOn[p.street][p.last ? 1 : 0] != null || goesOn[q.street][q.last ? 1 : 0] != null || p.street == q.street) continue;
                Route.Way v = all.get(p.street).way, w = all.get(q.street).way;
                if (v.size != w.size || v.lanes != w.lanes || v.oneway != w.oneway || v.link != w.link || Math.abs(v.width - w.width) > 1 || besides.get(p.street) || besides.get(q.street)) continue;
                float[] d = leaving(shape.get(p.street), p.last), e = leaving(shape.get(q.street), q.last);
                float straight = -(d[0] * e[0] + d[1] * e[1]);
                if (straight > best) {
                    best = straight;
                    one = p;
                    two = q;
                }
            }
            if (one == null) break;
            goesOn[one.street][one.last ? 1 : 0] = two;
            goesOn[two.street][two.last ? 1 : 0] = one;
        }
        Road[] of = new Road[count];
        for (int round = 0; round < 2; round++) for (int i = 0; i < count; i++) {
            // First from the open ends, then the closed rings that are left.
            if (of[i] != null || round == 0 && goesOn[i][0] != null && goesOn[i][1] != null) continue;
            List<float[]> p = new ArrayList<>();
            List<Integer> parts = new ArrayList<>();
            boolean onward = goesOn[i][0] == null || round == 1, on = false;
            for (int at = i; !parts.contains(at); ) {
                parts.add(at);
                on |= taken.get(at);
                List<float[]> piece = shape.get(at);
                for (int n = p.isEmpty() ? 0 : 1; n < piece.size(); n++) p.add(piece.get(onward ? n : piece.size() - 1 - n));
                End next = goesOn[at][onward ? 1 : 0];
                if (next == null) break;
                at = next.street;
                onward = !next.last;
            }
            Road o = road(p, all.get(i).way);
            o.taken = on;
            if (on) o.width = Math.max(o.width, THIN_OWN);
            for (int n : parts) of[n] = o;
            if (!besides.get(i)) roads.add(o); // that one is drawn by itself
        }
        apart();

        // Another ramp also leaves from the side of the road, not from its middle.
        List<End> here = ends.get(place(r.lat[s.index], r.lon[s.index]));
        if (ramp && here != null) for (End e : here) {
            Road o = of[e.street];
            float[] d = leaving(shape.get(e.street), e.last);
            if (all.get(e.street).way.link && !o.taken && d[1] > .5f && Math.hypot(o.xy[0], o.xy[1]) < 1) again(o, beside(o, Float.NaN, Math.signum(d[0]) * Math.max(0, in.width - o.width) / 2, 0));
        }
        float before = 0, after = 0;
        for (Map.Entry<Long, List<End>> e : ends.entrySet()) {
            e.getValue().removeIf(q -> besides.get(q.street));
            if (e.getValue().isEmpty()) continue;
            float first = 0, second = 0;
            for (End q : e.getValue()) {
                float w = of[q.street].width;
                if (w > first) { second = first; first = w; } else second = Math.max(second, w);
            }
            float[] at = shape.get(e.getValue().get(0).street).get(e.getValue().get(0).last ? shape.get(e.getValue().get(0).street).size() - 1 : 0);
            if (e.getValue().size() > 1) nodes.add(new float[]{at[0], at[1], second / 2, e.getValue().size(), 0, at[2]});
            if (e.getValue().size() > 2 && Math.hypot(at[0], at[1]) < 35 * scale) crowd++;
        }
        if (here != null) for (End e : here) {
            float[] d = leaving(shape.get(e.street), e.last);
            if (!taken.get(e.street)) continue;
            if (d[1] < -.9f && before == 0) before = of[e.street].width;
            else after = of[e.street].width;
        }
        // How many ways there are to go wrong.
        for (int i = 0; i < count; i++) {
            if (taken.get(i) || besides.get(i)) continue;
            List<float[]> p = shape.get(i);
            float[] a = p.get(0), b = p.get(p.size() - 1);
            double da = Math.hypot(a[0], a[1]), db = Math.hypot(b[0], b[1]);
            if (Math.min(da, db) < 25 * scale && Math.max(da, db) >= 25 * scale) arms++;
        }
        return new float[]{before == 0 ? 1 : Math.min(1, before / in.width), after == 0 ? 1 : Math.min(1, after / out.width)};
    }

    private static float length(Route.Street w) {
        float sum = 0;
        for (int i = 1; i < w.lat.length; i++) sum += (float) Route.distance(w.lat[i - 1], w.lon[i - 1], w.lat[i], w.lon[i]);
        return sum;
    }

    /** The streets of the route, with the height at each point, for the line on them. */
    private final List<List<float[]>> own = new ArrayList<>();

    /** Of the route's own street there. */
    private float height(float x, float y) {
        float near = 10, h = 0;
        for (List<float[]> p : own) for (int i = 1; i < p.size(); i++) {
            float[] a = p.get(i - 1), b = p.get(i);
            float dx = b[0] - a[0], dy = b[1] - a[1], l = dx * dx + dy * dy, k = l <= 0 ? 0 : Mat.clamp(((x - a[0]) * dx + (y - a[1]) * dy) / l, 0, 1);
            float d = (float) Math.hypot(a[0] + dx * k - x, a[1] + dy * k - y);
            if (d >= near) continue;
            near = d;
            h = Mat.lerp(a[2], b[2], k);
        }
        return h;
    }

    /**
     * Which bridges are flyovers, and the way up to them; the third number of each point becomes its height. The road data
     * only says "bridge": one that leads over another street or is long stands high, a short one lies over a stream.
     */
    private void rise(List<Route.Street> all, List<List<float[]>> shape, Map<Long, List<End>> ends) {
        int count = all.size();
        boolean[] high = new boolean[count];
        float[] length = new float[count];
        boolean any = false;
        for (int i = 0; i < count; i++) {
            length[i] = length(all.get(i));
            if (all.get(i).way.bridge) high[i] = length[i] > 90 || over(i, all, shape);
        }
        for (boolean b : high) any |= b;
        if (any) for (boolean more = true; more; ) {
            more = false;
            for (List<End> here : ends.values()) for (End p : here) for (End q : here)
                if (high[p.street] && !high[q.street] && all.get(q.street).way.bridge) more = high[q.street] = true;
        }
        float[][] up = new float[count][2];
        boolean[][] ground = new boolean[count][2];
        List<End> climb = new ArrayList<>();
        if (any) for (List<End> here : ends.values()) for (End p : here) {
            if (!high[p.street]) continue;
            // It ends at a crossing on the ground: then the way up is on the bridge itself.
            float[] d = leaving(shape.get(p.street), p.last);
            boolean cross = false;
            End on = null;
            for (End q : here) if (q != p) {
                float[] e = leaving(shape.get(q.street), q.last);
                boolean straight = d[0] * e[0] + d[1] * e[1] < -.7f;
                cross |= !high[q.street] && !straight && !all.get(q.street).way.link;
                if (straight && !high[q.street]) on = q;
            }
            ground[p.street][p.last ? 1 : 0] = cross;
            if (cross || on == null) continue;
            up[on.street][on.last ? 1 : 0] = HIGH;
            climb.add(on);
        }
        for (int i = 0; i < climb.size() && i < 60; i++) {
            End from = climb.get(i);
            int far = from.last ? 0 : 1;
            float h = up[from.street][1 - far] - length[from.street] * HIGH / CLIMB;
            if (h <= up[from.street][far] || h <= 0) continue;
            up[from.street][far] = h;
            float[] a = shape.get(from.street).get(from.last ? 0 : shape.get(from.street).size() - 1), d = leaving(shape.get(from.street), !from.last);
            for (List<End> here : ends.values()) {
                boolean at = false;
                for (End q : here) at |= q.street == from.street && q.last != from.last;
                if (at) for (End q : here) {
                    float[] e = leaving(shape.get(q.street), q.last);
                    if (q.street == from.street || high[q.street] || d[0] * e[0] + d[1] * e[1] > -.7f || up[q.street][q.last ? 1 : 0] >= h) continue;
                    up[q.street][q.last ? 1 : 0] = h;
                    climb.add(q);
                }
            }
        }
        for (int i = 0; i < count; i++) {
            List<float[]> p = shape.get(i), fine = new ArrayList<>();
            boolean flat = !high[i] && up[i][0] == 0 && up[i][1] == 0;
            float at = 0, k = HIGH / CLIMB;
            for (int n = 0; n < p.size(); n++) {
                float[] b = p.get(n), a = n == 0 ? b : p.get(n - 1);
                float d = (float) Math.hypot(b[0] - a[0], b[1] - a[1]);
                int parts = flat || n == 0 ? 1 : Math.max(1, (int) (d / 8));
                for (int part = 1; part <= parts; part++) {
                    float t = part / (float) parts, s = at + d * t, rest = length[i] - s;
                    float h = flat ? 0 : high[i] ? Math.min(HIGH, Math.min(ground[i][0] ? s * k : HIGH, ground[i][1] ? rest * k : HIGH)) : Math.max(0, Math.max(up[i][0] - s * k, up[i][1] - rest * k));
                    fine.add(new float[]{Mat.lerp(a[0], b[0], t), Mat.lerp(a[1], b[1], t), HIGH * Mat.smooth(Mat.clamp(h / HIGH, 0, 1))});
                }
                at += d;
            }
            shape.set(i, fine);
        }
    }

    /** Whether a bridge leads over another street. */
    private static boolean over(int bridge, List<Route.Street> all, List<List<float[]>> shape) {
        List<float[]> p = shape.get(bridge);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).way.bridge) continue;
            List<float[]> q = shape.get(i);
            for (int a = 1; a < p.size(); a++) for (int b = 1; b < q.size(); b++) {
                float[] u = p.get(a - 1), v = p.get(a), w = q.get(b - 1), z = q.get(b);
                float s = cross(u, v, w), t = cross(u, v, z), m = cross(w, z, u), n = cross(w, z, v);
                // Really across, not only touching at an end.
                if (s * t < 0 && m * n < 0 && Math.min(Math.min(Math.abs(s), Math.abs(t)), Math.min(Math.abs(m), Math.abs(n))) > .5f) return true;
            }
        }
        return false;
    }

    private static float cross(float[] a, float[] b, float[] c) { return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]); }

    /** Other roads that leave the turn, and crossings close to it. */
    private int arms, crowd;

    /** The direction in which a street leaves its end, over the first few metres. */
    private static float[] leaving(List<float[]> p, boolean last) {
        int n = p.size();
        float[] a = p.get(last ? n - 1 : 0), b = a;
        float d = 0;
        for (int i = 1; i < n && d < 8; i++) {
            b = p.get(last ? n - 1 - i : i);
            d = (float) Math.hypot(b[0] - a[0], b[1] - a[1]);
        }
        d = Math.max(d, 1e-3f);
        return new float[]{(b[0] - a[0]) / d, (b[1] - a[1]) / d};
    }

    /** Roads are drawn wider than they are. The two halves of a divided road must not run into each other for that. */
    private void apart() {
        float[] fit = new float[roads.size()];
        Arrays.fill(fit, 1);
        for (int a = 0; a < fit.length; a++) for (int b = a + 1; b < fit.length; b++) {
            Road p = roads.get(a), q = roads.get(b);
            if (!p.oneway || !q.oneway) continue;
            float need = (p.width + q.width) / 2 + 1.4f;
            List<Float> gaps = new ArrayList<>();
            for (int i = 0; i < p.size(); i += 2) {
                float near = need;
                for (int k = 0; k < q.size(); k++) {
                    float x = q.xy[2 * k] - p.xy[2 * i], y = q.xy[2 * k + 1] - p.xy[2 * i + 1];
                    if (Math.abs(x) > near || Math.abs(y) > near || p.dir[2 * i] * q.dir[2 * k] + p.dir[2 * i + 1] * q.dir[2 * k + 1] > -.9f && p.dir[2 * i] * q.dir[2 * k] + p.dir[2 * i + 1] * q.dir[2 * k + 1] < .9f) continue;
                    near = Math.min(near, (float) Math.hypot(x, y));
                }
                if (near > 2 && near < need) gaps.add(near);
            }
            if (gaps.size() < 4) continue;
            java.util.Collections.sort(gaps);
            float k = Mat.clamp((gaps.get(gaps.size() / 2) - 1.4f) / (need - 1.4f), .5f, 1);
            fit[a] = Math.min(fit[a], k);
            fit[b] = Math.min(fit[b], k);
        }
        for (int i = 0; i < fit.length; i++) roads.get(i).width *= fit[i];
    }

    // ---- is it worth a picture?

    /** Whether the picture shows what is said, whether the way can be seen in it, and whether it is not a tangle. */
    private float trust(Route.Step s, float until) {
        // A roundabout is more than straight lines in the right direction: guessed, it says nothing sure.
        float t = s.streets != null ? 1 : turn == Route.ROUNDABOUT ? .5f : .55f;
        // Where the line really goes, against what is said.
        float ahead = Mat.clamp(until, 8, 22 * scale);
        int zero = 0, n;
        while (zero < line.size() - 1 && road.at[Math.min(zero, road.size() - 1)] < 0) zero++;
        for (n = zero; n < road.size() - 1 && road.at[n] < ahead; ) n++;
        float angle = (float) Math.toDegrees(Math.atan2(road.xy[2 * n], road.xy[2 * n + 1])), from, to;
        switch (turn) {
            case Route.LEFT: case Route.RIGHT: from = 35; to = 145; break;
            case Route.SLIGHT_LEFT: case Route.SLIGHT_RIGHT: from = 3; to = 80; break;
            case Route.SHARP_LEFT: case Route.SHARP_RIGHT: from = 85; to = 185; break;
            case Route.KEEP_LEFT: case Route.KEEP_RIGHT: case Route.STRAIGHT: from = -40; to = 60; break;
            default: from = -181; to = 181;
        }
        boolean right = turn == Route.RIGHT || turn == Route.SLIGHT_RIGHT || turn == Route.SHARP_RIGHT || turn == Route.KEEP_RIGHT;
        float is = right || turn == Route.STRAIGHT || turn == Route.ROUNDABOUT ? angle : -angle;
        if (to > 180 && is < -150) is += 360;
        float wrong = Math.max(from - is, is - to);
        if (wrong > 0) t *= Mat.clamp(1 - wrong / 40, .1f, 1);
        // The way from the car to the arrow head has to be in the picture.
        float end = Math.max(18, (turn == Route.ROUNDABOUT ? 60 : 34) * scale);
        int seen = 0, all = 0;
        for (int i = 0; i < line.size(); i++) if (line.at[i] > -15 && line.at[i] < end) {
            all++;
            if (JunctionPainter.seen(this, s, line.xy[2 * i], line.xy[2 * i + 1], line.up[i])) seen++;
        }
        t *= all == 0 ? 0 : Mat.clamp((seen / (float) all - .35f) / .4f, .1f, 1);
        int head = line.size() - 1;
        while (head > 0 && line.at[head] > this.end) head--;
        if (!JunctionPainter.seen(this, s, line.xy[2 * head], line.xy[2 * head + 1], line.up[head])) t *= .45f;
        // The way must not lie over itself: nobody can read that.
        int over = 0;
        for (int i = 0; i < line.size(); i++) for (int k = i + 1; k < line.size(); k++) {
            if (line.at[k] - line.at[i] < 25 || line.at[i] < -20 || line.at[k] > end) continue;
            if (Math.hypot(line.xy[2 * i] - line.xy[2 * k], line.xy[2 * i + 1] - line.xy[2 * k + 1]) < 5) { over++; break; }
        }
        if (over > 1) t *= .5f;
        // The next turn comes before the arrow head: the picture would show two at once.
        if (turn != Route.ROUNDABOUT && until < 12) t *= .75f;
        if (crowd > 5) t *= Mat.clamp(1 - (crowd - 5) * .07f, .6f, 1);
        return t;
    }

    /** What the picture says beyond the arrow: most at forks, large crossings and where there are many ways to go wrong. */
    private float use(Route.Step s) {
        if (JunctionPainter.signed(s)) return 1;
        if (s.lanes != null || turn == Route.ROUNDABOUT || s.from.size == Route.Way.MOTORWAY || s.onto.size == Route.Way.MOTORWAY) return .95f;
        int ways = s.streets == null ? s.others.length : arms;
        float u = ways == 0 ? .3f : ways == 1 ? .62f : ways == 2 ? .75f : .85f;
        if (ways > 0 && (turn == Route.KEEP_LEFT || turn == Route.KEEP_RIGHT || turn == Route.SLIGHT_LEFT || turn == Route.SLIGHT_RIGHT || turn == Route.SHARP_LEFT || turn == Route.SHARP_RIGHT)) u += .15f;
        if (Math.max(s.from.size, s.onto.size) >= Route.Way.MIDDLE) u += .1f;
        return Math.min(1, u);
    }

    /** Metres to the left (negative) or right of a road's middle where the car should be: in Indonesia one drives on the left. */
    private static float lane(Route.Way w, Route.Step s, boolean before) {
        boolean right = s.turn == Route.RIGHT || s.turn == Route.SHARP_RIGHT || s.turn == Route.KEEP_RIGHT || s.turn == Route.SLIGHT_RIGHT || Country.now.left && s.turn == Route.BACK || s.turn == Route.ROUNDABOUT && (Country.now.left ? s.exit > 2 : s.exit == 1);
        boolean left = !right && s.turn != Route.STRAIGHT;
        float width = Math.max(THIN_OWN, broad(w)), one = width / w.lanes;
        int own = w.oneway ? w.lanes : Math.max(1, w.lanes / 2), lane = right ? own - 1 : left ? 0 : (own - 1) / 2;
        if (before && s.lanes != null && s.lanes.split("\\|", -1).length == own) {
            boolean[] ok = Signs.right(s.lanes, s.turn);
            // The nearest of the lanes that are painted for this turn.
            for (int k = 0, best = 99; ok != null && k < ok.length; k++) if (ok[k] && Math.abs(k - lane) < best) {
                best = Math.abs(k - lane);
                own = -k - 1;
            }
            if (own < 0) lane = -own - 1;
        }
        if (!Country.now.left && !w.oneway) lane += w.lanes - Math.max(1, w.lanes / 2); // one's own half is the right one
        return w.lanes == 1 && !w.oneway ? 0 : -width / 2 + (lane + .5f) * one;
    }

    /**
     * The route's points from the turn on, back to where the car comes from or ahead, in metres east and north. It ends
     * where the route comes back to a place it was at (been): there it has turned round on the same road.
     */
    private float[][] cut(Route r, Route.Step s, int way, float most, Set<Long> been) {
        float far = Math.min(most, (way < 0 ? BEFORE : BEHIND) * scale);
        double perLat = 111_195, perLon = perLat * Math.cos(Math.toRadians(r.lat[s.index]));
        List<float[]> p = new ArrayList<>();
        for (int i = s.index; i >= 0 && i < r.size(); i += way) {
            float[] q = {(float) ((r.lon[i] - r.lon[s.index]) * perLon), (float) ((r.lat[i] - r.lat[s.index]) * perLat)};
            float gone = Math.abs(r.at[i] - s.at);
            if (i != s.index && gone <= far && !been.add(place(r.lat[i], r.lon[i])) && gone > 1) break;
            if (gone > far) {
                float[] o = p.get(p.size() - 1);
                float part = Math.abs(r.at[i] - r.at[i - way]), t = part <= 0 ? 1 : 1 - (gone - far) / part;
                p.add(new float[]{Mat.lerp(o[0], q[0], t), Mat.lerp(o[1], q[1], t)});
                break;
            }
            p.add(q);
        }
        if (p.size() < 2) p.add(new float[]{0, way * .5f});
        return p.toArray(new float[0][]);
    }

    private static List<float[]> points(float[][] half, boolean turned) {
        List<float[]> p = new ArrayList<>();
        for (int i = 0; i < half.length; i++) p.add(half[turned ? half.length - 1 - i : i]);
        return p;
    }

    private Road ray(Route.Way w) {
        double a = Math.toRadians(w.angle);
        float far = BEHIND * scale;
        List<float[]> p = new ArrayList<>();
        p.add(new float[]{-(float) Math.sin(a) * 2, -(float) Math.cos(a) * 2});
        p.add(new float[]{(float) Math.sin(a) * far, (float) Math.cos(a) * far});
        return road(p, w);
    }

    private static Road road(List<float[]> p, Route.Way w) {
        Road r = new Road();
        measure(r, round(p, 5));
        r.lanes = w.lanes;
        r.oneway = w.oneway;
        r.width = Math.max(broad(w), THIN);
        return r;
    }

    /** Rounds the corners off, beginning so many metres before each, and puts a point on every few metres. */
    private static List<float[]> round(List<float[]> p, float corner) {
        List<float[]> soft = new ArrayList<>();
        soft.add(p.get(0));
        for (int i = 1; i < p.size() - 1; i++) {
            float[] a = p.get(i - 1), b = p.get(i), c = p.get(i + 1);
            float ab = (float) Math.hypot(b[0] - a[0], b[1] - a[1]), bc = (float) Math.hypot(c[0] - b[0], c[1] - b[1]);
            if (ab < .01f || bc < .01f) continue;
            float u = Math.min(corner, ab / 2) / ab, v = Math.min(corner, bc / 2) / bc;
            float[] from = {Mat.lerp(b[0], a[0], u), Mat.lerp(b[1], a[1], u)}, to = {Mat.lerp(b[0], c[0], v), Mat.lerp(b[1], c[1], v)};
            for (int k = 0; k <= 6; k++) {
                float t = k / 6f, x = Mat.lerp(Mat.lerp(from[0], b[0], t), Mat.lerp(b[0], to[0], t), t), y = Mat.lerp(Mat.lerp(from[1], b[1], t), Mat.lerp(b[1], to[1], t), t);
                soft.add(new float[]{x, y, up(b)});
            }
        }
        soft.add(p.get(p.size() - 1));
        List<float[]> fine = new ArrayList<>();
        fine.add(soft.get(0));
        for (int i = 1; i < soft.size(); i++) {
            float[] a = soft.get(i - 1), b = soft.get(i);
            float d = (float) Math.hypot(b[0] - a[0], b[1] - a[1]);
            if (d < .3f && i < soft.size() - 1) continue;
            int n = Math.max(1, (int) Math.ceil(d / POINT));
            for (int k = 1; k <= n; k++) fine.add(new float[]{Mat.lerp(a[0], b[0], k / (float) n), Mat.lerp(a[1], b[1], k / (float) n), Mat.lerp(up(a), up(b), k / (float) n)});
        }
        return fine;
    }

    private static float up(float[] p) { return p.length > 2 ? p[2] : 0; }

    /** Fills in the points, and the metres at each, counted from the one nearest to the turn. */
    private static void measure(Road r, List<float[]> p) {
        int n = p.size(), mid = 0;
        r.xy = new float[2 * n];
        r.at = new float[n];
        r.up = new float[n];
        for (int i = 0; i < n; i++) {
            r.up[i] = up(p.get(i));
            r.xy[2 * i] = p.get(i)[0];
            r.xy[2 * i + 1] = p.get(i)[1];
            if (i > 0) r.at[i] = r.at[i - 1] + (float) Math.hypot(r.xy[2 * i] - r.xy[2 * i - 2], r.xy[2 * i + 1] - r.xy[2 * i - 1]);
            if (Math.hypot(p.get(i)[0], p.get(i)[1]) < Math.hypot(p.get(mid)[0], p.get(mid)[1])) mid = i;
        }
        float zero = r.at[mid];
        for (int i = 0; i < n; i++) r.at[i] -= zero;
        float[] dir = new float[2 * n];
        for (int i = 0; i < n; i++) System.arraycopy(along(r, i), 0, dir, 2 * i, 2);
        r.dir = dir;
    }

    private static int side(Route.Step s) { return s.turn == Route.KEEP_LEFT || s.turn == Route.SLIGHT_LEFT ? -1 : s.turn == Route.STRAIGHT ? 0 : 1; }

    /** The same road on another line. */
    private static Road again(Road r, List<float[]> p) {
        measure(r, p);
        return r;
    }

    /** The line beside a road, that many metres to the right before the turn and after it. leave: on a ramp, that much further at first, if before is not a number. */
    private List<float[]> beside(Road r, float before, float leave, float after) {
        List<float[]> p = new ArrayList<>();
        float half = 14 * scale;
        for (int i = 0; i < r.size(); i++) {
            float off = Mat.lerp(before, after, Mat.smooth(Mat.clamp((r.at[i] + half) / (2 * half), 0, 1)));
            if (leave != 0) off = r.at[i] < 0 && before == before ? before : Mat.lerp(before == before ? before : after + leave, after, Mat.smooth(Mat.clamp(r.at[i] / leaving, 0, 1)));
            float[] d = along(r, i);
            p.add(new float[]{r.xy[2 * i] + d[1] * off, r.xy[2 * i + 1] - d[0] * off, r.up[i]});
        }
        return p;
    }

    /** Direction of a road at its i-th point, as a vector of length 1. */
    static float[] along(Road r, int i) {
        int a = Math.max(0, i - 1), b = Math.min(r.size() - 1, i + 1);
        float x = r.xy[2 * b] - r.xy[2 * a], y = r.xy[2 * b + 1] - r.xy[2 * a + 1], l = Math.max(1e-4f, (float) Math.hypot(x, y));
        return new float[]{x / l, y / l};
    }
}
