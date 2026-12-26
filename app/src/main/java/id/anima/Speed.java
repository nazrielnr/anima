package id.anima;

/**
 * Which speed to show: the car's own, or that of GPS while the car says none, or stands still in its words though it plainly moves.
 * And from it, whether the car is on the way: P ends it at once, but the box does not tell D from N, so there speed, engine and doors stand in for the gear.
 */
final class Speed {
    private static final long FRESH_MS = 3000;
    /** From this speed on it drives; standing for so long it is parked, engine or not; without any speed for so long, too. */
    private static final float SETS_OFF = 8;
    /** So fast it goes forward, whatever was last heard of the lever: the box speaks of it only when it moves. */
    private static final float SURE = 20;
    /** Without this many turns of the engine shortly before, a car that says it stands does stand: GPS is wrong under a roof. */
    private static final int REVS = 1300;
    private static final long REVS_MS = 20_000;
    private static final long STANDS_MS = 240_000, OFF_MS = 2500, LOST_MS = 60_000;

    private float car = Float.NaN, gps = Float.NaN;
    private long carAt, gpsAt;
    /** How often in a row GPS has seen the car drive that says it stands. */
    private int against;
    private long stoodAt = -1, offAt = -1, lostAt = -1, revsAt = -REVS_MS;

    void car(float kmh, long now) {
        car = kmh;
        carAt = now;
        if (kmh >= 1) against = 0;
    }

    void gps(float kmh, long now) {
        gps = kmh;
        gpsAt = now;
        if (now - carAt < FRESH_MS && car < 1 && kmh > 12 && (against > 0 || now - revsAt < REVS_MS)) against++;
        else if (kmh < 4) against = 0;
    }

    /** km/h, or NaN. */
    float now(long now) {
        if (!Float.isNaN(car) && now - carAt < FRESH_MS && against < 3) return car;
        return Float.isNaN(gps) || now - gpsAt >= FRESH_MS ? Float.NaN : gps < 3 ? 0 : gps;
    }

    /** Sets speed and driving; true if driving has changed. Call it now and then and with every news. */
    boolean step(CarState s, long now) {
        if (s.rpm >= REVS) revsAt = now;
        s.kmh = now(now);
        s.forward |= !s.reverse && s.lever != CarState.NEUTRAL && s.kmh >= (s.lever == CarState.AHEAD ? SETS_OFF : SURE);
        if (s.forward || now - carAt < FRESH_MS && car >= 1) s.parked = false;
        boolean before = s.driving;
        if (!before) {
            s.driving = s.kmh >= SETS_OFF;
            stoodAt = offAt = lostAt = -1;
            return s.driving;
        }
        lostAt = !Float.isNaN(s.kmh) ? -1 : lostAt < 0 ? now : lostAt;
        stoodAt = !(s.kmh < 1) ? -1 : stoodAt < 0 ? now : stoodAt;
        offAt = stoodAt < 0 || s.rpm != 0 ? -1 : offAt < 0 ? now : offAt;
        s.driving = !(stoodAt >= 0 && (s.lever == CarState.PARK || s.anyOpen() || now - stoodAt >= STANDS_MS) || offAt >= 0 && now - offAt >= OFF_MS || lostAt >= 0 && now - lostAt >= LOST_MS);
        return !s.driving;
    }
}
