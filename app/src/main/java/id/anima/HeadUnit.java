package id.anima;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.List;

/** Which family of head units this is, told by the makers' own apps on it, and which profile suits it as long as none has been chosen. */
final class HeadUnit {
    static final String NWD = "nwd", FYT = "fyt", MTCD = "mtcd", TOPWAY = "topway", ECARX = "ecarx", AUTOMOTIVE = "automotive", OTHER = "android";
    /** Prefixes of packages that only this family has. */
    private static final String[][] SIGNS = {{NWD, "com.nwd."}, {FYT, "com.syu."}, {MTCD, "com.microntek.", "android.microntek."}, {TOPWAY, "com.tw."}, {ECARX, "com.ecarx.", "ecarx."}};
    private static volatile String family;

    private HeadUnit() { }

    static String family(Context c) {
        if (family == null) family = find(c.getApplicationContext());
        return family;
    }

    private static String find(Context c) {
        PackageManager pm = c.getPackageManager();
        List<ApplicationInfo> all = pm.getInstalledApplications(0);
        for (String[] s : SIGNS) for (ApplicationInfo a : all) {
            if ((a.flags & ApplicationInfo.FLAG_SYSTEM) == 0) continue;
            for (int i = 1; i < s.length; i++) if (a.packageName.startsWith(s[i])) return s[0];
        }
        return pm.hasSystemFeature("android.hardware.type.automotive") ? AUTOMOTIVE : OTHER;
    }

    static String name(Context c) {
        switch (family(c)) {
            case NWD: return "NWD";
            case FYT: return "FYT (com.syu)";
            case MTCD: return "MTCD/MTCE (com.microntek)";
            case TOPWAY: return "TopWay (com.tw)";
            case ECARX: return "ECARX";
            case AUTOMOTIVE: return "Android Automotive";
            default: return "Android";
        }
    }

    /** The profile for this unit when nothing is known about the car. */
    static String profile(Context c) {
        switch (family(c)) {
            case NWD: return "nwd";
            case FYT: return PropertySource.here() ? "automotive" : "fyt";
            case ECARX: return PropertySource.here() ? "geely-ex2" : "generic";
            case AUTOMOTIVE: return "automotive";
            default: return PropertySource.here() ? "automotive" : "generic";
        }
    }

    /** On ECARX's units (Geely) a second display makes the car's own bars crash: there apps open in the launcher only if the user insists. */
    static boolean besideHarms(Context c) { return family(c).equals(ECARX); }

    static String about() { return Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE; }
}
