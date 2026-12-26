package id.anima;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.media.AudioManager;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.provider.Settings;
import android.util.Log;

/**
 * How loud it is: the head unit's own number, 0 to 40, which its knob and the steering wheel set too. Android's volume
 * always stands at its loudest there. Where there is no such number, Android's is used.
 */
final class Volume {
    private static final String NOW = "mcu_system_volume", UNIT = "com.nwd.setting.service", FEATURE = "com.nwd.setting.service.SettingFeature";
    private static final int MOST = 40, SET = 6, SYSTEM = 14; // setAudioParam, AUDIO_PARA_SYSTEM_VOLUME
    private static final int MIDDLE = 8; // after "silent" from the beginning
    /** The unit reports a new volume a little later; until then what was asked for is shown. */
    private static final long SETTLES_MS = 1200;

    private final Context context;
    private final CarState state;
    private final Runnable changed;
    private final AudioManager plain;
    private final boolean unit;
    private IBinder service;
    private boolean bound;
    private long setAt = -SETTLES_MS;
    private int before = -1;

    private final ServiceConnection link = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder b) { service = b; }
        @Override public void onServiceDisconnected(ComponentName name) { service = null; }
    };

    Volume(Context c, CarState state, Runnable changed) {
        context = c;
        this.state = state;
        this.changed = changed;
        plain = c.getSystemService(AudioManager.class);
        unit = Settings.System.getInt(c.getContentResolver(), NOW, -1) >= 0;
        state.volumeMax = unit ? MOST : plain.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
    }

    void start() {
        if (unit) try {
            bound = context.bindService(new Intent(UNIT + ".ACTION_SETTING_SERVICE").setPackage(UNIT), link, Context.BIND_AUTO_CREATE);
        } catch (SecurityException e) {
            Log.w(HomeActivity.TAG, "volume: " + e);
        }
        update();
    }

    void stop() {
        if (bound) context.unbindService(link);
        bound = false;
    }

    /** Now and then: the knob changes it too. */
    void update() {
        if (android.os.SystemClock.elapsedRealtime() - setAt < SETTLES_MS) return;
        int now = unit ? Settings.System.getInt(context.getContentResolver(), NOW, 0) : plain.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (now == state.volume) return;
        state.volume = now;
        changed.run();
    }

    void set(int to) {
        to = Math.max(0, Math.min(state.volumeMax, to));
        if (to == state.volume) return;
        if (!unit) plain.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0);
        else if (!tell(to)) return;
        setAt = android.os.SystemClock.elapsedRealtime();
        state.volume = to;
    }

    private boolean tell(int to) {
        if (service == null) return false;
        Parcel in = Parcel.obtain();
        try {
            in.writeInterfaceToken(FEATURE);
            in.writeInt(SYSTEM);
            in.writeInt(to);
            service.transact(SET, in, null, IBinder.FLAG_ONEWAY); // a moving finger must not wait for it
            return true;
        } catch (RemoteException e) {
            Log.w(HomeActivity.TAG, "volume: " + e);
            return false;
        } finally {
            in.recycle();
        }
    }

    /** Silent, or as loud as before. */
    void mute() {
        if (state.volume > 0) {
            before = state.volume;
            set(0);
        } else set(before > 0 ? before : MIDDLE);
    }
}
