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

import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The service of FYT's head units (com.syu.ms). It reads the CAN box itself and tells the outcome as numbered values, many of them the same for every
 * make of car and box. A rule names the number ("property"), "table": "main" for what the head unit itself knows and not the box, and "index" where one
 * number brings several values. With "when" the values are read like the bytes of a message. See docs/PROFILES.md.
 * Option: all (true: hears every number of the box, for those who look for signals).
 */
final class FytSource extends Source {
    static final String APP = "com.syu.ms";
    private static final String SERVICE = "app.ToolkitService", ACTION = "com.syu.ms.toolkit";
    private static final String TOOLKIT = "com.syu.ipc.IRemoteToolkit", MODULE = "com.syu.ipc.IRemoteModule", CALLBACK = "com.syu.ipc.IModuleCallback";
    /** The two parts of the service that are listened to, what a name calls them, and their numbers in the service. */
    private static final int MAIN = 0, BOX = 1;
    private static final String[] PARTS = {"main", "box"};
    private static final int[] MODULES = {0, 7};
    /** The toolkit's call that hands out a part; a part's calls to be told and to be told no more. Call 1 of a part commands the car: never use it. */
    private static final int PART = 1, TELL = 3, STOP = 4;
    /** Numbers of the box go up to here. Listening to the two of LEAVE makes the service behave differently. */
    private static final int LAST = 1200;
    private static final int[] LEAVE = {1019, 1024};
    /** The box's number for [which, value], and the head unit's for the wheel as [where, of how much]. */
    private static final int INFO = 1049, WHEEL = 41;
    private static final int MOST = 16;
    private static final long AGAIN_MS = 4000;
    private static final Pattern NAME = Pattern.compile("(main|box)/(\\d+)(?:/(\\d+)|:(\\d+))?");

    private final Binder[] ears = {new Ear(MAIN), new Ear(BOX)};
    private final IBinder[] parts = new IBinder[2];
    private IBinder toolkit;
    private boolean bound;

    FytSource(CarSignals hub, int number, Profile.Source s) { super(hub, number, s); }

    private final ServiceConnection link = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder b) {
            toolkit = b;
            ask();
        }

        @Override public void onServiceDisconnected(ComponentName name) { // Android connects it again
            toolkit = null;
            parts[MAIN] = parts[BOX] = null;
            hub.steady(FytSource.this, false);
        }
    };

    @Override void start() {
        if (stopped || bound) return;
        try {
            bound = hub.context.bindService(new Intent(ACTION).setComponent(new ComponentName(APP, SERVICE)), link, Context.BIND_AUTO_CREATE);
        } catch (SecurityException e) {
            Log.w(HomeActivity.TAG, "FYT service: " + e);
            is(BLOCKED, e.getMessage());
        }
        if (!bound) hub.main.postDelayed(this::start, AGAIN_MS);
    }

    @Override void stop() {
        for (int p = 0; p < parts.length; p++) if (parts[p] != null) for (int code : codes(p)) call(p, STOP, code);
        parts[MAIN] = parts[BOX] = null;
        if (bound) hub.context.unbindService(link);
        bound = false;
    }

    /** For each part that is not listened to yet: get it and say what is wanted. A part may not be there right after the unit has started. */
    private void ask() {
        if (stopped || toolkit == null) return;
        boolean missing = false;
        for (int p = 0; p < parts.length; p++) {
            Set<Integer> codes = codes(p);
            if (parts[p] != null || codes.isEmpty()) continue;
            parts[p] = part(MODULES[p]);
            if (parts[p] == null) {
                missing = true;
                continue;
            }
            for (int code : codes) call(p, TELL, code);
            hub.steady(this, true); // it tells a value when it changes and not again
        }
        if (missing) hub.main.postDelayed(this::ask, AGAIN_MS);
    }

    private Set<Integer> codes(int part) {
        Set<Integer> codes = new LinkedHashSet<>();
        for (Rule r : what.rules) if (r.table.equals("main") == (part == MAIN)) codes.add(r.property);
        if (part == BOX && what.options.optBoolean("all", false)) for (int code = 0; code < LAST; code++) codes.add(code);
        for (int code : LEAVE) if (part == BOX) codes.remove(code);
        return codes;
    }

    private IBinder part(int module) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInterfaceToken(TOOLKIT);
            in.writeInt(module);
            toolkit.transact(PART, in, out, 0);
            out.readException();
            return out.readStrongBinder();
        } catch (RemoteException | RuntimeException e) {
            Log.w(HomeActivity.TAG, "FYT service, part " + module + ": " + e);
            return null;
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    private void call(int part, int what, int code) {
        Parcel in = Parcel.obtain();
        try {
            in.writeInterfaceToken(MODULE);
            in.writeStrongBinder(ears[part]);
            in.writeInt(code);
            if (what == TELL) in.writeInt(1); // and what it is now
            parts[part].transact(what, in, null, IBinder.FLAG_ONEWAY); // there can be many: do not wait for each
        } catch (RemoteException | RuntimeException e) {
            Log.w(HomeActivity.TAG, "FYT service " + what + " " + code + ": " + e);
        } finally {
            in.recycle();
        }
    }

    /** What one number says now. */
    private void heard(int part, int code, int[] ints) {
        if (stopped || ints == null || ints.length == 0) return;
        String name = PARTS[part] + "/" + code;
        if (part == BOX && code == INFO && ints.length > 1) say(part, code, 0, name + ":" + ints[0], ints[1], ints);
        else if (part == MAIN && code == WHEEL && ints.length > 1 && ints[1] > 0) say(part, code, 0, name, 2.0 * ints[0] / ints[1] - 1, ints); // full lock is -1 or 1
        else if (ints.length == 1) say(part, code, 0, name, ints[0], ints);
        else for (int i = 0; i < ints.length && i < MOST; i++) say(part, code, i, name + "/" + i, ints[i], ints);
    }

    private void say(int part, int code, int index, String name, double value, int[] ints) {
        String text = value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.3f", value);
        boolean asked = false;
        for (Rule r : what.rules) {
            if (r.property != code || r.index != index || r.table.equals("main") != (part == MAIN)) continue;
            float v;
            if (r.framed()) {
                byte[] b = new byte[ints.length];
                for (int i = 0; i < b.length; i++) b[i] = (byte) ints[i];
                if (!r.fits(b, b.length)) continue;
                v = r.read(b, b.length);
            } else v = r.of(value);
            asked = true;
            hub.value(this, r, v, name, text);
        }
        if (!asked) hub.unasked(this, name, text);
    }

    /** What a rule has to say to get the value of this name again; null: not a name of this source. */
    static JSONObject named(String name) {
        Matcher m = NAME.matcher(name);
        if (!m.matches()) return null;
        JSONObject o = new JSONObject();
        try { // in the order in which Lab writes a rule's own, so that the two can be compared
            if (m.group(1).equals("main")) o.put("table", "main");
            o.put("property", Integer.parseInt(m.group(2)));
            if (m.group(3) != null) o.put("index", Integer.parseInt(m.group(3)));
            if (m.group(4) != null) o.put("when", String.format(Locale.ROOT, "%02X", Integer.parseInt(m.group(4)))).put("byte", 1);
        } catch (JSONException | NumberFormatException e) {
            return null;
        }
        return o;
    }

    /** Called by the service with one number: its whole numbers, then fractions and texts, which are not looked at (they can name the car or its owner). */
    private final class Ear extends Binder {
        private final int part;

        Ear(int part) { this.part = part; }

        @Override protected boolean onTransact(int call, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (call != 1) return super.onTransact(call, data, reply, flags);
            data.enforceInterface(CALLBACK);
            int code = data.readInt();
            heard(part, code, data.createIntArray());
            return true;
        }
    }
}
