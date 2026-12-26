package id.anima;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The cars in the list of a head unit's own CAN app, with what has been translated of the way it reads each; tools/headunit_assets.py
 * makes the files in assets/units. None of them has been tried in a car. No Android classes, so the PC can test it.
 */
final class CarList {
    /** The id of the profile that is written when one of these cars is chosen. */
    static final String PROFILE = "headunit";

    /** The family of head units whose list this is: "nwd" or "fyt". */
    final String unit;
    /** How many signals every car of this list tells. */
    final int common;
    final List<Showroom.Car> cars = new ArrayList<>();
    /** What the makes of this list are called. */
    final Map<String, String> makes = new LinkedHashMap<>();
    private final JSONObject shapes;
    private final JSONArray readers;

    CarList(String text) throws JSONException {
        JSONObject o = new JSONObject(text);
        unit = o.getString("unit");
        common = o.getJSONArray("common").length();
        JSONObject named = o.getJSONObject("makes");
        for (Iterator<String> i = named.keys(); i.hasNext(); ) {
            String k = i.next();
            makes.put(k, named.getString(k));
        }
        shapes = o.getJSONObject("shapes");
        readers = o.getJSONArray("readers");
        JSONArray a = o.getJSONArray("cars");
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < a.length(); i++) {
            JSONArray r = a.getJSONArray(i);
            Showroom.Car c = new Showroom.Car();
            c.list = this;
            c.make = r.getString(0);
            c.model = r.getString(1);
            c.span(r.getString(2));
            c.variant = r.getString(3);
            c.canbox = r.getString(4);
            c.reader = r.getInt(5);
            c.key = r.getString(6);
            c.shape = r.getString(7);
            c.told = r.getInt(8);
            c.unit = c.gearbox = c.by = c.updated = c.body = c.profileSum = c.model3d = c.modelSum = "";
            c.energy = "fuel";
            // the same car keeps the same name when the list grows
            c.id = unit + "-" + Integer.toHexString((c.make + '|' + c.model + '|' + r.getString(2) + '|' + c.variant + '|' + c.canbox + '|' + c.key).hashCode());
            // two that the list cannot tell apart by name still are two
            while (!taken.add(c.id)) c.id += "x";
            cars.add(c);
        }
    }

    /** The profile that reads this car: the one of the head unit, with what this car's reader adds to it. */
    JSONObject profile(Showroom.Car c, String name) throws JSONException {
        JSONObject out = new JSONObject().put("format", Profile.FORMAT).put("id", PROFILE).put("name", name).put("extends", unit)
                .put("note", Lang.f("Dari daftar mobil head unit %s: %s (%s). Belum dicoba di mobil.", unit.toUpperCase(Locale.ROOT), c.canbox, c.key));
        JSONObject car = shapes.optJSONObject(c.shape);
        if (car != null) out.put("car", car);
        if (c.reader >= 0) out.put("sources", readers.getJSONArray(c.reader));
        return out;
    }
}
