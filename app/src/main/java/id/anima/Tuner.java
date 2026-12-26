package id.anima;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;

/**
 * Finds out how much this head unit can draw. The first time it guesses from the names of its chips; while the opening is seen, it draws the showroom some
 * times as fast as it can and remembers how long that took. On the road it watches whether the pictures keep up, and whether the unit gets too hot.
 */
final class Tuner {
    /** Milliseconds for one picture of the showroom with everything in it, up to which a level suits: high, medium, low. */
    private static final float[] ENOUGH = {9, 36, 75};
    /** How often a drive has to be too slow before that is remembered for the next start. */
    private static final int SURE = 3;
    private static final String FILE = "tuner", OF = "of", LEVEL = "level", MS = "ms", CHIP = "chip", SLOW = "slow";

    /** Told on any thread when another level counts from now on. */
    interface Listener { void onQuality(); }

    private final Context context;
    private final Listener listener;
    private PowerManager.OnThermalStatusChangedListener heat;
    /** So many levels lower than usual, because it is hot. */
    private volatile int cooler;
    /** Levels that this drive has cost. */
    private volatile int lower;

    Tuner(Context c, Listener l) {
        context = c.getApplicationContext();
        listener = l;
        Quality.now = make(0);
    }

    private static SharedPreferences kept(Context c) { return c.getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    /** The chip's name and the time for one picture, for the settings; null and NaN before it has been measured. */
    static String chip(Context c) { return kept(c).getString(CHIP, null); }
    static float took(Context c) { return kept(c).getFloat(MS, Float.NaN); }

    static int megabytes(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        return (int) (m.totalMem >> 20);
    }

    /** What the measurement is good for: another screen or another version starts anew. */
    private static String key(int w, int h) { return Math.max(w, h) + "x" + Math.min(w, h) + "/" + BuildConfig.VERSION_CODE; }

    /** The level chosen by the user, or the one that suits. */
    static int level(Context c) {
        int chosen = Quality.level(Prefs.text(c, Prefs.QUALITY, "auto"));
        if (chosen != Quality.AUTO) return chosen;
        android.util.DisplayMetrics d = c.getResources().getDisplayMetrics();
        SharedPreferences k = kept(c);
        int level = k.getInt(LEVEL, Quality.AUTO);
        if (level != Quality.AUTO) return level;
        return Quality.guess(k.getString(CHIP, null), d.widthPixels, d.heightPixels, Runtime.getRuntime().availableProcessors(), megabytes(c));
    }

    private Quality make(int less) {
        SharedPreferences p = Prefs.of(context);
        Quality q = new Quality(Math.max(Quality.SAVER, level(context) - less));
        apply(q, p);
        return q;
    }

    /** Each part that the user has set by hand. */
    static void apply(Quality q, SharedPreferences p) {
        switch (p.getString(Prefs.Q_SCALE, "auto")) {
            case "100": q.pixels = Integer.MAX_VALUE; break;
            case "75": q.share = .75f; break;
            case "50": q.share = .5f; break;
            default:
        }
        q.samples = number(p, Prefs.Q_EDGES, q.samples);
        q.fps = number(p, Prefs.Q_FPS, q.fps);
        q.dots = number(p, Prefs.Q_HILLS, q.dots);
        q.beside = number(p, Prefs.Q_BESIDE, q.beside);
        q.mirror = number(p, Prefs.Q_MIRROR, q.mirror ? 1 : 0) == 1;
        q.road = number(p, Prefs.Q_ROAD, q.road ? 1 : 0) == 1;
        int glass = number(p, Prefs.Q_GLASS, q.lens ? 2 : q.glass ? 1 : 0);
        q.glass = glass > 0;
        q.lens = glass == 2;
    }

    private static int number(SharedPreferences p, String key, int other) {
        try {
            return Integer.parseInt(p.getString(key, "auto"));
        } catch (NumberFormatException e) {
            return other;
        }
    }

    boolean auto() { return Quality.level(Prefs.text(context, Prefs.QUALITY, "auto")) == Quality.AUTO; }

    /** On the GL thread, before anything big is made: whether a measurement is needed. */
    boolean wanted(String chip, int w, int h) {
        SharedPreferences k = kept(context);
        if (!chip.equals(k.getString(CHIP, null)) || !key(w, h).equals(k.getString(OF, null))) k.edit().clear().putString(CHIP, chip).putString(OF, key(w, h)).apply();
        else if (k.contains(MS)) return false;
        return true;
    }

    /** ms: for one picture of the showroom in full. */
    void measured(float ms) {
        int level = ms <= ENOUGH[0] ? Quality.HIGH : ms <= ENOUGH[1] ? Quality.MEDIUM : ms <= ENOUGH[2] ? Quality.LOW : Quality.SAVER;
        if (megabytes(context) < 1400) level = Math.min(level, Quality.LOW);
        Log.i(HomeActivity.TAG, "graphics: " + chip(context) + ", " + Math.round(ms * 10) / 10f + " ms a picture: " + Quality.NAMES[level]);
        kept(context).edit().putFloat(MS, ms).putInt(LEVEL, level).putInt(SLOW, 0).apply();
        renew();
    }

    /** Not even every second picture of the road was ready in time. */
    void tooSlow() {
        if (!auto() || Quality.now.level == Quality.SAVER) return;
        SharedPreferences k = kept(context);
        int slow = k.getInt(SLOW, 0) + 1;
        if (slow >= SURE) k.edit().putInt(LEVEL, Math.max(Quality.SAVER, level(context) - 1)).putInt(SLOW, 0).apply();
        else {
            k.edit().putInt(SLOW, slow).apply();
            lower++;
        }
        renew();
    }

    /** The user has chosen something else, which counts from now on. */
    void chosen() {
        cooler = lower = 0;
        renew(true);
    }

    /** The next start measures anew. */
    static void forget(Context c) { kept(c).edit().clear().commit(); }

    private void renew() { renew(false); }

    /** whole: also what is built into the 3D view when it is made. It has to be made anew for that, so only when the user wants it. */
    private void renew(boolean whole) {
        Quality before = Quality.now;
        Quality q = make(cooler + lower);
        if (!whole) q.samples = before.samples;
        Quality.now = q;
        if (q.level != before.level) Log.i(HomeActivity.TAG, "quality: " + Quality.NAMES[q.level]);
        listener.onQuality();
    }

    void start() {
        if (Build.VERSION.SDK_INT < 29 || !auto()) return;
        PowerManager p = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        heat = status -> {
            int now = status >= PowerManager.THERMAL_STATUS_SEVERE ? 2 : status >= PowerManager.THERMAL_STATUS_MODERATE ? 1 : 0;
            if (now == cooler) return;
            cooler = now;
            renew();
        };
        p.addThermalStatusListener(heat);
    }

    void stop() {
        if (heat != null && Build.VERSION.SDK_INT >= 29) ((PowerManager) context.getSystemService(Context.POWER_SERVICE)).removeThermalStatusListener(heat);
        heat = null;
    }
}
