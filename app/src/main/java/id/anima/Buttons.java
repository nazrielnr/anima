package id.anima;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The keys of the steering wheel, and any others the car has. A head unit passes them on in one of three ways, and all three are heard here:
 * as a key of Android (seen while the launcher is in front, and everywhere with KeyService), as a message of its own ("buttons" in a profile),
 * or as a number among the car's signals ("steering_key"). What the user has not mapped goes on as if nobody had been listening.
 */
final class Buttons {
    interface Doer { void act(String what); }
    /** from: what was pressed. */
    interface Learner { void heard(String from); }

    private static final String KEY = "key:", CAST = "cast:", SIGNAL = "signal:";
    /** Behind the name of a key that is held. */
    private static final String HELD = "+";
    private static final long HOLD_MS = 550;
    /** Messages by which common head units tell of a key, and where in them its number stands. */
    private static final String[][] KNOWN = {{"com.microntek.irkeydown", "keyCode"}, {"com.nwd.action.ACTION_OS_KEY_VALUE", "extra_key_name"}};

    /** The one that listens, for KeyService. */
    static Buttons now;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Doer doer;
    private final Map<String, String> map = new LinkedHashMap<>();
    private final Map<String, String> extras = new LinkedHashMap<>();
    private Learner learner;
    private boolean listening;
    /** The key that is down, and whether what holding it means has been done. */
    private String down;
    private boolean did;
    private long downAt;
    private float signal = Float.NaN;

    Buttons(Context c, Doer doer) {
        context = c;
        this.doer = doer;
    }

    // ---- what is mapped

    static Map<String, String> read(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json != null) try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) out.put(a.getJSONArray(i).getString(0), a.getJSONArray(i).getString(1));
        } catch (JSONException e) {
            Log.w(HomeActivity.TAG, "buttons: " + e);
        }
        return out;
    }

    static String write(Map<String, String> all) {
        JSONArray a = new JSONArray();
        for (Map.Entry<String, String> e : all.entrySet()) a.put(new JSONArray().put(e.getKey()).put(e.getValue()));
        return a.toString();
    }

    static String held(String from) { return from + HELD; }
    static boolean isHeld(String from) { return from.endsWith(HELD); }

    /** What the user reads: which key it is. */
    static String name(String from) {
        boolean held = isHeld(from);
        String s = held ? from.substring(0, from.length() - 1) : from;
        if (s.startsWith(KEY)) {
            String n = KeyEvent.keyCodeToString(Integer.parseInt(s.substring(KEY.length()).split("/")[0]));
            s = n.startsWith("KEYCODE_") ? n.substring(8).replace('_', ' ') : Lang.f("Kode %s", s.substring(KEY.length()));
        } else s = Lang.f("Kode %s", s.substring(s.lastIndexOf(':') + 1));
        return held ? s + " · " + Lang.t("ditahan") : s;
    }

    /** Takes over the user's map, before it what the car's profile says. */
    void load(Profile p) {
        map.clear();
        extras.clear();
        for (String[] k : KNOWN) extras.put(k[0], k[1]);
        JSONArray own = p.json.optJSONArray("buttons");
        for (int i = 0; own != null && i < own.length(); i++) {
            JSONObject o = own.optJSONObject(i);
            if (o == null) continue;
            if (o.has("broadcast")) extras.put(o.optString("broadcast"), o.optString("extra"));
            if (o.has("key") && o.has("do")) map.put(o.optString("key"), o.optString("do"));
        }
        map.putAll(read(Prefs.text(context, Prefs.BUTTONS, null)));
        if (listening) {
            stop();
            start();
        }
    }

    void start() {
        IntentFilter f = new IntentFilter();
        for (String a : extras.keySet()) f.addAction(a);
        context.registerReceiver(casts, f);
        listening = true;
        now = this;
    }

    void stop() {
        if (listening) context.unregisterReceiver(casts);
        listening = false;
        if (now == this) now = null;
    }

    void learn(Learner l) { learner = l; }

    // ---- what is heard

    /** True if it is one of ours, so that nobody else gets it. */
    boolean key(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK && learner == null || code == KeyEvent.KEYCODE_UNKNOWN && e.getScanCode() == 0) return false;
        String from = KEY + code + (code == KeyEvent.KEYCODE_UNKNOWN ? "/" + e.getScanCode() : "");
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) Bench.key(from, KeyEvent.keyCodeToString(code));
        if (learner != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) heard(from);
            return true;
        }
        if (!map.containsKey(from) && !map.containsKey(from + HELD)) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN) press(from, e.getRepeatCount());
        else release(from);
        return true;
    }

    private void press(String from, int repeat) {
        String held = map.get(from + HELD), what = map.get(from);
        if (repeat == 0 || !from.equals(down)) {
            down = from;
            did = false;
            downAt = SystemClock.uptimeMillis();
            if (held == null) {
                did = true;
                act(what);
            } else main.postDelayed(holds, HOLD_MS);
        } else if (held == null && what != null && what.startsWith(Act.VOLUME)) act(what); // goes on while it is held
    }

    private final Runnable holds = () -> {
        if (down == null || did) return;
        did = true;
        act(map.get(down + HELD));
    };

    private void release(String from) {
        main.removeCallbacks(holds);
        if (from.equals(down) && !did && SystemClock.uptimeMillis() - downAt < 5000) act(map.get(from));
        down = null;
    }

    /** A message or a signal has no end. */
    private void once(String from) {
        Bench.key(from, null);
        if (learner != null) heard(from);
        else if (map.containsKey(from)) act(map.get(from));
    }

    private void heard(String from) {
        Learner l = learner;
        learner = null;
        l.heard(from);
    }

    private void act(String what) { if (what != null) doer.act(what); }

    private final BroadcastReceiver casts = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Bundle b = i.getExtras();
            String name = extras.get(i.getAction());
            Object v = b == null || name == null ? null : b.get(name);
            if (v != null) once(CAST + i.getAction() + ":" + v);
        }
    };

    /** Something about the car has changed: a number that stands for a key may be among it. */
    void look(CarState s) {
        float v = s.more[Extra.of("steering_key").slot];
        if (v == signal || Float.isNaN(v) && Float.isNaN(signal)) return;
        signal = v;
        if (v > 0) once(SIGNAL + Math.round(v));
    }

    /** All that is mapped, in the order in which it was. */
    List<Map.Entry<String, String>> all() { return new ArrayList<>(map.entrySet()); }
}
