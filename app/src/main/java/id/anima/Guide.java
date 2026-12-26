package id.anima;

/**
 * Follows the car along a route: where on it the car is, which turn comes next, when to speak, and
 * whether the car has left it. Fed about once a second. No Android classes, so the PC can test it.
 */
final class Guide {
    /** What update() found, as bits. */
    static final int SPEAK = 1, OFF = 2, ARRIVED = 4;
    /** How near the turn is that has to be spoken about. */
    static final int FAR = 1, NEAR = 2, NOW = 3;

    private static final float REACH = 30, WRONG_WAY = 45;

    final Route route;
    /** Metres driven on the route, and the place on its line that belongs to it. */
    float done;
    double lat, lon;
    float bearing;
    /** The turn ahead, as an index into route.steps, and which of FAR, NEAR, NOW to speak. */
    int step, spoken;
    /** Metres from the line at the last update. */
    float aside;

    private int strikes;
    // best match of the last search
    private float bestAt, bestAside, bestCost;
    private int bestSegment;

    Guide(Route r) {
        route = r;
        lat = r.lat[0];
        lon = r.lon[0];
        bearing = Route.bearing(r.lat[0], r.lon[0], r.lat[1], r.lon[1]);
        skipPassed();
    }

    boolean onRoute() { return strikes == 0; }
    float toTurn() { return Math.max(0, route.steps[step].at - done); }
    float left() { return Math.max(0, route.length() - done); }
    float secondsLeft() { return Math.max(0, route.seconds() - route.upTo(route.time, done)); }

    /** heading below 0 and accuracy 0 mean unknown. */
    int update(double atLat, double atLon, float heading, float kmh, float accuracy) {
        float reach = REACH + Mat.clamp(accuracy, 0, 30);
        if (kmh < 8) heading = -1; // standing, the compass direction of GPS means nothing
        search(atLat, atLon, heading, done - 60, done + 300 + kmh * 6);
        // Not near: perhaps the driver took a short cut and is further along already.
        if (bestAside > reach) search(atLat, atLon, heading, done - 200, Float.MAX_VALUE);
        aside = bestAside;
        if (bestAside > reach || heading >= 0 && bestCost >= bestAside + WRONG_WAY) {
            if (kmh >= 8) strikes++;
            return strikes >= 3 ? OFF : 0;
        }
        strikes = 0;
        done = bestAt;
        int s = bestSegment;
        float part = route.at[s + 1] - route.at[s], k = part <= 0 ? 0 : (done - route.at[s]) / part;
        lat = route.lat[s] + (route.lat[s + 1] - route.lat[s]) * k;
        lon = route.lon[s] + (route.lon[s + 1] - route.lon[s]) * k;
        bearing = direction(s);
        int before = step;
        skipPassed();
        if (step != before) spoken = 0;
        if (left() < 25 || left() < 70 && kmh < 3) return ARRIVED;
        int now = due(toTurn(), kmh);
        if (now > spoken) {
            spoken = now;
            return SPEAK;
        }
        return 0;
    }

    /** 0 while the turn is too far away to speak about it. */
    static int due(float metres, float kmh) {
        float v = kmh / 3.6f;
        if (metres < Mat.clamp(v * 4, 25, 75)) return NOW;
        if (metres < Mat.clamp(v * 13, 110, 330)) return NEAR;
        return metres < (kmh > 70 ? 1050 : 520) ? FAR : 0;
    }

    private void skipPassed() {
        while (step < route.steps.length - 1 && route.steps[step].at + 6 < done) step++;
    }

    /** Direction of the line, looking a little ahead so that it turns softly at corners. */
    private float direction(int segment) {
        int to = segment + 1;
        while (to < route.size() - 1 && route.at[to] - done < 12) to++;
        return Route.bearing(lat, lon, route.lat[to], route.lon[to]);
    }

    private void search(double atLat, double atLon, float heading, float from, float to) {
        double perLat = 111_195, perLon = perLat * Math.cos(Math.toRadians(atLat));
        bestCost = bestAside = Float.MAX_VALUE;
        for (int i = route.before(Math.max(0, from)); i < route.size() - 1 && route.at[i] <= to; i++) {
            double ax = (route.lon[i] - atLon) * perLon, ay = (route.lat[i] - atLat) * perLat;
            double bx = (route.lon[i + 1] - atLon) * perLon, by = (route.lat[i + 1] - atLat) * perLat;
            double dx = bx - ax, dy = by - ay, length = dx * dx + dy * dy;
            double k = length == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / length));
            float off = (float) Math.hypot(ax + dx * k, ay + dy * k), cost = off;
            if (heading >= 0 && length > 0) {
                float line = (float) Math.toDegrees(Math.atan2(dx, dy));
                if (Math.abs(turnBetween(line, heading)) > 75) cost += WRONG_WAY;
            }
            if (cost < bestCost) {
                bestCost = cost;
                bestAside = off;
                bestSegment = i;
                bestAt = route.at[i] + (route.at[i + 1] - route.at[i]) * (float) k;
            }
        }
    }

    /** Degrees from one compass direction to another, -180 to 180, right is positive. */
    static float turnBetween(float from, float to) { return ((to - from) % 360 + 540) % 360 - 180; }
}