package id.anima;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Drives the chosen route on the screen only, to try the guidance while parked:
 * am start -n id.anima/.HomeActivity --ef rehearse 0.5 (from half way on). With --ez astray true
 * the car leaves the road to the north after 8 seconds. Leaving P ends it.
 */
final class Rehearsal implements Runnable {
    static final String NAME = "rehearsal";

    interface Listener { void onPlace(Location l); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Route route;
    private final CarState car;
    private final Navigator nav;
    private final Listener listener;
    private final long start = SystemClock.elapsedRealtime();
    private final float from;
    private final boolean astray;
    boolean running = true;
    /** The latest one; a new one ends it, or both would pull at the car. */
    private static Rehearsal latest;

    Rehearsal(Navigator nav, CarState car, float part, boolean astray, Listener l) {
        this.nav = nav;
        this.car = car;
        listener = l;
        this.astray = astray;
        route = nav.route();
        from = route.seconds() * part;
        if (latest != null) latest.running = false;
        latest = this;
        run();
    }

    @Override public void run() {
        if (!running || car.driving || !nav.driving() || nav.state.arrived) {
            running = false;
            return;
        }
        float driven = (SystemClock.elapsedRealtime() - start) / 1000f, away = astray ? Math.max(0, driven - 8) : 0, t = from + driven - away, at = metres(t);
        int i = Math.min(route.before(at), route.size() - 2);
        float part = route.at[i + 1] - route.at[i], k = part <= 0 ? 0 : (at - route.at[i]) / part;
        Location l = new Location(NAME);
        l.setLatitude(route.lat[i] + (route.lat[i + 1] - route.lat[i]) * k + away * 11 / 111_195);
        l.setLongitude(route.lon[i] + (route.lon[i + 1] - route.lon[i]) * k);
        l.setBearing(away > 0 ? 0 : Route.bearing(route.lat[i], route.lon[i], route.lat[i + 1], route.lon[i + 1]));
        l.setSpeed(away > 0 ? 11 : metres(t + 1) - at);
        l.setAccuracy(4);
        l.setTime(System.currentTimeMillis());
        listener.onPlace(l);
        main.postDelayed(this, 1000);
    }

    private float metres(float seconds) {
        int i = 0;
        while (i < route.size() - 1 && route.time[i + 1] <= seconds) i++;
        if (i == route.size() - 1) return route.length();
        float part = route.time[i + 1] - route.time[i];
        return Mat.lerp(route.at[i], route.at[i + 1], part <= 0 ? 0 : Mat.clamp((seconds - route.time[i]) / part, 0, 1));
    }
}