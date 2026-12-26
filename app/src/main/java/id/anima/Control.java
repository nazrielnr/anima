package id.anima;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * The one way in which the launcher asks for something instead of only listening: a key for the air conditioning can be sent on as the message that the
 * head unit's own app understands. A profile has to describe it ("controls"), only the names below exist, the user has to allow it in the settings,
 * and it is sent only by a finger on the key. Nothing is ever written to the CAN bus itself.
 */
final class Control {
    static final String POWER = "ac_on", AUTO = "ac_auto", RECIRCLE = "ac_recirculate", FRONT = "ac_front_defrost", REAR = "ac_rear_defrost", SYNC = "ac_sync", MODE = "ac_mode",
            FAN = "ac_fan", LEFT = "ac_left", RIGHT = "ac_right", SEAT_LEFT = "seat_heat_left", SEAT_RIGHT = "seat_heat_right";
    private static final Set<String> NAMES = new HashSet<>(Arrays.asList(POWER, AUTO, RECIRCLE, FRONT, REAR, SYNC, MODE, MODE + "_0", MODE + "_1", MODE + "_2", MODE + "_3", MODE + "_4", FAN + "_up", FAN + "_down", LEFT + "_up", LEFT + "_down", RIGHT + "_up", RIGHT + "_down", SEAT_LEFT, SEAT_RIGHT));

    /** A played car, which does at once what it is asked for; null for a real one. */
    static CarState demo;

    private Control() { }

    /** The profile knows how to ask for it. */
    static boolean known(String name) { return demo != null || Vehicle.now.controls != null && NAMES.contains(name) && Vehicle.now.controls.has(name); }

    static boolean any() {
        for (String n : NAMES) if (known(n)) return true;
        return false;
    }

    static boolean allowed(Context c) { return demo != null || Prefs.on(c, Prefs.CONTROLS, false); }

    private static void play(String name) {
        if (name.startsWith(MODE + "_")) {
            demo.more[Extra.of(MODE).slot] = name.charAt(name.length() - 1) - '0';
            return;
        }
        int by = name.endsWith("_up") ? 1 : name.endsWith("_down") ? -1 : 0;
        Extra e = Extra.of(by == 0 ? name : name.substring(0, name.lastIndexOf('_')));
        float v = Float.isNaN(demo.more[e.slot]) ? e.min : demo.more[e.slot];
        demo.more[e.slot] = by != 0 ? Mat.clamp(v + by * (e.measure == Reading.HEAT ? .5f : 1), e.min, e.max) : v >= e.max ? 0 : v + 1;
    }

    static void send(Context c, String name) {
        if (demo != null) {
            play(name);
            return;
        }
        if (!known(name) || !allowed(c)) return;
        JSONObject o = Vehicle.now.controls.optJSONObject(name);
        String action = o == null ? "" : o.optString("broadcast");
        if (action.isEmpty()) return;
        Intent i = new Intent(action);
        if (o.has("package")) i.setPackage(o.optString("package"));
        JSONObject extras = o.optJSONObject("extras");
        if (extras != null) for (Iterator<String> k = extras.keys(); k.hasNext(); ) {
            String key = k.next();
            Object v = extras.opt(key);
            if (v instanceof Boolean) i.putExtra(key, (Boolean) v);
            else if (v instanceof Integer) i.putExtra(key, (Integer) v);
            else if (v instanceof Number) i.putExtra(key, ((Number) v).floatValue());
            else if (String.valueOf(v).startsWith("byte:")) i.putExtra(key, Byte.parseByte(String.valueOf(v).substring(5)));
            else i.putExtra(key, String.valueOf(v));
        }
        try {
            c.sendBroadcast(i);
        } catch (RuntimeException e) {
            Log.w(HomeActivity.TAG, "control " + name + ": " + e);
        }
    }
}
