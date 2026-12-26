package id.anima;

import org.json.JSONArray;
import org.json.JSONObject;

/** What the launcher has to know about the car itself; a profile says it, and the user can change it. No Android classes, so the PC can test it. */
final class Vehicle {
    static final int FUEL = 0, ELECTRIC = 1, HYBRID = 2;

    /** The car that this process shows. Set before anything is drawn, and whenever another one is chosen. */
    static volatile Vehicle now = new Vehicle();

    String name = "";
    /** Its make, if the profile says so; else it is looked for in the name. */
    String brand = "";
    int energy = FUEL;
    /** Litres: what the tank holds, from where on it is time to fill up, and when that shows itself for the first time. */
    float tank = 50, reserve = 7, soon = 12;
    /** Percent: the same for the battery that drives the car. */
    float batteryReserve = 10, batterySoon = 20;
    /** Metres between the axles, turns of the steering wheel for one of the front wheels, and the radius of a wheel. */
    float wheelbase = 2.6f, steering = 15.5f, wheel = .33f;
    /** kPa: below the first a tyre wants air, below the second it is dangerous, above the third it is too hard. */
    int tyreLow = 200, tyreFlat = 172, tyreHigh = 300;
    /** The gears of an automatic gearbox from the first one on, and the least ratio at which each is believed; turns a minute for each km/h if a gear were 1:1. Empty: the gear is not worked out. */
    float[] gears = {}, gearsLeast = {};
    float direct;
    /** Which 3D model stands for it, and its colour. */
    String model = "suv";
    int paint = 0xff272b2f;

    /** How the head unit is asked for something about the air conditioning, see Control; null: not at all. */
    JSONObject controls;

    /** The driver shifts; and how many gears there are to show. */
    boolean manual;
    int steps = 6;

    boolean electric() { return energy == ELECTRIC; }

    /** Takes over what the "car" part of a profile names. */
    static Vehicle read(String name, JSONObject o) {
        Vehicle v = new Vehicle();
        v.name = name;
        if (o == null) return v;
        String e = o.optString("energy", "fuel");
        v.energy = e.equals("electric") ? ELECTRIC : e.equals("hybrid") ? HYBRID : FUEL;
        v.tank = number(o, "tank", v.tank, 1, 1000);
        v.reserve = number(o, "tankReserve", Math.round(v.tank * .13f), 0, v.tank);
        v.soon = number(o, "tankSoon", Math.round(v.tank * .23f), 0, v.tank);
        v.wheelbase = number(o, "wheelbase", v.wheelbase, 1.2f, 8);
        v.steering = number(o, "steeringRatio", v.steering, 5, 40);
        v.wheel = number(o, "wheelRadius", v.wheel, .2f, .7f);
        v.tyreLow = (int) number(o, "tyreLow", v.tyreLow, 50, 1000);
        v.tyreFlat = (int) number(o, "tyreFlat", v.tyreFlat, 30, 1000);
        v.tyreHigh = (int) number(o, "tyreHigh", v.tyreHigh, 80, 1200);
        v.gears = numbers(o.optJSONArray("gears"));
        v.gearsLeast = numbers(o.optJSONArray("gearsLeast"));
        v.direct = number(o, "rpmPerKmh", 0, 0, 500);
        if (v.direct <= 0 || v.gears.length == 0) v.gears = v.gearsLeast = new float[0];
        else if (v.gearsLeast.length != v.gears.length) v.gearsLeast = between(v.gears);
        v.manual = o.optString("transmission", "automatic").equals("manual");
        v.steps = (int) number(o, "gearCount", v.gears.length > 0 ? v.gears.length : v.steps, 1, 9);
        v.model = o.optString("model", v.model);
        v.brand = o.optString("brand", "");
        v.paint = color(o.optString("paint", null), v.paint);
        return v;
    }

    /** Without measured limits a gear begins half way to the next one. */
    private static float[] between(float[] g) {
        float[] least = new float[g.length];
        for (int i = 0; i < g.length; i++) least[i] = i + 1 < g.length ? (float) Math.sqrt(g[i] * g[i + 1]) : g[i] * .88f;
        return least;
    }

    private static float number(JSONObject o, String key, float other, float least, float most) {
        double v = o.optDouble(key, other);
        return v >= least && v <= most ? (float) v : other;
    }

    private static float[] numbers(JSONArray a) {
        if (a == null) return new float[0];
        float[] out = new float[a.length()];
        for (int i = 0; i < out.length; i++) out[i] = (float) a.optDouble(i, 0);
        return out;
    }

    /** "#rrggbb", or the other colour. */
    static int color(String s, int other) {
        if (s == null || !s.matches("#[0-9a-fA-F]{6}")) return other;
        return 0xff000000 | Integer.parseInt(s.substring(1), 16);
    }
}
