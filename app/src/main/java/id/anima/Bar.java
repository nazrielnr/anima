package id.anima;

/**
 * Where everything in the status bar stands. From the left: clock, date and the row of open views; then weather and connections, which end at the edge between
 * the map or an app and the car, or begin behind it where there is no room for them; then the car's fuel. It is worked out for where all is going to rest, not for where the
 * edge happens to be now: so each thing moves straight to its place, in one direction, and none runs into another. No Android classes, so the PC can test it.
 */
final class Bar {
    static final float MARGIN = 24, FUEL = 88, AIR = 30;
    /** With the car over the whole screen; before the edge, also where the fuel would lie on it; behind it; and with no car. */
    private static final int ALONE = 0, BEFORE = 1, TIGHT = 2, BEHIND = 3, FULL = 4;
    /** The date comes back, and weather and connections go back before the edge, only with a little more room than they need: or they would flicker while it is pulled. */
    private static final float SPARE = 16;

    /** How wide the screen is; where the clock ends; how wide the date is, the row when all has come to rest, the weather and the connections; where the lamps and the lever begin. */
    float width, clock, date, row, weather, links, last;
    /** Where the edge rests; whether it is seen, and whether there is nothing but the map and apps. */
    float line;
    boolean parted, full;
    /** Nothing is open whose sign would need the place of the date. */
    boolean calm;

    /** How far the date is there; and what goes one after the other where there is no room at all: the weather, the fuel, the connections. */
    float dated, sky = 1, tank = 1, net = 1;
    /** How wide weather and connections are now and will be; where they may end at most. */
    private float group, will, most, end;
    private float at, off;
    private int mode = -1;
    private boolean wants;

    /** How much would be left between the row and these with so much of them. */
    private float room(float group, float fuel) { return last - AIR - fuel - 2 * MARGIN - group - clock - row; }

    /** What there is room for. True as long as something comes or goes. */
    private boolean fit(float k) {
        boolean s = room(links + weather, FUEL) >= (sky == 1 ? 0 : SPARE), t = s || room(links, FUEL) >= (tank == 1 ? 0 : SPARE), n = t || room(links, 0) >= (net == 1 ? 0 : SPARE);
        float a = sky, b = tank, c = net;
        sky = near(sky, s, k);
        tank = near(tank, t, k);
        net = near(net, n, k);
        group = links * net + weather * sky;
        will = (n ? links : 0) + (s ? weather : 0);
        most = last - AIR - FUEL * tank - MARGIN;
        end = last - AIR - (t ? FUEL : 0) - MARGIN;
        return a != sky || b != tank || c != net;
    }

    private static float near(float v, boolean on, float k) {
        float to = on ? 1 : 0;
        return Math.abs(to - v) < .004f ? to : v + (to - v) * k;
    }

    private float target(int m) { return target(m, group, most); }

    private float target(int m, float group, float most) {
        switch (m) {
            case ALONE: return Math.min(width * 2 / 3f, most);
            case BEFORE: return Math.min(line, most);
            case TIGHT: return Math.min(most, line - 3 * MARGIN - FUEL);
            case BEHIND: return Math.min(line + 2 * MARGIN + group, most);
            default: return most;
        }
    }

    private int mode() {
        if (full) return FULL;
        if (!parted) return ALONE;
        int before = line > end + MARGIN ? TIGHT : BEFORE;
        return target(before, will, end) - MARGIN - will < clock + row + (mode == BEHIND ? SPARE : 0) && line + 2 * MARGIN + will <= end ? BEHIND : before;
    }

    /** Everything goes the part k of its way. True as long as something moves. */
    boolean step(float k) {
        if (mode < 0) k = 1;
        boolean moves = fit(k);
        int m = mode();
        if (mode < 0) {
            mode = m;
        }
        if (m != mode) { // from where it is now; while only the edge moves, it goes along with it exactly
            off = at - target(m);
            mode = m;
        }
        wants = calm && date > 0 && m != BEHIND && target(m, will, end) - MARGIN - will - clock - row - date >= (wants ? 0 : SPARE);
        float before = off, was = dated;
        off = Math.abs(off) < .5f ? 0 : off * (1 - k);
        dated = near(dated, wants, k);
        at = target(m) + off;
        return moves || off != before || dated != was;
    }

    /** Where the row begins. */
    float row() { return clock + dated * date; }

    /** Where weather and connections begin, never over the row, which ends at end now. */
    float group(float end) { return Math.max(end, at - MARGIN - group); }

    /** Where the car's own things begin, behind those. */
    float car(float end) { return Math.max(group(end) + group + AIR * net, at + MARGIN); }

    /** Where weather and connections end. */
    float groupEnd(float end) { return group(end) + group; }
}
