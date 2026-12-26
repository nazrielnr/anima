package id.anima;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONException;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Brings Anima up to date: asks GitHub for the releases, fetches the file for this unit, checks it against the release's checksums and hands it to
 * Android, which asks the user and installs it. Android takes it only if it is signed with the same key as what is installed.
 */
public final class Updater extends BroadcastReceiver {
    /** What the last look found; null: nothing newer, or nobody has looked. */
    static volatile Update found;
    static volatile boolean looking, looked, stop;
    /** Why the last look did not get through, or null. */
    static volatile String trouble;
    /** How much of the file is here, or -1: none is being fetched. */
    static volatile float part = -1;

    /** Asks on a thread of its own and runs then on that thread when it knows. */
    static void look(Runnable then) {
        if (looking) return;
        looking = true;
        trouble = null;
        new Thread(() -> {
            try {
                found = Update.newer(Fetch.text(Update.releases(BuildConfig.REPO)), BuildConfig.VERSION_NAME, Build.SUPPORTED_ABIS);
                looked = true;
            } catch (IOException | JSONException e) {
                trouble = e.getMessage();
            }
            looking = false;
            then.run();
        }, "update").start();
    }

    /** Not for the UI thread. Fetches it and asks Android to install it. */
    static void install(Context c, Update u, Fetch.Progress p) throws IOException {
        String sum = Update.sum(Fetch.text(u.sums), u.name);
        if (sum == null) throw new IOException("no checksum for " + u.name);
        File file = new File(c.getCacheDir(), "update.apk");
        Fetch.file(u.url, file, sum, p);
        PackageInfo of = c.getPackageManager().getPackageArchiveInfo(file.getPath(), 0);
        if (of == null || !of.packageName.equals(c.getPackageName())) throw new IOException("not Anima: " + u.name);
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(file); OutputStream out = session.openWrite("anima.apk", 0, file.length())) {
                byte[] b = new byte[1 << 16];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                session.fsync(out);
            }
            // Android fills in how it went, so this one may be changed; only Android gets it, and the receiver is closed to others.
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Updater.class), flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw new IOException(e.getMessage(), e);
        } finally {
            file.delete();
        }
    }

    /** What Android says about the installation. */
    @Override public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_SUCCESS || status == PackageInstaller.STATUS_FAILURE_ABORTED) return; // aborted: the user said no
        String why = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            try {
                if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (RuntimeException e) {
                why = e.getMessage();
            }
        }
        Log.w(HomeActivity.TAG, "update: " + status + " " + why);
        Toast.makeText(c, status == PackageInstaller.STATUS_FAILURE_CONFLICT ? Lang.t("Tanda tangannya berbeda dari yang terpasang. Hapus Anima, lalu pasang dari halaman rilis.")
                : Lang.f("Gagal memasang: %s", why), Toast.LENGTH_LONG).show();
    }
}
