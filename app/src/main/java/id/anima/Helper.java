package id.anima;

import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Starts the helper that shows other apps in the launcher (Butler), by whatever way this unit has: its own adb, root, or Shizuku.
 * Where none of them is there, apps open over the whole screen, as on any launcher.
 */
final class Helper {
    static final int UNKNOWN = 0, READY = 1, NONE = 2, WANTS_KEY = 3, WANTS_SHIZUKU = 4;
    /** How it stands, and by which way it came. */
    static volatile int state = UNKNOWN;
    static volatile String way = "", why = "";
    private static final long COMES_MS = 8000;

    /** Lives as long as this process, so that the helper sees its end. */
    static final android.os.Binder LIFE = new android.os.Binder();
    /** In the dashcam's process: it uses the helper that the launcher has started. */
    static volatile boolean borrows;

    private Helper() { }

    /** Shown apps below Android 8 do not work: such a display takes only what the system itself starts there. */
    static boolean possible() { return Build.VERSION.SDK_INT >= 26; }

    /** Whether apps are to open in the launcher at all. */
    static boolean wanted(Context c) {
        String s = Prefs.text(c, Prefs.BESIDE, "auto");
        return s.equals("on") || !s.equals("off") && !HeadUnit.besideHarms(c);
    }

    /** Not for the UI thread. The helper, ready to be spoken to, or null. */
    static IBinder get(Context c) { return get(c, false); }

    /** ask: the user is there and has asked for it, so Android, root or Shizuku may ask for leave. */
    static IBinder get(Context c, boolean ask) {
        if (possible() && wanted(c)) return start(c, ask);
        state = NONE;
        why = "Android " + Build.VERSION.RELEASE;
        return null;
    }

    /** The same, whether apps are to open in the launcher or not. */
    static synchronized IBinder start(Context c, boolean ask) {
        if (!possible()) return null;
        if (borrows) {
            for (long end = SystemClock.uptimeMillis() + COMES_MS; SystemClock.uptimeMillis() < end; SystemClock.sleep(500)) try {
                android.os.Bundle lent = c.getContentResolver().call(android.net.Uri.parse("content://" + door(c)), Door.LEND, null, null);
                IBinder b = lent == null ? null : lent.getBinder("helper");
                if (b != null && b.pingBinder()) return b;
            } catch (RuntimeException e) {
                Log.i(HomeActivity.TAG, "nothing to borrow: " + e.getMessage());
            }
            return null;
        }
        IBinder b = there();
        if (b != null) return ready(b, way.isEmpty() ? "adb" : way);
        String start = "CLASSPATH='" + c.getPackageCodePath() + "' setsid app_process /system/bin --nice-name=" + Butler.NAME + " " + Butler.class.getName() + " " + Process.myUid() + " " + door(c)
                + " </dev/null >/dev/null 2>&1 & sleep 1"; // without the pause it is ended together with the shell
        state = NONE;
        try {
            Adb.run(c, start, ask);
            if ((b = come()) != null) return ready(b, "adb");
            why = "adb: -";
        } catch (IOException e) {
            Log.w(HomeActivity.TAG, "adb: " + e);
            why = "adb: " + e.getMessage();
            if (String.valueOf(e.getMessage()).contains("key")) state = WANTS_KEY;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            int before = state;
            b = Friend.helper(c, ask); // Shizuku
            if (b != null) return ready(b, "Shizuku");
            if (Friend.there(c)) state = WANTS_SHIZUKU;
            else state = before;
        }
        if ((ask || Prefs.on(c, Prefs.ROOT, false)) && root(start)) {
            if ((b = come()) != null) {
                Prefs.of(c).edit().putBoolean(Prefs.ROOT, true).apply();
                return ready(b, "root");
            }
        }
        Log.w(HomeActivity.TAG, "no butler: " + why);
        return null;
    }

    static String door(Context c) { return c.getPackageName() + ".door"; }

    private static IBinder ready(IBinder b, String by) {
        state = READY;
        way = by;
        why = "";
        return b;
    }

    private static IBinder come() {
        for (long end = SystemClock.uptimeMillis() + COMES_MS; SystemClock.uptimeMillis() < end; SystemClock.sleep(100)) {
            IBinder b = there();
            if (b != null) return b;
        }
        return null;
    }

    private static IBinder there() {
        IBinder b = Door.helper;
        if (b != null && b.pingBinder()) return b;
        if (Build.VERSION.SDK_INT >= 30) return null;
        try {
            b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, Butler.NAME);
            return b != null && b.pingBinder() ? b : null;
        } catch (ReflectiveOperationException e) {
            Log.w(HomeActivity.TAG, "services: " + e);
            return null;
        }
    }

    private static boolean root(String command) {
        try {
            java.lang.Process p = new ProcessBuilder("su").redirectErrorStream(true).start();
            try (OutputStream out = p.getOutputStream()) { out.write((command + "\n").getBytes("UTF-8")); }
            return p.waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            Log.i(HomeActivity.TAG, "no root: " + e.getMessage());
            return false;
        }
    }

    /** How dense the display of a window so many pixels wide is: like the screen, but never so that an app has less than the width of a phone. */
    static int dots(Context c, int wide) {
        int own = Prefs.of(c).getInt(Prefs.APP_DOTS, 0);
        if (own > 0) return own;
        if (Build.VERSION.SDK_INT < 30) return 160;
        int screen = c.getResources().getDisplayMetrics().densityDpi;
        return Math.max(120, Math.min(screen, wide * 160 / 360));
    }
}
