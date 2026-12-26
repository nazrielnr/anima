package id.anima;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.ContentResolver;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.PhoneStateListener;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.util.Objects;

/** Wi-Fi, mobile network and the phone over Bluetooth, for the status bar and the card under it. Asked now and then; the card can switch them. */
@SuppressLint({"MissingPermission", "WrongConstant"}) // where one has not been given, there is a SecurityException, and that is caught
final class Links {
    private static final long EVERY_MS = 3000, SWITCHING_MS = 2500;
    /** Profiles in which the car is the phone's loudspeaker and headset; hidden in BluetoothProfile. */
    private static final int A2DP_SINK = 11, HEADSET_CLIENT = 16;

    /** The head unit has a Bluetooth of its own beside Android's: whether it runs, how far a phone is connected (from 2 on it is), and its name. */
    private static final String UNIT_RUNS = "key_bt_service_done", UNIT_STATE = "key_bt_state", UNIT_PHONE = "bt_phone_name";

    private final CarState state;
    private final ContentResolver unit;
    private final Runnable changed;
    private final ConnectivityManager net;
    private final WifiManager wifi;
    private final TelephonyManager mobile;
    /** Before Android 9 the strength of the mobile network is not told when asked, only when it changes. */
    private volatile SignalStrength heard;
    private long at = -EVERY_MS, wifiAt = -SWITCHING_MS, blueAt = -SWITCHING_MS;

    Links(Context c, CarState state, Runnable changed) {
        this.state = state;
        this.changed = changed;
        Context app = c.getApplicationContext();
        net = app.getSystemService(ConnectivityManager.class);
        wifi = app.getSystemService(WifiManager.class);
        mobile = app.getSystemService(TelephonyManager.class);
        if (Build.VERSION.SDK_INT < 28 && mobile != null) mobile.listen(new PhoneStateListener() {
            @Override public void onSignalStrengthsChanged(SignalStrength s) { heard = s; }
        }, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS);
        unit = app.getContentResolver();
        state.blueSwitch = Settings.System.getInt(unit, UNIT_RUNS, -1) < 0;
    }

    /** Shown at once; until the car has done it, what it reports is not taken. */
    void wifi(boolean on) {
        wifiAt = SystemClock.elapsedRealtime();
        state.wifiOn = on;
        state.network = null;
        try {
            wifi.setWifiEnabled(on);
        } catch (RuntimeException e) {
            Log.w(HomeActivity.TAG, "wifi: " + e);
        }
        changed.run();
    }

    void bluetooth(boolean on) {
        blueAt = SystemClock.elapsedRealtime();
        state.blueOn = on;
        state.phoneName = null;
        try {
            BluetoothAdapter b = BluetoothAdapter.getDefaultAdapter();
            if (b != null && on) b.enable();
            else if (b != null) b.disable();
        } catch (RuntimeException e) {
            Log.w(HomeActivity.TAG, "bluetooth: " + e);
        }
        changed.run();
    }

    /** The phone that is connected now. */
    private static String name(BluetoothAdapter b) {
        for (BluetoothDevice d : b.getBondedDevices()) try {
            if ((Boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d)) return d.getName();
        } catch (ReflectiveOperationException hidden) { }
        return null;
    }

    /** often: while the card is open. */
    void update(boolean often) {
        long now = SystemClock.elapsedRealtime();
        if (now - at < (often ? 900 : EVERY_MS)) return;
        at = now;
        int w = -1, m = -1;
        boolean p = false, wOn = state.wifiOn, bOn = state.blueOn;
        String network = null, name = null;
        try {
            NetworkInfo on = net.getActiveNetworkInfo();
            if (on != null && on.isConnected()) w = on.getType() == ConnectivityManager.TYPE_WIFI
                    ? WifiManager.calculateSignalLevel(wifi.getConnectionInfo().getRssi(), 4) : on.getType() == ConnectivityManager.TYPE_ETHERNET ? 3 : -1;
            if (now - wifiAt > SWITCHING_MS) wOn = wifi.isWifiEnabled();
            WifiInfo in = wOn ? wifi.getConnectionInfo() : null;
            if (in != null && in.getNetworkId() >= 0 && in.getSSID() != null && !in.getSSID().startsWith("<")) network = in.getSSID().replaceAll("^\"+|\"+$", "");
        } catch (RuntimeException unknown) { }
        try {
            if (mobile != null && mobile.getSimState() == TelephonyManager.SIM_STATE_READY) {
                SignalStrength s = Build.VERSION.SDK_INT >= 28 ? mobile.getSignalStrength() : heard;
                if (s != null) m = s.getLevel();
            }
        } catch (RuntimeException unknown) { }
        if (!state.blueSwitch) {
            bOn = Settings.System.getInt(unit, UNIT_RUNS, 0) == 1;
            p = Settings.System.getInt(unit, UNIT_STATE, 0) >= 2;
            if (p) name = Settings.System.getString(unit, UNIT_PHONE);
        } else try {
            BluetoothAdapter b = BluetoothAdapter.getDefaultAdapter();
            p = b != null && b.isEnabled() && (b.getProfileConnectionState(A2DP_SINK) == BluetoothProfile.STATE_CONNECTED
                    || b.getProfileConnectionState(HEADSET_CLIENT) == BluetoothProfile.STATE_CONNECTED);
            if (now - blueAt > SWITCHING_MS) bOn = b != null && b.isEnabled();
            if (p) name = name(b);
        } catch (RuntimeException unknown) { }
        if (w == state.wifi && m == state.cell && p == state.phone && wOn == state.wifiOn && bOn == state.blueOn
                && Objects.equals(network, state.network) && Objects.equals(name, state.phoneName)) return;
        state.wifiOn = wOn;
        state.blueOn = bOn;
        state.network = network;
        state.phoneName = name;
        state.wifi = w;
        state.cell = m;
        state.phone = p;
        changed.run();
    }

    /** This unit's address in the local network, or null. */
    static String address() {
        try {
            for (java.net.NetworkInterface n : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) for (java.net.InetAddress a : java.util.Collections.list(n.getInetAddresses()))
                if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
        } catch (java.net.SocketException | NullPointerException none) { // no network
        }
        return null;
    }
}
