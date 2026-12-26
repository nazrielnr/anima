package id.anima;

/**
 * Finds out from the car's speed, its steering wheel and the head unit's shock sensor that something has happened which is worth
 * keeping. The limits are far from what an ordinary drive reaches: on the drives recorded on 24 Dec 2026, which went up to 52 km/h,
 * the car never slowed down by more than 1.8 m/s² over a second, nor went round a bend with more than 2.1. No Android classes, so the PC can test it.
 */
final class Shocks {
    static final int NOTHING = -1;
    /** Metres per second squared: slowing down over a second; no brakes can do that much in half a second; to the side. */
    static final float BRAKES = 3.6f, HITS = 11, SWERVES = 4;
    /** So fast it has to be for them, km/h: a car that is being parked may jerk. */
    private static final float BRAKES_FROM = 15, SWERVES_FROM = 25;
    /** What the sensor has to feel beyond the earth's pull: along the road, and in any direction, where potholes are felt most. */
    static final float ALONG = 1.5f * 9.81f, ANY = 2.5f * 9.81f;
    /** The same event again within this time is still the same one. */
    static final long SAME_MS = 15_000;
    /** The car tells its speed every half second. */
    private static final int KEPT = 3;

    private final float[] speed = new float[KEPT];
    private final long[] speedAt = new long[KEPT];
    private int speeds;
    private long wideSince = -1;
    /** The earth's pull as the sensor feels it, slowly followed. */
    private float gx, gy, gz;
    private int felt;
    private long feltAt;
    /** The strongest that was felt since it was last asked for, in g. */
    private float most;
    private int lastKind = NOTHING;
    private long lastAt;

    /** How strong the last one was, m/s², and how fast the car was before it. */
    float force, kmh;

    /** The car's own speed. Returns what has happened, or NOTHING. */
    int speed(float kmh, long now) {
        if (speeds > 0 && now - speedAt[0] > 900) speeds = 0; // some were missed
        if (speeds > 0 && now - speedAt[0] < 250) return NOTHING; // the same one again
        System.arraycopy(speed, 0, speed, 1, KEPT - 1);
        System.arraycopy(speedAt, 0, speedAt, 1, KEPT - 1);
        speed[0] = kmh;
        speedAt[0] = now;
        speeds = Math.min(KEPT, speeds + 1);
        if (speeds < 3 || speed[2] < BRAKES_FROM) return NOTHING;
        float half = slower(1), all = slower(2);
        // The box may miss a turn and then tell a lot at once: both halves have to be steep for the brakes.
        if (half >= HITS && all >= HITS / 2) return is(Shelf.HIT, half, now);
        if (all >= BRAKES && Math.min(half, (speed[1] - speed[2]) / -3.6f / ((speedAt[1] - speedAt[2]) / 1000f)) >= BRAKES / 2) return is(Shelf.BRAKE, all, now);
        return NOTHING;
    }

    private float slower(int n) { return (speed[n] - speed[0]) / 3.6f / ((speedAt[0] - speedAt[n]) / 1000f); }

    /** The steering wheel in degrees while the car goes this fast. */
    int steering(float degrees, float kmh, long now) {
        float v = kmh / 3.6f, side = (float) (v * v * Math.tan(Math.toRadians(Math.min(540, Math.abs(degrees)) / Vehicle.now.steering)) / Vehicle.now.wheelbase);
        if (!(kmh >= SWERVES_FROM) || side < SWERVES) {
            wideSince = -1;
            return NOTHING;
        }
        if (wideSince < 0) wideSince = now;
        return now - wideSince >= 200 ? is(Shelf.SWERVE, side, now) : NOTHING; // not a single odd number
    }

    /** What the shock sensor feels, m/s², however the head unit is built in. moves: the car is on the road, so nobody has just knocked at the screen. */
    int felt(float x, float y, float z, boolean moves, long now) {
        if (felt == 0 || now - feltAt > 2000) {
            gx = x;
            gy = y;
            gz = z;
            felt = 1;
            feltAt = now;
            return NOTHING;
        }
        float dx = x - gx, dy = y - gy, dz = z - gz, g = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        float up = g < 1 ? 0 : (dx * gx + dy * gy + dz * gz) / g, any = (float) Math.sqrt(dx * dx + dy * dy + dz * dz), along = (float) Math.sqrt(Math.max(0, any * any - up * up));
        float k = Math.min(1, (now - feltAt) / 1000f / (felt < 50 ? .5f : 4));
        gx += dx * k;
        gy += dy * k;
        gz += dz * k;
        feltAt = now;
        if (felt < 50) {
            felt++;
            return NOTHING;
        }
        most = Math.max(most, any / 9.81f);
        return moves && (along >= ALONG || any >= ANY) ? is(Shelf.HIT, any, now) : NOTHING;
    }

    /** For the log, so that the limits can be compared with real roads. */
    float most() {
        float m = most;
        most = 0;
        return m;
    }

    /** Once for each event; a hit counts even right after the brakes. */
    private int is(int kind, float how, long now) {
        boolean same = lastKind != NOTHING && now - lastAt < SAME_MS && (kind == lastKind || kind != Shelf.HIT);
        if (same) return NOTHING;
        lastAt = now;
        lastKind = kind;
        force = how;
        kmh = 0;
        for (int i = 0; i < speeds; i++) if (now - speedAt[i] < 2000) kmh = Math.max(kmh, speed[i]);
        return kind;
    }
}
