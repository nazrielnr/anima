package id.anima;

/** What this drive has been so far: how far, how long, how fast, and what it has used. No Android classes, so the PC can test it. */
final class Trip {
    /** A drive that goes on after a longer pause is another one. */
    static final long PAUSE_MS = 2 * 3600_000L;
    private static final float DENSITY = 745, STOICHIOMETRIC = 14.7f;

    /** Kilometres; seconds on the move, and with all stops; the highest speed; litres, or kilowatt hours for an electric car. */
    float km, moving, seconds, top, used;
    /** For so many of the kilometres it is known what they have used. */
    private float usedKm;
    private long at = -1;

    void reset() {
        km = moving = seconds = top = used = usedKm = 0;
        at = -1;
    }

    /** About once a second. True if something has changed. */
    boolean step(CarState s, long now) {
        float dt = at < 0 ? 0 : Math.min(5, (now - at) / 1000f);
        at = now;
        if (dt <= 0 || !s.driving || Float.isNaN(s.kmh)) return false;
        float way = s.kmh * dt / 3600;
        km += way;
        seconds += dt;
        if (s.kmh >= 1) moving += dt;
        top = Math.max(top, s.kmh);
        float rate = rate(s);
        if (!Float.isNaN(rate)) {
            used += rate * dt / 3600;
            usedKm += way;
        }
        return true;
    }

    /** What the car uses in an hour now, litres or kilowatts; NaN while nothing tells it. */
    static float rate(CarState s) {
        if (Vehicle.now.electric()) return s.power;
        float direct = s.more[Extra.of("fuel_rate").slot], air = s.more[Extra.of("air_flow").slot];
        return !Float.isNaN(direct) ? direct : air * 3600 / STOICHIOMETRIC / DENSITY;
    }

    float average() { return moving < 1 ? Float.NaN : km / moving * 3600; }

    /** On average for 100 km, in the user's measure; NaN before a kilometre has been driven. */
    float use() { return usedKm < 1 ? Float.NaN : Units.use(used / usedKm * 100, Vehicle.now.electric()); }

    /** To keep it from one start of the app to the next. */
    String write() { return km + ";" + moving + ";" + seconds + ";" + top + ";" + used + ";" + usedKm; }

    void read(String s) {
        String[] p = s == null ? new String[0] : s.split(";");
        if (p.length != 6) return;
        try {
            float[] v = new float[6];
            for (int i = 0; i < 6; i++) v[i] = Float.parseFloat(p[i]);
            km = v[0]; moving = v[1]; seconds = v[2]; top = v[3]; used = v[4]; usedKm = v[5];
        } catch (NumberFormatException e) { /* then it begins anew */ }
    }
}
