package id.anima;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** Shizuku, if the user has it: an app that lets others work with the rights of adb's shell. It starts the helper where the unit's own adb is out of reach. */
final class Friend {
    private static final int CODE = 71;
    private static final long WAIT_S = 45;

    private Friend() { }

    static boolean there(Context c) {
        try {
            c.getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return Build.VERSION.SDK_INT >= 23 && running();
        }
    }

    static boolean running() {
        try {
            return Shizuku.pingBinder();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Not for the UI thread. */
    static IBinder helper(Context c, boolean ask) {
        try {
            if (!running() || Shizuku.isPreV11()) return null;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                if (!ask) return null;
                CountDownLatch answer = new CountDownLatch(1);
                Shizuku.OnRequestPermissionResultListener l = (code, result) -> { if (code == CODE) answer.countDown(); };
                Shizuku.addRequestPermissionResultListener(l);
                Shizuku.requestPermission(CODE);
                answer.await(WAIT_S, TimeUnit.SECONDS);
                Shizuku.removeRequestPermissionResultListener(l);
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return null;
            }
            IBinder[] come = {null};
            CountDownLatch made = new CountDownLatch(1);
            Shizuku.bindUserService(new Shizuku.UserServiceArgs(new ComponentName(c.getPackageName(), Butler.class.getName())).daemon(false).processNameSuffix("butler").debuggable(BuildConfig.DEBUG).version(BuildConfig.VERSION_CODE), new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName n, IBinder b) {
                    come[0] = b;
                    made.countDown();
                }
                @Override public void onServiceDisconnected(ComponentName n) { }
            });
            made.await(10, TimeUnit.SECONDS);
            if (come[0] != null) Door.helper = come[0];
            return come[0];
        } catch (RuntimeException | InterruptedException e) {
            Log.w(HomeActivity.TAG, "Shizuku: " + e);
            return null;
        }
    }
}
