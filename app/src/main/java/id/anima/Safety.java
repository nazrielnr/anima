package id.anima;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * While this is the home screen: when it has not opened three times in a row, the unit's own launcher becomes the home screen again.
 * Without that a launcher that cannot open would be started over and over, and nothing else could be reached.
 * Each start counts as failed until the launcher has been seen for a moment, so it makes no difference how one fails: with an error,
 * inside a library, or by never getting ready. A start that is broken off from outside does not count.
 */
final class Safety {
    private static final int MOST = 3;
    /** So long the launcher has to be seen for its start to be a good one, and so long it may take to get there. */
    static final long GOOD_MS = 5000;
    private static final long LONGEST_MS = 45_000;
    /** The entry for the home key, see AndroidManifest.xml. */
    private static final String DOOR = "id.anima.Home";
    /** Where the unit keeps the package of its launcher. It comes before Android's own choice, as long as that package has such an entry. */
    private static final String UNIT = "persist.nwd.launcher.default";
    private static final String FAILS = "fails", PID = "pid";

    private final Context context;
    private final SharedPreferences kept;
    private boolean used, good;
    /** How many starts had failed before this one. */
    private volatile int before;
    /** The launcher is opening now; and which time that is. */
    private volatile boolean opening;
    private volatile int turn;

    Safety(Context c) {
        context = c.getApplicationContext();
        kept = context.getSharedPreferences("safety", Context.MODE_PRIVATE);
    }

    /** The home screen of the launcher, which is off until the user wants it. */
    static android.content.ComponentName alias(Context c) { return new android.content.ComponentName(c.getPackageName(), DOOR); }

    static Intent homeKey() { return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }

    /** The package that the home key opens, or null. */
    private static String home(Context c) {
        ResolveInfo r = c.getPackageManager().resolveActivity(homeKey(), PackageManager.MATCH_DEFAULT_ONLY);
        return r == null ? null : r.activityInfo.packageName;
    }

    static boolean isHome(Context c) { return c.getPackageName().equals(home(c)); }

    /** Before anything of the launcher is made. False: it has failed too often, and the home key opens the unit's launcher now. */
    boolean begin() {
        used = isHome(context);
        if (!used) return true;
        int last = kept.getInt(PID, 0);
        before = kept.getInt(FAILS, 0);
        opens();
        if (before > 0) {
            if (stopped(last)) note(--before + 1);
            Log.w(HomeActivity.TAG, "has not opened " + before + " times before");
        }
        if (before >= MOST) {
            giveUp();
            return false;
        }
        Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            if (opening && before + 1 >= MOST) try {
                giveUp();
            } catch (RuntimeException also) {
                Log.e(HomeActivity.TAG, "safety", also); // the next start tries it again
            }
            system.uncaughtException(t, e);
        });
        return true;
    }

    /** It comes to the screen. */
    void opens() {
        if (!used || good || opening) return;
        opening = true;
        note(before + 1);
        int now = ++turn;
        Thread t = new Thread(() -> {
            SystemClock.sleep(LONGEST_MS);
            if (!opening || turn != now) return;
            Log.e(HomeActivity.TAG, "does not get ready");
            if (before + 1 >= MOST) giveUp();
            Process.killProcess(Process.myPid()); // the system opens the home screen anew
        }, "opening");
        t.setDaemon(true);
        t.start();
    }

    /** Something else has come in front before it was ready: that says nothing about it. */
    void leaves() {
        if (!opening) return;
        opening = false;
        note(before);
    }

    /** It has been seen for GOOD_MS. */
    void opened() {
        if (!used || good) return;
        good = true;
        opening = false;
        note(0);
        Log.i(HomeActivity.TAG, "opened well");
    }

    /** At once, or a crash right after it would not be counted. */
    private void note(int fails) { kept.edit().putInt(FAILS, fails).putInt(PID, Process.myPid()).commit(); }

    /** Whether that process was ended by the unit, which does so with all apps when the ignition goes off, or by the user. The log of events reaches back for hours. */
    private boolean stopped(int pid) {
        String us = "," + pid + "," + context.getPackageName() + ",";
        try {
            java.lang.Process p = new ProcessBuilder("logcat", "-b", "events", "-d", "-v", "raw", "-s", "am_kill").redirectErrorStream(true).start();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                for (String line; (line = in.readLine()) != null; ) if (line.contains(us) && line.contains(",stop ")) return true;
            } finally {
                p.destroy();
            }
        } catch (IOException e) {
            Log.w(HomeActivity.TAG, "events: " + e);
        }
        return false;
    }

    private void giveUp() {
        opening = false;
        Log.e(HomeActivity.TAG, "has not opened " + MOST + " times in a row, the unit's launcher takes over");
        // Without its entry the unit's choice falls to the launcher that install.ps1 has named to Android.
        context.getPackageManager().setComponentEnabledSetting(new ComponentName(context, DOOR), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        note(0);
        String unit = home(context);
        if (unit == null || unit.equals("android")) return; // Android would ask which one
        Thread t = new Thread(() -> { // the unit also spares the launcher of that name when it clears up
            try {
                Adb.run(context, "setprop " + UNIT + " " + unit);
            } catch (IOException e) {
                Log.w(HomeActivity.TAG, "adb: " + e);
            }
        }, "safety");
        t.start();
        try {
            t.join(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
