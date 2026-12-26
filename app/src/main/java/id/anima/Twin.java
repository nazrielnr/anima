package id.anima;

import java.util.List;

/**
 * The road is worked out for traffic that keeps to the left. Where it keeps to the right, the whole map is turned into its mirror picture on the
 * way in, and what is drawn is turned back on the way out: so there is one set of rules for both. In the mirror every longitude has the other sign.
 */
final class Twin {
    private Twin() { }

    static void turn(List<Route.Street> all) {
        for (Route.Street s : all) for (int i = 0; i < s.lon.length; i++) s.lon[i] = -s.lon[i];
    }

    /** Only the shape of the route, which is all that Lanes wants of it. */
    static Route of(Route r) {
        Route t = new Route();
        t.lat = r.lat;
        t.lon = new double[r.lon.length];
        for (int i = 0; i < t.lon.length; i++) t.lon[i] = -r.lon[i];
        t.at = r.at;
        t.time = r.time;
        t.energy = r.energy;
        t.steps = r.steps;
        t.toll = r.toll;
        return t;
    }

    static float heading(float h) { return h < 0 ? h : (360 - h) % 360; }

    /** The camera of the car for the mirrored road: what is at its right comes to the left. */
    static void camera(float[] from, float[] to) { for (int i = 0; i < 16; i++) to[i] = i / 4 == 2 ? -from[i] : from[i]; }

    /** The number at this place of a line with the other sign. */
    static void number(String[] line, int at) { line[at] = line[at].startsWith("-") ? line[at].substring(1) : line[at].equals("0") ? "0" : "-" + line[at]; }
}
