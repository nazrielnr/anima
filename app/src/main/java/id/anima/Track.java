package id.anima;

/**
 * Where the car is at this moment. The unit's GPS says where it was about three seconds ago (measured on the road, see
 * docs/SENSORS.md): 40 m too far back at 50 km/h. How the car has gone on since then is known from its own speed and
 * steering wheel, and they also carry the place through a tunnel. No Android classes, so the PC can test it with recordings.
 */
final class Track {
    /** How late the places, speeds and directions of the unit's GPS are. */
    static final int LATE_MS = 2900;
    /** The car speaks several times a second; after this long without a word nothing can be said here. */
    private static final int SILENT_MS = 1500;
    /** The way behind: so many places, at least so far apart in time. It has to reach back further than LATE_MS. */
    private static final int KEPT = 64, EACH_MS = 90;
    /** What each new GPS place changes: little, for the unit's GPS wanders by 30 m within a minute, while speed and steering wheel go wrong by one or two metres in a hundred. */
    private static final float PULL = .08f, TURN = .15f;
    /** And each word from the map about the road under the car; more metres to the side than that are not believed. */
    private static final float ROAD = .3f, BESIDE = 40;
    /** How fast it learns where the steering wheel stands when the car goes straight, only on straight roads (degrees of the wheel, km/h), and how far off that can be. */
    private static final float LEARN = .008f, STRAIGHT = 12, FAST = 25, MOST_ZERO = 5;
    /** Metres and degrees that cannot be a mistake of the steering wheel; seen so many times in a row, GPS is right and the way was wrong. */
    private static final float AWAY = 60, ASTRAY = 60;
    private static final int STRIKES = 4;
    /** With a poor signal GPS also says a wrong speed: off by so many km/h, its place counts half. */
    private static final float DOUBT = 6;
    /** Below this many km/h GPS does not know the direction. */
    private static final float DIRECTED = 10;
    /** Metres that can be driven without GPS before the place means nothing any more. */
    private static final float BLIND = 2500;
    private static final double PER_LAT = 111_195;

    /** What at() has found: the place, the direction in which the car points, its speed (backwards too), and metres driven since GPS was last heard. */
    double lat, lon;
    float heading, kmh, blind;

    private final long[] t = new long[KEPT];
    private final double[] x = new double[KEPT], y = new double[KEPT];
    /** Radians, clockwise from north, not wrapped. */
    private final double[] h = new double[KEPT];
    /** The latest place, and how many there are. */
    private int top = -1, count;
    private double lat0, lon0, perLon, nowX, nowY, nowH;
    private long nowAt, carAt = -SILENT_MS;
    private float steering;
    /** What the steering wheel says when the car goes straight. It stays when the rest is forgotten. */
    private double zero;
    private int strikes;
    /** The way lies on the map; until then only its shape is known. */
    private boolean set;

    /** News from the car. forward: km/h, below 0 in reverse; left: degrees of the steering wheel. */
    void car(float forward, float left, long now) {
        if (now - carAt > SILENT_MS) {
            set = false;
            count = strikes = 0;
            blind = 0;
            nowAt = now;
        } else go(now);
        kmh = forward;
        steering = left;
        carAt = now;
        keep(now);
    }

    /** On with the speed and steering last heard. */
    private void go(long now) {
        double dt = (now - nowAt) / 1000.;
        if (dt <= 0) return;
        nowAt = now;
        double metres = kmh / 3.6 * dt, turn = -metres * Math.tan(Math.toRadians((steering - zero) / Vehicle.now.steering)) / Vehicle.now.wheelbase;
        nowX += metres * Math.sin(nowH + turn / 2);
        nowY += metres * Math.cos(nowH + turn / 2);
        nowH += turn;
        blind += Math.abs(metres);
    }

    private void keep(long now) {
        if (count > 0 && now - t[top] < EACH_MS) return;
        top = (top + 1) % KEPT;
        count = Math.min(count + 1, KEPT);
        t[top] = now;
        x[top] = nowX;
        y[top] = nowY;
        h[top] = nowH;
    }

    /** News from GPS. bearing: compass direction, below 0 if unknown. */
    void gps(double atLat, double atLon, float speed, float bearing, long now) {
        if (now - carAt > SILENT_MS) return;
        go(now);
        // Where the car was by its own account when GPS saw it there.
        long then = now - LATE_MS;
        int b = top, a = -1;
        for (int i = 1; i < count && a < 0; i++) {
            int k = Math.floorMod(top - i, KEPT);
            if (t[k] <= then) a = k;
            else b = k;
        }
        if (a < 0) return; // it has not been listened to for long enough
        double k = (then - t[a]) / (double) (t[b] - t[a]), px = x[a] + (x[b] - x[a]) * k, py = y[a] + (y[b] - y[a]) * k, ph = h[a] + (h[b] - h[a]) * k;
        boolean directed = bearing >= 0 && speed > DIRECTED && kmh > 1 && Math.hypot(nowX - px, nowY - py) > 4;
        double wrong = directed ? Math.IEEEremainder(Math.toRadians(bearing) - ph, 2 * Math.PI) : 0;
        if (!set) {
            if (!directed) return;
            lat0 = atLat;
            lon0 = atLon;
            perLon = PER_LAT * Math.cos(Math.toRadians(atLat));
            set = true;
            blind = 0;
            move(px, py, wrong, -px, -py);
            return;
        }
        double east = (atLon - lon0) * perLon - px, north = (atLat - lat0) * PER_LAT - py, off = Math.hypot(east, north);
        blind = 0;
        if (off > AWAY || Math.abs(wrong) > Math.toRadians(ASTRAY)) {
            if (++strikes < STRIKES) return;
            if (!directed) return; // it stands: GPS under a roof
            strikes = 0;
            move(px, py, wrong, east, north);
            return;
        }
        strikes = 0;
        // A car that stands does not move, whatever GPS says.
        if (Math.abs(kmh) < 1 && Math.hypot(nowX - px, nowY - py) < 1) return;
        double drove = Math.hypot(x[b] - x[a], y[b] - y[a]) / (t[b] - t[a]) * 3600, trust = 1 / (1 + Math.pow((speed - drove) / DOUBT, 2));
        if (directed && kmh > FAST && Math.abs(steering) < STRAIGHT) zero = Math.max(-MOST_ZERO, Math.min(MOST_ZERO, zero + LEARN * trust * Math.toDegrees(wrong) * Vehicle.now.steering * Vehicle.now.wheelbase / (kmh / 3.6)));
        move(px, py, wrong * TURN * trust, east * PULL * trust, north * PULL * trust);
    }

    /** Turns the whole way around a place on it and shifts it. */
    private void move(double px, double py, double turn, double east, double north) {
        double c = Math.cos(turn), s = Math.sin(turn);
        for (int i = 0; i < count; i++) {
            int k = Math.floorMod(top - i, KEPT);
            double dx = x[k] - px, dy = y[k] - py;
            x[k] = px + dx * c + dy * s + east;
            y[k] = py - dx * s + dy * c + north;
            h[k] += turn;
        }
        double dx = nowX - px, dy = nowY - py;
        nowX = px + dx * c + dy * s + east;
        nowY = py - dx * s + dy * c + north;
        nowH += turn;
    }

    /**
     * What the map says: metres to the east and north from the last place to the line of the road on which the car surely is.
     * Only to the side: how far along it the car is the map does not know. Returns what of it is left.
     */
    float[] road(float east, float north) {
        double c = Math.cos(nowH), s = Math.sin(nowH), right = east * c - north * s;
        if (!set || Math.abs(kmh) < 5 || Math.abs(right) > BESIDE) return new float[]{east, north};
        double e = right * c * ROAD, n = -right * s * ROAD;
        move(0, 0, 0, e, n);
        return new float[]{(float) (east - e), (float) (north - n)};
    }

    /** Works out lat, lon and heading for this moment; false if the car or GPS has not said enough for it. */
    boolean at(long now) {
        if (!set || now - carAt > SILENT_MS || blind > BLIND) return false;
        go(now);
        lat = lat0 + nowY / PER_LAT;
        lon = lon0 + nowX / perLon;
        heading = (float) ((Math.toDegrees(nowH) % 360 + 360) % 360);
        return true;
    }
}
