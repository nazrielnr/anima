package id.anima;

import android.os.Environment;
import android.util.Log;

import java.io.File;
import java.io.IOException;

/** Where the dashcam's films can be kept: in the head unit itself or on a memory stick in one of its sockets. Never on the dashcam, which passes for a stick, too. */
final class Disks {
    private static final String FOLDER = "Dashcam";
    private static final long GB = 1L << 30;
    /** For films in the unit, about 14 hours; and what stays free there and on a stick. */
    static final long MOST = 32 * GB, SPARE = 5 * GB, STICK_SPARE = GB / 2;

    private Disks() { }

    static File unit() { return new File(Environment.getExternalStorageDirectory(), FOLDER); }

    /** The first stick that is not the dashcam, or null. */
    static File stick() {
        File[] all = new File("/storage").listFiles();
        if (all != null) for (File s : all) {
            String n = s.getName();
            if (n.equals("emulated") || n.equals("self") || !s.isDirectory() || new File(s, DashFrame.FILE).exists() || s.getTotalSpace() < GB / 2 || !s.canWrite()) continue;
            return new File(s, FOLDER);
        }
        return null;
    }

    /** Whether films can be kept there; makes the folder. */
    static boolean ready(File folder) {
        if (folder == null || !folder.isDirectory() && !folder.mkdirs()) return false;
        try {
            new File(folder, ".nomedia").createNewFile(); // or the unit's video player would list every minute
        } catch (IOException e) {
            Log.w(DashcamService.TAG, folder + ": " + e);
            return false;
        }
        return true;
    }
}
