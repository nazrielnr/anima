package id.anima;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

/**
 * The CAN service of NWD's head units. It hands part of what the CAN box says to other apps, in the same form for every make of car: 6E, type, length, data.
 */
final class NwdSource extends Source {
    static final String APP = "com.nwd.can.setting";
    private static final String SERVICE = "com.nwd.can.service.CanService", ACTION = "com.nwd.can.service.impl.carcase.ACTION_CAN_SERVICE";
    private static final String FEATURE = "com.nwd.can.sdk.outer.adil.ICanRemote4OuterFeature", MODEL = "com.nwd.can.sdk.outer.adil.ICanRemoteModelCallback";
    /** Asks the service to tell about doors, steering wheel and the rest of the car, and to stop it. Its calls 1 and 5 write to the box: never use them. */
    private static final int[] TELL = {11, 13, 17}, STOP = {12, 14, 18};
    private static final long AGAIN_MS = 4000;

    private final Binder[] ears = {new Ear(), new Ear(), new Ear()};
    private IBinder service;
    private boolean bound;

    NwdSource(CarSignals hub, int number, Profile.Source s) { super(hub, number, s); }

    private final ServiceConnection link = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder b) {
            service = b;
            for (int i = 0; i < ears.length; i++) call(TELL[i], ears[i]);
        }

        @Override public void onServiceDisconnected(ComponentName name) { service = null; } // Android connects it again
    };

    @Override void start() {
        if (stopped || bound) return;
        try {
            bound = hub.context.bindService(new Intent(ACTION).setComponent(new ComponentName(APP, SERVICE)), link, Context.BIND_AUTO_CREATE);
        } catch (SecurityException e) {
            Log.w(HomeActivity.TAG, "CAN service: " + e);
            is(BLOCKED, e.getMessage());
        }
        if (!bound) hub.main.postDelayed(this::start, AGAIN_MS);
    }

    @Override void stop() {
        if (service != null) for (int i = 0; i < ears.length; i++) call(STOP[i], ears[i]);
        if (bound) hub.context.unbindService(link);
        bound = false;
    }

    private void call(int what, IBinder ear) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInterfaceToken(FEATURE);
            in.writeStrongBinder(ear);
            service.transact(what, in, out, 0); // says false even when it has done it
        } catch (RemoteException | RuntimeException e) {
            Log.w(HomeActivity.TAG, "CAN service " + what + ": " + e);
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    /** Called by the service with one message. */
    private final class Ear extends Binder {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code != 1) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(MODEL);
            byte[] b = data.createByteArray();
            if (reply != null) reply.writeNoException();
            if (b != null) hub.bytes(NwdSource.this, -1, b);
            return true;
        }
    }
}
