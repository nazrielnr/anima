package id.anima;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Puts the real road signs on the turns of a route: places, road numbers, exits and lane arrows, from
 * the packs of the countries (see tools/countries.py). They are read once per route and nothing of
 * them is kept, so it works without a network. What is not in the file stays empty. No Android classes.
 */
final class Signs {
    /** Metres: how exactly a point has to lie on another, how far before a turn the lane arrows may end, how far behind it the sign's road may begin. */
    private static final float SAME = 1.6f, BEFORE = 45, BEHIND = 350, HERE = 12;
    private static final double CELL = 2e-4;

    /** A point of the route near a turn. */
    private static final class Spot {
        final Route.Step step;
        final int index;
        /** Metres behind the turn. */
        final float behind;
        Spot(Route.Step s, int i, float behind) { step = s; index = i; this.behind = behind; }
    }

    private final Route route;
    private final Map<Long, List<Spot>> near = new HashMap<>();
    /** Metres behind the turn at which the best sign and lanes so far were found. */
    private final Map<Route.Step, Float> signAt = new HashMap<>(), lanesAt = new HashMap<>();

    private Signs(Route r) {
        route = r;
        for (int k = 0; k < r.steps.length - 1; k++) {
            Route.Step s = r.steps[k];
            float to = Math.min(BEHIND, r.steps[k + 1].at - s.at - 1), from = Math.min(BEFORE, k == 0 ? BEFORE : (s.at - r.steps[k - 1].at) / 2);
            int i = s.index;
            while (i > 0 && s.at - r.at[i - 1] <= from) i--;
            for (; i < r.size() - 1 && (i <= s.index || r.at[i] - s.at <= to); i++) add(new Spot(s, i, r.at[i] - s.at));
        }
    }

    static void fill(Route r, java.io.File packs) {
        java.util.Set<Long> cells = new java.util.HashSet<>();
        for (Route.Step s : r.steps) cells.addAll(Atlas.cells(r.lat[s.index], r.lon[s.index], .005));
        Atlas.read(packs, Atlas.SIGNS, cells, new Signs(r)::line);
    }

    private static long cell(double lat, double lon) { return Math.round(lat / CELL) * 10_000_000L + Math.round(lon / CELL); }

    private void add(Spot s) {
        double lat = route.lat[s.index], lon = route.lon[s.index];
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) near.computeIfAbsent(cell(lat + y * CELL, lon + x * CELL), k -> new ArrayList<>()).add(s);
    }

    private void line(String line) {
        // Most lines are far away: look at the place before taking the line apart.
        int a = line.indexOf('\t', 2), b = line.indexOf('\t', a + 1);
        double lat = Integer.parseInt(line.substring(2, a)) / 1e6, lon = Integer.parseInt(line.substring(a + 1, b)) / 1e6;
        List<Spot> spots = near.get(cell(lat, lon));
        if (spots == null) return;
        String[] f = line.split("\t", -1);
        for (Spot s : spots) {
            double away = Route.distance(lat, lon, route.lat[s.index], route.lon[s.index]);
            if (away > HERE) continue;
            if (f[0].equals("J")) {
                if (s.index != s.step.index || s.step.exitName != null || s.step.exitNumber != null) continue;
                s.step.exitNumber = f[3].isEmpty() ? null : f[3];
                s.step.exitName = f[4].isEmpty() ? null : f[4];
                continue;
            }
            if (away > SAME) continue;
            double lat2 = Integer.parseInt(f[3]) / 1e6, lon2 = Integer.parseInt(f[4]) / 1e6;
            if (f[0].equals("L")) {
                Float best = lanesAt.get(s.step);
                if (s.behind > .5f || !along(lat2, lon2, s.index, -1) || best != null && best >= s.behind) continue;
                lanesAt.put(s.step, s.behind);
                s.step.lanes = f[5];
            } else if (s.behind > -.5f && along(lat2, lon2, s.index, 1)) {
                Float best = signAt.get(s.step);
                if (best != null && best <= s.behind) continue;
                signAt.put(s.step, s.behind);
                s.step.sign = sign(f);
                if (!f[5].isEmpty()) s.step.exitNumber = f[5];
            } else if (Math.abs(s.behind) < .5f && s.step.otherSign == null) s.step.otherSign = sign(f);
        }
    }

    /** Whether the route goes from its point i over a place, forwards or backwards. */
    private boolean along(double lat, double lon, int i, int way) {
        double far = Route.distance(route.lat[i], route.lon[i], lat, lon), gone = 0;
        for (int j = i; j + way >= 0 && j + way < route.size() && gone <= far + 5; j += way) {
            if (Route.aside(lat, lon, route.lat[j], route.lon[j], route.lat[j + way], route.lon[j + way]) < SAME) return true;
            gone += Math.abs(route.at[j + way] - route.at[j]);
        }
        return false;
    }

    static Route.Sign sign(String[] f) {
        Route.Sign s = new Route.Sign();
        s.roads = f[6].isEmpty() ? new String[0] : f[6].split(";");
        s.places = f[7].split(";");
        return s;
    }

    /** Which lanes lead the way of the turn, or null when the paint does not say so. */
    static boolean[] right(String lanes, int turn) {
        String[] lane = lanes.split("\\|", -1);
        boolean[] ok = new boolean[lane.length];
        boolean left = turn == Route.LEFT || turn == Route.SLIGHT_LEFT || turn == Route.SHARP_LEFT || turn == Route.KEEP_LEFT;
        boolean right = turn == Route.RIGHT || turn == Route.SLIGHT_RIGHT || turn == Route.SHARP_RIGHT || turn == Route.KEEP_RIGHT;
        boolean any = false;
        for (int i = 0; i < lane.length; i++) for (String way : lane[i].split(";")) {
            boolean fits = left ? way.endsWith("left") : right ? way.endsWith("right") : turn == Route.BACK ? way.equals("reverse") : way.equals("through") || way.isEmpty() || way.equals("none");
            any |= ok[i] |= fits;
        }
        return any ? ok : null;
    }
}
