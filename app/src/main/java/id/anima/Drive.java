package id.anima;

/**
 * A made up drive along a route: speeds up and brakes like a calm driver, slows down for bends, waits at red
 * lights, indicates, and stops at the end. No Android classes, so the PC can test it.
 */
final class Drive {
    /** Metres between two entries of the speed limits. */
    private static final float EACH = 4;
    /** m/s²: setting off, braking ahead of what is known, and what a bend may pull to the side. */
    private static final float PULL = 1.9f, BRAKES = 1.6f, SIDE = 2.1f;
    private static final float SLOWEST = 3.2f, FASTEST = 100 / 3.6f, LIGHT_BEFORE = 14, LIGHTS_APART = 300;
    private static final float[] GEARS = {4.58f, 2.96f, 1.91f, 1.45f, 1, .75f};
    private static final float AXLE = 3.53f, TYRE = 2.07f, IDLE = 760;
    /** Seconds that an indicator is lit, and then dark. */
    private static final float BLINK = .37f;

    final Route route;
    /** Metres driven, m/s, m/s². */
    float at, v, a;
    /** Of the steering wheel, left is positive. */
    float steering;
    int rpm = (int) IDLE;
    boolean left, right, brake;
    /** Stands at the end. */
    boolean over;
    /** How many red lights there are, and seconds left at the one where the car stands. */
    int lights;
    float waits;

    private final float[] limit, stop, wait;
    private int next, step, gear;
    private float end, blink;
    /** Side of the indicator: -1 left, 1 right. */
    private int side;
    private final Bends bends;

    Drive(Route r) {
        route = r;
        end = r.length();
        double[] heading = new double[r.size()];
        for (int i = 0; i < heading.length - 1; i++) heading[i] = i > 0 && r.at[i + 1] - r.at[i] < .3f ? heading[i - 1] : Math.toRadians(Route.bearing(r.lat[i], r.lon[i], r.lat[i + 1], r.lon[i + 1]));
        bends = new Bends(r.at, heading, heading.length);
        limit = new float[(int) (end / EACH) + 2];
        for (int i = 0; i < limit.length; i++) {
            float m = i * EACH, from = Math.max(0, m - 80), to = Math.min(end, m + 80), t = r.upTo(r.time, to) - r.upTo(r.time, from);
            float road = t <= 0 ? 8 : (to - from) / t, bend = Math.abs(bend(m));
            limit[i] = Math.min(Mat.clamp(road, 6, FASTEST), bend < 1e-4f ? FASTEST : Math.max(SLOWEST, (float) Math.sqrt(SIDE / bend)));
        }
        for (int i = limit.length - 2; i >= 0; i--) limit[i] = Math.min(limit[i], (float) Math.sqrt(limit[i + 1] * limit[i + 1] + 2 * BRAKES * EACH));
        stop = new float[r.steps.length];
        wait = new float[r.steps.length];
        float before = 0;
        for (Route.Step s : r.steps) {
            float m = s.at - LIGHT_BEFORE;
            if (!light(s) || m - before < LIGHTS_APART || end - m < LIGHTS_APART / 2) continue;
            stop[lights] = before = m;
            wait[lights] = 5 + lights * 3 % 5;
            lights++;
        }
    }

    /** Whether large roads meet there, so that there may be a traffic light. */
    private static boolean light(Route.Step s) {
        if (s.turn == Route.ARRIVE || s.turn == Route.ROUNDABOUT || s.from.link || s.from.size == Route.Way.SMALL || s.from.size == Route.Way.MOTORWAY) return false;
        for (Route.Way w : s.others) if (!w.link && w.size >= Route.Way.MIDDLE) return true;
        return false;
    }

    /** The way was given up: comes to a stand as soon as it is comfortable. */
    void giveUp() {
        end = Math.min(end, at + v * v / (2 * BRAKES) + 2);
        side = 0;
    }

    /** The gear, 1 to 6. */
    int gear() { return gear + 1; }

    void step(float dt) {
        if (over) return;
        float before = v, to = limit[Math.min((int) ((at + v * .4f) / EACH), limit.length - 1)];
        float gap = (next < lights ? Math.min(stop[next], end) : end) - at;
        if (waits > 0) {
            waits -= dt;
            to = 0;
            if (waits <= 0) next++;
        } else {
            to = Math.min(to, (float) Math.sqrt(2 * BRAKES * Math.max(0, gap - .4f)));
            if (gap < 1 && v < 1) {
                to = 0;
                if (v == 0 && end - at < 1) over = true;
                else if (v == 0) waits = wait[next];
            }
        }
        float pull = PULL * Mat.clamp(1.25f - v / 32, .3f, 1);
        v = Mat.clamp(to, v - 3.4f * dt, v + pull * dt);
        if (to > 0 && v < .3f) v = .3f; // the last bit to the line, not slower and slower
        at = Math.min(route.length(), at + (before + v) / 2 * dt);
        a += ((v - before) / dt - a) * (1 - (float) Math.exp(-dt * 6));
        brake = v < .1f || a < -.55f;

        float wheel = v < .1f ? steering : (float) -Math.toDegrees(Math.atan(bend(at + 1) * Vehicle.now.wheelbase)) * Vehicle.now.steering;
        steering += (Mat.clamp(wheel, -520, 520) - steering) * (1 - (float) Math.exp(-dt * 5));
        indicate(dt);

        float turns = v / TYRE * 60 * AXLE;
        while (gear < GEARS.length - 1 && turns * GEARS[gear] > (a > .8f ? 2500 : 1950)) gear++;
        while (gear > 0 && turns * GEARS[gear] < 1150) gear--;
        rpm = (int) Math.max(IDLE, turns * GEARS[gear]);
    }

    private void indicate(float dt) {
        while (step < route.steps.length - 1 && route.steps[step].at + 7 < at) step++;
        Route.Step s = route.steps[step];
        int want = over || end < route.length() || s.at - at > Math.max(45, v * 5) ? 0 : side(s.turn);
        if (want != side) {
            side = want;
            blink = 0;
        } else blink = (blink + dt) % (2 * BLINK);
        left = side < 0 && blink < BLINK;
        right = side > 0 && blink < BLINK;
    }

    static int side(int turn) {
        switch (turn) {
            case Route.LEFT: case Route.SLIGHT_LEFT: case Route.SHARP_LEFT: case Route.KEEP_LEFT: case Route.ARRIVE: return -1; // it parks at the left
            case Route.RIGHT: case Route.SLIGHT_RIGHT: case Route.SHARP_RIGHT: case Route.KEEP_RIGHT: case Route.BACK: return 1;
            default: return 0;
        }
    }

    /** Latitude and longitude at so many metres. */
    void place(float metres, double[] out) {
        metres = Mat.clamp(metres, 0, route.length());
        int i = Math.min(route.before(metres), route.size() - 2);
        float part = route.at[i + 1] - route.at[i], k = part <= 0 ? 0 : (metres - route.at[i]) / part;
        out[0] = route.lat[i] + (route.lat[i + 1] - route.lat[i]) * k;
        out[1] = route.lon[i] + (route.lon[i + 1] - route.lon[i]) * k;
    }

    /** Compass direction of the road there. */
    float heading(float metres) {
        double h = Math.toDegrees(bends.heading(Mat.clamp(metres, 0, route.length()))) % 360;
        return (float) (h < 0 ? h + 360 : h);
    }

    /** How much the road turns there, 1 / metres, right is positive. */
    float bend(float metres) { return bends.bend(metres); }
}
