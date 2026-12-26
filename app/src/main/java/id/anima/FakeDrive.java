package id.anima;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Calendar;

/**
 * On an emulator the car really drives once a route has been started, with speed, lever, lamps and GPS as on the road.
 * By adb: --es sim tour goes from one place to the next by itself, off leaves the car alone, on is how it starts.
 * Setting the car's signals by hand (see FakeCar) also ends it, until the next route.
 */
final class FakeDrive implements Runnable {
    interface Listener {
        void onPlace(Location l);
        /** shown: more than the speed has changed. */
        void onCar(boolean shown);
    }

    private static final long EACH_MS = 80, GPS_MS = 1000;
    private static final float TOUR_WAITS = 6, TOUR_SHOWS = 4, WARM = 90;
    private static final int[] TYRES = {228, 230, 223, 221};
    /** In Semarang, near enough to each other for a few minutes each. */
    private static final Object[][] TOUR = {
            {"Lawang Sewu", "Jalan Pemuda", -6.98395, 110.41042}, {"Kota Lama", "Jalan Letjen Suprapto", -6.96835, 110.42770},
            {"Stasiun Tawang", "Jalan Taman Tawang", -6.96480, 110.42800}, {"Simpang Lima", "Pusat kota", -6.99030, 110.42290}};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Navigator nav;
    private final CarState car;
    private final Listener listener;
    private Drive drive;
    private boolean off, tour, running;
    private int place;
    private long before, gpsAt;
    /** Seconds since the car has parked, or since the way of the tour has been shown. */
    private float stood;

    FakeDrive(Navigator nav, CarState car, Listener l) {
        this.nav = nav;
        this.car = car;
        listener = l;
    }

    void set(String what) {
        off = what.equals("off");
        tour = what.equals("tour");
        stood = TOUR_WAITS;
        if (off) quit();
        else if (tour) wake();
        look();
    }

    /** The signals are set by hand from now on. */
    void leave() {
        tour = false;
        quit();
    }

    void quit() {
        running = false;
        main.removeCallbacks(this);
    }

    /** Something about the route has changed. */
    void look() {
        Route r = nav.driving() && !nav.state.arrived ? nav.route() : null;
        if (off || r == null || drive != null && drive.route == r) return;
        Drive d = new Drive(r);
        if (drive != null && !drive.over) d.v = drive.v;
        drive = d;
        car.lever = CarState.AHEAD;
        car.forward = true;
        car.reverse = false;
        gpsAt = 0;
        listener.onCar(true);
        wake();
    }

    private void wake() {
        if (running) return;
        running = true;
        before = SystemClock.elapsedRealtime();
        main.postDelayed(this, EACH_MS);
    }

    @Override public void run() {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        float dt = Mat.clamp((now - before) / 1000f, .01f, .25f);
        before = now;
        if (drive != null && !drive.over) drive(dt, now);
        else if (tour) tour(dt);
        else running = false;
        if (running) main.postDelayed(this, EACH_MS);
    }

    private void drive(float dt, long now) {
        if (!nav.driving()) {
            drive.giveUp();
            tour = false;
        }
        boolean left = car.leftLit, right = car.rightLit, brake = car.brake, driving = car.driving;
        int litres = Math.round(car.fuel);
        float at = drive.at;
        drive.step(dt);
        car.kmh = drive.v * 3.6f;
        boolean electric = Vehicle.now.electric();
        car.rpm = electric ? -1 : drive.rpm;
        car.shift = electric || car.kmh < 1 ? 0 : drive.gear();
        car.steering = drive.steering;
        car.leftLit = drive.left;
        car.rightLit = drive.right;
        car.brake = drive.brake;
        car.driving |= car.kmh >= 8;
        if (!electric) {
            car.fuel = Math.max(4, car.fuel - (drive.at - at) * 9e-5f);
            car.coolant += (WARM - car.coolant) * dt / 60;
            car.gearbox += (WARM - 8 - car.gearbox) * dt / 90;
        }
        if (Vehicle.now.energy != Vehicle.FUEL) {
            car.battery = Math.max(6, car.battery - (drive.at - at) * 2.5e-4f);
            car.range = car.battery * 4;
            car.power = car.brake ? -.4f * car.kmh : .28f * car.kmh;
        }
        car.volts = 14.1f;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        car.smallLamps = car.headlight = hour >= 18 || hour < 6;
        if (drive.at > 150 && car.tyre[0] == 0) System.arraycopy(TYRES, 0, car.tyre, 0, 4);
        if (now - gpsAt >= GPS_MS || drive.over) {
            gpsAt = now;
            listener.onPlace(gps());
        }
        if (drive.over) park();
        listener.onCar(drive.over || left != car.leftLit || right != car.rightLit || brake != car.brake || driving != car.driving || litres != Math.round(car.fuel));
    }

    private void park() {
        stood = 0;
        car.driving = car.forward = car.brake = car.leftLit = car.rightLit = car.smallLamps = car.headlight = false;
        car.lever = CarState.PARK;
        car.kmh = car.steering = 0;
        car.rpm = Vehicle.now.electric() ? -1 : 0;
        if (Vehicle.now.electric()) car.power = 0;
        car.volts = 12.6f;
    }

    /** Chooses the next place, shows the way there, and sets off. */
    private void tour(float dt) {
        stood += dt;
        if (nav.state.mode == NavState.PREVIEW) {
            if (!nav.state.hasRoute) {
                if (nav.state.trouble == null) stood = 0;
            } else if (stood > TOUR_SHOWS) nav.start();
        } else if (stood > TOUR_WAITS) {
            if (nav.state.mode != NavState.IDLE) nav.close();
            Object[] to = TOUR[place++ % TOUR.length];
            stood = 0;
            nav.go(Places.place((String) to[0], (String) to[1], (double) to[2], (double) to[3]));
        }
    }

    private Location gps() {
        Location l = new Location(Rehearsal.NAME); // nothing to learn from
        double[] at = new double[2];
        drive.place(drive.at, at);
        l.setLatitude(at[0]);
        l.setLongitude(at[1]);
        l.setBearing(drive.heading(drive.at + 3));
        l.setSpeed(drive.v);
        l.setAccuracy(4);
        l.setTime(System.currentTimeMillis());
        return l;
    }
}
