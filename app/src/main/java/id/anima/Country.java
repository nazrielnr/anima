package id.anima;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One country of catalog/countries/index.json: how its roads work and what there is to fetch for it. No Android classes, so the PC can test it. */
final class Country {
    /** The one whose roads are drawn. Before the list has been read: as at home, in Indonesia. */
    static volatile Country now = new Country();
    /** Goes up when another one counts: painted signs are then painted anew. */
    static volatile int changes;

    String id = "id", en = "Indonesia", name = "Indonesia", own = "";
    /** Traffic keeps to the left. */
    boolean left = true;
    /** The ground of the sign for an exit and for the road straight ahead; the word above an exit, which may be empty. */
    int exit = 0xff0b7347, ahead = 0xff1557b0;
    String word = "KELUAR";
    /** West, south, east, north; and its middle. */
    double[] box = {94, -11.5, 141.5, 6.5};
    double lat = -2.5, lon = 118;
    /** The files of road data that lie in it. */
    final List<String> roads = new ArrayList<>();
    /** Bytes of what is there to fetch, 0: there is none yet. */
    long signs, tolls;

    boolean home() { return id.equals("id"); }
    String title() { return Lang.code.equals("id") ? name : en; }

    /** Of each file of road data: how large it is. */
    static final Map<String, Long> SIZES = new HashMap<>();

    static List<Country> read(String text) throws JSONException {
        JSONObject all = new JSONObject(text), sizes = all.getJSONObject("roads");
        List<Country> out = new ArrayList<>();
        Map<String, Long> known = new HashMap<>();
        for (java.util.Iterator<String> i = sizes.keys(); i.hasNext(); ) {
            String k = i.next();
            if (k.matches("[EW]\\d{1,3}_[NS]\\d{1,2}")) known.put(k, sizes.getLong(k));
        }
        JSONArray a = all.getJSONArray("countries");
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Country c = new Country();
            c.id = o.getString("id");
            if (!c.id.matches("[a-z]{2}")) continue;
            c.en = o.getString("en");
            c.name = o.optString("name", c.en);
            c.own = o.optString("own");
            c.left = o.optBoolean("left");
            c.exit = Vehicle.color(o.optString("exit", null), 0xff0b7347);
            c.ahead = Vehicle.color(o.optString("ahead", null), c.exit);
            c.word = o.optString("word", "EXIT");
            for (int k = 0; k < 4; k++) c.box[k] = o.getJSONArray("box").getDouble(k);
            c.lat = o.getJSONArray("at").getDouble(0);
            c.lon = o.getJSONArray("at").getDouble(1);
            JSONArray t = o.getJSONArray("tiles");
            for (int k = 0; k < t.length(); k++) if (known.containsKey(t.getString(k))) c.roads.add(t.getString(k));
            c.signs = o.optLong("signs");
            c.tolls = o.optLong("tolls");
            out.add(c);
        }
        synchronized (SIZES) {
            SIZES.clear();
            SIZES.putAll(known);
        }
        return out;
    }
}
