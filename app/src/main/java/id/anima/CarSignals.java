package id.anima;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the car's own signals into CarState, from all the sources that the car's profile names. Read only: nothing is ever written to the car or its CAN box.
 */
final class CarSignals {
    /** shown: something on a card or in the status bar may look different now; otherwise only the 3D car has to follow. */
    interface Listener { void onSignal(boolean shown); }

    /** Hears all that the sources say, for the page where signals are looked for. Called on the UI thread. b: a message, or null; then name and text are a value. */
    interface Tap { void onRaw(Source from, long id, byte[] b, String name, String text); }
    Tap tap;

    final Context context;
    final Handler main = new Handler(Looper.getMainLooper());
    final List<Source> sources = new ArrayList<>();
    final Track track;
    private final CarState state;
    private final Listener listener;
    private final Fusion fusion;
    private final boolean[] spoke;
    private boolean stopped;
    /** Keeps from one start of the app to the next whether the car stands in P, and where; null: it is not kept. */
    private SharedPreferences kept;
    private static final String PARKED = "parked", LAT = "lat", LON = "lon", GEARS = "gears", TRIP = "trip", TRIP_AT = "trip_at";
    private int seconds;
    private boolean noted;
    private double lat = Double.NaN, lon;
    /** Metres. So far from there it has been driven while the app was closed; GPS alone strays less. */
    private static final float ELSEWHERE = 300;

    /** shares: another process of the launcher listens too, so only what more than one can hear at a time. */
    CarSignals(Context c, CarState s, List<Profile.Source> all, boolean shares, Listener l) {
        context = c;
        state = s;
        listener = l;
        List<Profile.Source> used = new ArrayList<>();
        for (Profile.Source p : all) if (!shares || !p.type.equals("obd") && !p.type.equals("network")) used.add(p);
        fusion = new Fusion(s, used);
        track = fusion.track;
        spoke = new boolean[used.size()];
        for (int i = 0; i < used.size(); i++) try {
            Source made = Source.make(this, i, used.get(i));
            if (made != null) sources.add(made);
            else Log.w(HomeActivity.TAG, "unknown kind of source: " + used.get(i).type);
        } catch (RuntimeException e) {
            Log.w(HomeActivity.TAG, "source " + used.get(i).id + ": " + e);
        }
    }

    void watch(Fusion.Watcher w) { fusion.watcher = w; }

    /** Before start: the lever is as it was, until the car tells of it. */
    void remember(SharedPreferences p) {
        kept = p;
        state.parked = noted = p.getBoolean(PARKED, false);
        fusion.gears.learner.read(p.getString(GEARS, null));
        if (Math.abs(System.currentTimeMillis() - p.getLong(TRIP_AT, 0)) < Trip.PAUSE_MS) state.trip.read(p.getString(TRIP, null));
    }

    /** Where GPS sees the car. */
    void at(double lat, double lon) {
        this.lat = lat;
        this.lon = lon;
        if (kept == null || !noted) return;
        boolean known = kept.contains(LAT), far = known && metres(kept.getFloat(LAT, 0), kept.getFloat(LON, 0)) > ELSEWHERE;
        if (far && state.lever == CarState.UNKNOWN) {
            state.parked = false;
            note();
            listener.onSignal(true);
        } else if (far || !known) where(kept.edit()).apply();
    }

    private double metres(double lat, double lon) { return Math.hypot(this.lat - lat, (this.lon - lon) * Math.cos(Math.toRadians(lat))) * 111_195; }

    private SharedPreferences.Editor where(SharedPreferences.Editor e) {
        return Double.isNaN(lat) ? e.remove(LAT).remove(LON) : e.putFloat(LAT, (float) lat).putFloat(LON, (float) lon);
    }

    private void note() {
        if (kept == null || state.parked == noted) return;
        noted = state.parked;
        where(kept.edit().putBoolean(PARKED, noted)).apply();
    }

    void start() {
        for (Source s : sources) s.start();
        watch.run();
    }

    void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        for (Source s : sources) {
            s.stopped = true;
            s.stop();
        }
    }

    /** What GPS says about the speed. */
    void gps(float kmh) {
        fusion.gps(kmh, SystemClock.elapsedRealtime());
        news(Signal.QUIET);
    }

    /** The car's own speed, for the log beside that of GPS. */
    float own() { return fusion.own; }

    boolean alive(int source) { return fusion.alive(source, SystemClock.elapsedRealtime()); }

    /** The source that a signal comes from now, or null. */
    Source from(int slot) {
        int n = fusion.from(slot, SystemClock.elapsedRealtime());
        for (Source o : sources) if (o.number == n) return o;
        return null;
    }

    /** Whether the car itself has been heard since the start. */
    boolean heard() {
        for (boolean b : spoke) if (b) return true;
        return false;
    }

    /** Once a second: speed and driving go on without news, and a source may have fallen silent. */
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            long now = SystemClock.elapsedRealtime();
            for (Source s : sources) s.tick(now);
            news(fusion.silence(now) | (state.trip.step(state, now) ? Signal.SHOWN : Signal.NOTHING));
            if (kept != null && state.driving && ++seconds % 30 == 0) kept.edit().putString(TRIP, state.trip.write()).putLong(TRIP_AT, System.currentTimeMillis()).putString(GEARS, fusion.gears.learner.write()).apply();
            main.postDelayed(this, 1000);
        }
    };

    // ---- what the sources say, from any thread

    /** A message. id: that of the CAN message, or -1. */
    void bytes(Source from, long id, byte[] b) {
        main.post(() -> {
            if (stopped) return;
            int n = from.what.framing.whole(b);
            raw(from, id, b, null, null);
            if (n == 0) return;
            speaks(from);
            news(fusion.message(from.number, id, b, n, SystemClock.elapsedRealtime()));
        });
    }

    /** A value that has a name of its own. v: what the rule makes of it, NaN if nothing. */
    void value(Source from, Rule r, float v, String name, String text) { signal(from, r.slot, v, r.coarse, name, text); }

    void signal(Source from, Signal s, float v, String name, String text) { signal(from, s.ordinal(), v, false, name, text); }
    void signal(Source from, Extra e, float v, String name, String text) { signal(from, Signal.COUNT + e.slot, v, false, name, text); }

    private void signal(Source from, int slot, float v, boolean coarse, String name, String text) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> signal(from, slot, v, coarse, name, text));
            return;
        }
        if (stopped) return;
        raw(from, -1, null, name, text);
        long now = SystemClock.elapsedRealtime();
        int what = fusion.wakes(from.number, now);
        speaks(from);
        if (!Float.isNaN(v)) what |= fusion.tell(from.number, slot, v, coarse, now);
        news(what);
    }

    private void raw(Source from, long id, byte[] b, String name, String text) {
        if (tap != null) tap.onRaw(from, id, b, name, text);
        if (Bench.listens()) Bench.hear(from, id, b, name, text);
    }

    /** Something that no rule asks for yet: only those who look for signals want to know. */
    void unasked(Source from, String name, String text) {
        if (tap == null && !Bench.listens()) return;
        main.post(() -> {
            if (!stopped) raw(from, -1, null, name, text);
        });
    }

    /** A line of text, for rules with a pattern. */
    void text(Source from, String line) {
        List<Object[]> found = new ArrayList<>();
        for (Rule r : from.what.rules) {
            if (r.pattern == null) continue;
            java.util.regex.Matcher m = r.pattern.matcher(line);
            if (m.find() && r.group <= m.groupCount() && m.group(r.group) != null) found.add(new Object[]{r, m.group(r.group)});
        }
        if (found.isEmpty() && tap == null && !Bench.listens()) return;
        main.post(() -> {
            if (stopped) return;
            if (found.isEmpty()) raw(from, -1, null, null, line);
            for (Object[] f : found) value(from, (Rule) f[0], ((Rule) f[0]).of((String) f[1]), ((Rule) f[0]).pattern.pattern(), (String) f[1]);
        });
    }

    /** What the source has said holds without being repeated, as long as on is true. */
    void steady(Source from, boolean on) { fusion.steady(from.number, on, SystemClock.elapsedRealtime()); }

    private void speaks(Source from) {
        from.is(Source.SPEAKS, null);
        if (spoke[from.number]) return;
        spoke[from.number] = true;
        Log.i(HomeActivity.TAG, "heard: " + from.what.id);
    }

    private void news(int what) {
        float before = state.kmh;
        boolean turned = fusion.step(SystemClock.elapsedRealtime());
        note();
        if (turned) Log.i(HomeActivity.TAG, state.driving ? "drives" : "parked");
        if (turned || (what & Signal.SHOWN) != 0) listener.onSignal(true);
        else if (what != Signal.NOTHING || Float.compare(before, state.kmh) != 0) listener.onSignal(false);
    }
}
