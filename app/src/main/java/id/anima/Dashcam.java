package id.anima;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import android.view.Surface;

/** The launcher's end of DashcamService. */
final class Dashcam {
    /** The dashcam's own app, in whose place the launcher's view stands; and what that is called where apps have a name. */
    static final String THEIRS = "com.fvision.camera", APP = "id.anima.dashcam";

    /** Opens its window, see GuestView. */
    static Intent intent() { return new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(APP, "")); }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Called on the main thread: the service can be given a surface, and what is known of the dashcam has changed. */
    private final Runnable ready, news;
    /** An incident has just been kept, see Shelf. */
    private final java.util.function.IntConsumer happened;
    private volatile IBinder service;
    private boolean bound;
    /** See DashFrame. */
    int state = DashFrame.WAITS;

    private final Binder told = new Binder() {
        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) {
            if (code != DashcamService.STATE && code != DashcamService.HAPPENED) return false;
            int s = in.readInt();
            main.post(() -> {
                if (service == null) return;
                if (code == DashcamService.STATE) state(s);
                else happened.accept(s);
            });
            return true;
        }
    };

    private final ServiceConnection link = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            if (!bound) return;
            service = b;
            ready.run();
        }

        /** Its process has ended, most likely because the dashcam was pulled out. Android starts it again. */
        @Override public void onServiceDisconnected(ComponentName n) {
            service = null;
            state(DashFrame.WAITS);
        }
    };

    Dashcam(Context c, Runnable ready, Runnable news, java.util.function.IntConsumer happened) {
        context = c;
        this.ready = ready;
        this.news = news;
        this.happened = happened;
    }

    private void state(int to) {
        if (state == (state = to)) return;
        news.run();
    }

    /** From now on it films, whether its window is seen or not, also when the launcher is not in front. */
    void open() {
        if (bound) return;
        state = DashFrame.WAITS;
        Intent i = new Intent(context, DashcamService.class);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (IllegalStateException e) {
            Log.w(HomeActivity.TAG, "dashcam: " + e);
        }
        bound = context.bindService(i, link, Context.BIND_AUTO_CREATE);
        if (!bound) Log.w(HomeActivity.TAG, "dashcam: no service");
    }

    /** The launcher goes; the films go on. */
    void close() {
        if (!bound) return;
        show(null, 0);
        bound = false;
        service = null;
        context.unbindService(link);
    }

    /** Where the pictures are to be drawn, and what colour lies around them. null: nowhere; once this returns nothing is drawn there any more. */
    void show(Surface s, int ground) {
        IBinder b = service;
        if (b == null) return;
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeStrongBinder(told);
            in.writeInt(ground);
            in.writeInt(s != null ? 1 : 0);
            if (s != null) s.writeToParcel(in, 0);
            b.transact(DashcamService.SHOW, in, out, 0);
        } catch (RemoteException e) {
            Log.w(HomeActivity.TAG, "dashcam: " + e);
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    boolean is(int what) { return (state & what) != 0; }

    /** One of the service's commands with a number. */
    void tell(int code, int what) {
        IBinder b = service;
        if (b == null) return;
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInt(what);
            b.transact(code, in, out, 0);
        } catch (RemoteException e) {
            Log.w(HomeActivity.TAG, "dashcam: " + e);
        } finally {
            in.recycle();
            out.recycle();
        }
    }
}
