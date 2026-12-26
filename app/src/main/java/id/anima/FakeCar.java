package id.anima;

import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.os.Bundle;
import android.util.Log;

import java.util.Locale;

/**
 * Stands in for the car's signals on an emulator, set by adb:
 * am start -n id.anima/.HomeActivity --es kmh 47 --es rpm 1900 --es lamps low,left
 *
 * drive yes or no, reverse yes or no, gear p, r, d, d1 to d6 or none, kmh, rpm, steering; fuel in litres, engine "degrees,volts,oil";
 * tyres "fl,fr,rl,rr" in kPa; doors: open ones, of fl fr rl rr trunk hood;
 * park: sixteen distances in centimetres, front, rear, left and right, see Park;
 * lamps: lit ones, of small low high fog left right brake belt.
 * song: no to end the made-up music; at: "latitude,longitude,direction", direction may be left out.
 * An empty list is written as "none". What is not named keeps its value.
 *
 * Only while the settings say that the car is a played one: real signals must never be painted over.
 */
final class FakeCar {
    private static final String[] PARTS = {"fl", "fr", "rl", "rr", "trunk", "hood"};
    private static final String[] KEYS = {"drive", "reverse", "gear", "kmh", "rpm", "steering", "fuel", "battery", "engine", "tyres", "doors", "lamps", "park"};
    /** Simpang Lima, Semarang. */
    static final String HOME = "-6.9903,110.4229";

    private FakeCar() { }

    /** Chosen in the settings, or for a try build by adb: --ez demo true, and false to end it. */
    static boolean wanted(Context c, Intent i) {
        boolean trial = (c.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (trial && i.hasExtra("demo")) Prefs.of(c).edit().putBoolean(Prefs.DEMO, i.getBooleanExtra("demo", false)).apply();
        return Prefs.on(c, Prefs.DEMO, false);
    }

    /** A parked car with ordinary values, for the first picture. */
    static void park(CarState s) {
        s.kmh = 0;
        s.rpm = 0;
        if (Vehicle.now.energy != Vehicle.FUEL) {
            s.battery = 72;
            s.range = 288;
            s.power = 0;
        }
        if (!Vehicle.now.electric()) {
            s.fuel = Vehicle.now.tank * .58f;
            s.coolant = 88;
        }
        s.lever = CarState.PARK;
        s.volts = 12.6f;
        if (!Vehicle.now.electric()) {
            s.gearbox = 73;
            s.oil = 74;
        } else s.rpm = -1;
        s.outside = 31;
        for (int i = 0; i < 4; i++) s.tyre[i] = i == 2 ? 196 : 232 + i;
        Object[] more = {"oil_temp", 94, "engine_load", 21, "tyre_temp_fl", 34, "tyre_temp_fr", 35, "tyre_temp_rl", 38, "tyre_temp_rr", 33, "cabin_temp", 26, "ac_left", 22, "ac_right", 23.5f, "ac_fan", 3, "ac_on", 1, "ac_mode", 0, "seat_heat_left", 0, "seat_heat_right", 0};
        for (int i = 0; i < more.length; i += 2) s.more[Extra.of((String) more[i]).slot] = ((Number) more[i + 1]).floatValue();
    }

    /** Takes over what the intent names; says whether it named anything. */
    static boolean apply(Intent i, CarState s) {
        Bundle all = i.getExtras();
        if (all == null) return false;
        boolean any = false;
        for (String key : KEYS) {
            Object v = all.get(key); // --es, --ei and --ef all do
            if (v == null) continue;
            try {
                String text = v.toString().trim();
                set(key, text.toLowerCase(Locale.US), s);
                any = true;
            } catch (RuntimeException e) {
                Log.w(HomeActivity.TAG, "fake car: cannot read " + key + " = " + v);
            }
        }
        return any;
    }

    /** What the parking sensors feel; null: nothing is near. */
    private static void around(CarState s, float[] cm) {
        for (int side = 0; side < Park.SIDES; side++) for (int i = 0; i < Park.EACH; i++) s.more[Extra.of(Park.id(side, i)).slot] = cm == null ? 250 : cm[side * Park.EACH + i];
    }

    /** The place the intent names, else the other one, or null. */
    static Location place(Intent i, String other) {
        String v = i.getStringExtra("at");
        if (v == null) v = other;
        if (v == null) return null;
        try {
            String[] part = v.split(",");
            Location l = new Location("fake");
            l.setLatitude(Double.parseDouble(part[0].trim()));
            l.setLongitude(Double.parseDouble(part[1].trim()));
            if (part.length > 2) l.setBearing(Float.parseFloat(part[2].trim()));
            l.setAccuracy(4);
            l.setTime(System.currentTimeMillis());
            return l;
        } catch (RuntimeException e) {
            Log.w(HomeActivity.TAG, "fake car: cannot read at = " + v);
            return null;
        }
    }

    private static void set(String key, String v, CarState s) {
        switch (key) {
            case "drive": s.driving = v.equals("yes"); break;
            case "reverse": s.reverse = v.equals("yes"); break;
            case "gear":
                s.reverse = v.equals("r");
                s.forward = v.startsWith("d");
                s.shift = v.matches("d[1-6]") ? v.charAt(1) - '0' : 0;
                s.lever = s.reverse ? CarState.REVERSE : s.forward ? CarState.AHEAD : v.equals("p") ? CarState.PARK : CarState.UNKNOWN;
                around(s, s.reverse ? new float[]{190, 210, 230, 205, 128, 74, 46, 92, 140, 118, 96, 88, 210, 190, 150, 132} : null);
                break;
            case "kmh": s.kmh = Float.parseFloat(v); break;
            case "rpm": s.rpm = (int) Float.parseFloat(v); break;
            case "fuel": s.fuel = Float.parseFloat(v); break;
            case "battery":
                s.battery = Float.parseFloat(v);
                s.range = s.battery * 4;
                break;
            case "engine":
                float[] e = numbers(v, 3);
                s.coolant = e[0];
                s.volts = e[1];
                s.oil = (int) e[2];
                break;
            case "tyres":
                float[] t = numbers(v, 4);
                for (int i = 0; i < 4; i++) s.tyre[i] = (int) t[i];
                break;
            case "steering": s.steering = Float.parseFloat(v); break;
            case "park": around(s, numbers(v, 16)); break;
            case "doors": for (int i = 0; i < PARTS.length; i++) s.open[i] = has(v, PARTS[i]); break;
            case "lamps":
                s.smallLamps = has(v, "small");
                s.headlight = has(v, "low");
                s.highBeam = has(v, "high");
                s.fog = has(v, "fog");
                s.leftLit = has(v, "left");
                s.rightLit = has(v, "right");
                s.brake = has(v, "brake");
                s.belt = has(v, "belt");
                break;
            default:
        }
    }

    private static boolean has(String list, String word) { return ("," + list.replace(" ", "") + ",").contains("," + word + ","); }

    private static float[] numbers(String list, int count) {
        String[] part = list.split(",");
        if (part.length != count) throw new IllegalArgumentException(list);
        float[] out = new float[count];
        for (int i = 0; i < count; i++) out[i] = Float.parseFloat(part[i].trim());
        return out;
    }
}
