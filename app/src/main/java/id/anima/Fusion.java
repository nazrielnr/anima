package id.anima;

import java.util.List;

/**
 * Puts together what all sources of a car tell. For each signal the first source in the profile's list counts that speaks of it and is still heard.
 * No Android classes, so the PC can test it with recordings.
 */
final class Fusion {
    /** A source that has said nothing for so long is not heard any more. */
    static final long SILENT_MS = 6000;

    /** Hears each speed and each turn of the steering wheel (left is positive), the same again included. */
    interface Watcher {
        void onSpeed(float kmh, long now);
        void onWheel(float degrees, float kmh, long now);
    }
    Watcher watcher;

    private final CarState state;
    private final List<Profile.Source> sources;
    private final long[] heardAt;
    /** This source does not repeat itself: what it said last holds as long as it is connected. */
    private final boolean[] steady;
    private final boolean[][] knows, fine;
    private static final int ALL = Signal.COUNT + Extra.MOST;
    /** Which source has told each signal last, or -1. */
    private final int[] from = new int[ALL];
    private final Speed speed = new Speed();
    final Gears gears = new Gears();
    /** Where the car is, from GPS, its speed and its steering wheel. */
    final Track track = new Track();
    /** The car's own speed; which one is shown decides Speed. */
    float own = Float.NaN;

    Fusion(CarState s, List<Profile.Source> sources) {
        state = s;
        this.sources = sources;
        heardAt = new long[sources.size()];
        java.util.Arrays.fill(heardAt, -SILENT_MS);
        steady = new boolean[sources.size()];
        knows = new boolean[sources.size()][ALL];
        fine = new boolean[sources.size()][ALL];
        java.util.Arrays.fill(from, -1);
    }

    /** on: from now on the source is there without having to speak; off: it is gone. */
    void steady(int source, boolean on, long now) {
        steady[source] = on;
        heardAt[source] = on ? now : -SILENT_MS;
    }

    boolean alive(int source, long now) { return steady[source] || now - heardAt[source] <= SILENT_MS; }

    /** Which source a signal comes from now, or -1. */
    int from(Signal s, long now) { return from(s.ordinal(), now); }

    int from(int slot, long now) {
        int i = from[slot];
        return i >= 0 && alive(i, now) ? i : -1;
    }

    /** The source says something, whatever it is. */
    int wakes(int source, long now) {
        int what = Signal.NOTHING;
        if (!alive(source, now)) for (Signal s : Signal.values()) if (from[s.ordinal()] == source) { // after a long silence: the lever may have moved and the tyres have cooled down since
            what |= s.forget(state);
            if (s.ordinal() >= Signal.TYRE_FL.ordinal() && s.ordinal() <= Signal.TYRE_RR.ordinal()) state.tyre[s.ordinal() - Signal.TYRE_FL.ordinal()] = 0;
        }
        heardAt[source] = now;
        return what;
    }

    /** A message, of which the first n bytes count. id: that of the CAN message, or -1. Returns what it has changed, see Signal. */
    int message(int source, long id, byte[] b, int n, long now) {
        int what = wakes(source, now);
        for (Rule r : sources.get(source).rules) {
            if (r.id != id && r.id != -1) continue;
            float v = r.read(b, n);
            if (!Float.isNaN(v)) what |= tell(source, r.slot, v, r.coarse, now);
        }
        return what;
    }

    /** Whether the last message like this one still holds after a new start. */
    boolean recalls(int source, byte[] b, int n) {
        for (Rule r : sources.get(source).rules) if (r.recall && r.fits(b, n)) return true;
        return false;
    }

    /** One signal. */
    int tell(int source, int k, float v, boolean coarse, long now) {
        if (!Switch.on(k < Signal.COUNT ? SIGNALS[k].id : Extra.all().get(k - Signal.COUNT).id)) return Signal.NOTHING;
        for (int i = 0; i < source; i++) if (knows[i][k] && alive(i, now)) return Signal.NOTHING; // a better one says it
        if (coarse && fine[source][k]) return Signal.NOTHING;
        knows[source][k] = true;
        fine[source][k] |= !coarse;
        from[k] = source;
        if (k >= Signal.COUNT) return further(k - Signal.COUNT, v);
        Signal s = SIGNALS[k];
        switch (s) {
            case SPEED: return speed(v, now);
            case GEAR: return lever((int) v, now);
            case REVERSE: {
                boolean before = state.reverse;
                state.reverse = v != 0;
                return before == state.reverse ? Signal.NOTHING : Signal.SHOWN;
            }
            case STEERING: {
                int what = s.put(state, v);
                go(now);
                if (watcher != null) watcher.onWheel(state.steering, state.kmh, now);
                return what;
            }
            case RPM: {
                int what = s.put(state, v);
                gears.engine(state.rpm, now);
                return what;
            }
            default: return s.put(state, v);
        }
    }

    private static final Signal[] SIGNALS = Signal.values();
    private static final int HANDBRAKE = Extra.of("handbrake").slot;

    private int further(int slot, float v) {
        float before = state.more[slot];
        state.more[slot] = v;
        if (slot == HANDBRAKE && Vehicle.now.manual) state.parked = v != 0; // there is no P
        return before == v ? Signal.NOTHING : Signal.SHOWN;
    }

    private int speed(float kmh, long now) {
        if (!(kmh >= 0) || kmh > 400) return Signal.NOTHING;
        int what = kmh == own ? Signal.NOTHING : Signal.QUIET;
        own = kmh;
        speed.car(kmh, now);
        if (from(Signal.GEAR_STEP, now) < 0) {
            int before = state.shift;
            state.shift = gears.car(kmh, state.reverse, now);
            if (state.shift != before) what = Signal.SHOWN;
        }
        go(now);
        if (watcher != null) watcher.onSpeed(kmh, now);
        return what;
    }

    private void go(long now) {
        float v = speed.now(now);
        if (!Float.isNaN(v)) track.car(state.reverse ? -v : v, state.steering, now);
    }

    private int lever(int to, long now) {
        if (to >= CarState.FIRST) { // a lever that says which gear it is in
            what(to - CarState.FIRST + 1, now);
            to = CarState.DRIVE;
        } else if (Vehicle.now.manual) state.shift = 0;
        int before = state.lever;
        boolean back = state.reverse;
        state.lever = to;
        if (from(Signal.REVERSE, now) < 0) state.reverse = to == CarState.REVERSE;
        if (to == CarState.PARK || to == CarState.REVERSE || to == CarState.NEUTRAL) state.forward = false;
        if (to == CarState.DRIVE) state.forward = true;
        if (to != CarState.UNKNOWN) state.parked = to == CarState.PARK; // a box that has just started knows nothing yet
        return to == before && back == state.reverse && !Vehicle.now.manual ? Signal.NOTHING : Signal.SHOWN;
    }

    private void what(int gear, long now) {
        knows[from[Signal.GEAR.ordinal()]][Signal.GEAR_STEP.ordinal()] = true;
        from[Signal.GEAR_STEP.ordinal()] = from[Signal.GEAR.ordinal()];
        state.shift = gear;
    }

    /** What GPS says about the speed. */
    void gps(float kmh, long now) { speed.gps(kmh, now); }

    /** Now and then and with all news: true if the car has set off or been parked. */
    boolean step(long now) { return speed.step(state, now); }

    /** Once a second: what a silent source has said is not known any more. */
    int silence(long now) {
        int what = Signal.NOTHING;
        for (Signal s : Signal.values()) {
            int k = s.ordinal();
            if (from[k] < 0 || alive(from[k], now)) continue;
            what |= s.forget(state);
        }
        for (int k = Signal.COUNT; k < ALL; k++) if (from[k] >= 0 && !alive(from[k], now) && !Float.isNaN(state.more[k - Signal.COUNT])) {
            state.more[k - Signal.COUNT] = Float.NaN;
            what |= Signal.SHOWN;
        }
        if (from[Signal.RPM.ordinal()] >= 0 && from(Signal.RPM, now) < 0 && from(Signal.GEAR_STEP, now) < 0 && state.shift != 0) {
            state.shift = 0;
            what |= Signal.SHOWN;
        }
        return what;
    }
}
