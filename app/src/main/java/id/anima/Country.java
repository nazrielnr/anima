package id.anima;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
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

    /** Everything is there: what its signs say, its toll roads, and signs that have been worked out for it, down to the names on the pictures in the settings. */
    boolean full() { return signs > 0 && tolls > 0 && places != null; }

    // ---- how its road signs are, as catalog/countries/roadsigns.json says. Until that has been read: as at home.

    /** How a sign that warns looks: a yellow square on its corner, or a triangle, red at its edge on white or on yellow, or black on yellow. */
    static final int DIAMOND = 0, TRIANGLE = 1, YELLOW_TRIANGLE = 2, BLACK_TRIANGLE = 3;
    private static final String[] WARNINGS = {"diamond", "triangle", "yellow-triangle", "black-triangle"};
    /**
     * What a kilometre post looks like: as at home; a white, green or blue plate; the wide green board of Japan; blue and yellow
     * as in Britain; with a yellow head as in India; or the green mile post of the United States.
     */
    static final int HOME_POST = 0, WHITE_POST = 1, GREEN_POST = 2, BLUE_POST = 3, WIDE_POST = 4, BRITISH_POST = 5, INDIAN_POST = 6, MILE_POST = 7;
    private static final String[] POSTS = {"home", "white", "green", "blue", "wide", "british", "indian", "mile"};
    /** The kinds of road, in the order of Route.Way: SMALL, MIDDLE, LARGE, MOTORWAY. */
    static final String[] ROADS = {"local", "secondary", "primary", "motorway"};

    /** "metric", "miles", or "miles-yards" as in Britain: what road signs count in, whatever the user has chosen for the car's own numbers. */
    private String units = "metric";
    private int warning = DIAMOND, post = HOME_POST;
    /** For each kind of road: so many metres before an exit its signs stand over the road. */
    private final int[][] boards = {{1000, 500, 200}, {1000, 500, 200}, {1000, 500, 200}, {1000, 500, 200}};
    /** An exit, two places straight ahead and a toll gate, as they are written there; null: none known. */
    String[] places;

    int warning() { return warning; }
    int post() { return post; }
    boolean miles() { return !units.equals("metric"); }
    int[] boards(int road) { return boards[road]; }

    /** Metres before an exit at which the first of its signs stands on such a road. */
    int farthest(int road) {
        int far = 0;
        for (int metres : boards[road]) far = Math.max(far, metres);
        return far;
    }

    /** All that a painted picture or a sign beside the road depends on. */
    String looks() { return id + left + exit + ahead + word + units + warning + post + Arrays.deepToString(boards) + Arrays.toString(places); }

    /** A distance as its road signs write it: "500 m", "2 km"; in miles "½ MILE" and "600 FT", in Britain "½ m" and "200 yds". */
    String far(int metres) {
        if (!miles()) return metres < 1000 ? metres + " m" : metres % 1000 == 0 ? metres / 1000 + " km" : metres / 100 / 10f + " km";
        boolean british = units.equals("miles-yards");
        if (metres < 300) return Math.round(metres / (british ? .9144f : .3048f) / 100) * 100 + (british ? " yds" : " FT");
        int quarters = Math.round(metres / 402.336f);
        String number = (quarters < 4 ? "" : String.valueOf(quarters / 4)) + new String[]{"", "¼", "½", "¾"}[quarters % 4];
        return number + (british ? " m" : quarters > 4 ? " MILES" : " MILE");
    }

    /** Gives each country its signs: what roadsigns.json says for it, and else what it says for all. */
    static void rules(List<Country> to, String text) throws JSONException {
        JSONObject file = new JSONObject(text), usual = file.getJSONObject("default"), own = file.getJSONObject("countries");
        for (Country c : to) c.rule(usual, own.optJSONObject(c.id));
    }

    private void rule(JSONObject usual, JSONObject own) throws JSONException {
        if (own == null) own = new JSONObject();
        units = own.optString("units", usual.getString("units"));
        warning = number(WARNINGS, own.optString("warning", usual.getString("warning")));
        post = number(POSTS, own.optString("post", usual.getString("post")));
        JSONObject mine = own.optJSONObject("boards"), all = usual.getJSONObject("boards");
        for (int road = 0; road < ROADS.length; road++) {
            // Its own for this kind of road, its own for any road, and else what is usual.
            JSONArray a = mine == null ? null : mine.has(ROADS[road]) ? mine.getJSONArray(ROADS[road]) : mine.optJSONArray("road");
            if (a == null) a = all.has(ROADS[road]) ? all.getJSONArray(ROADS[road]) : all.getJSONArray("road");
            int[] metres = new int[a.length()];
            for (int i = 0; i < metres.length; i++) metres[i] = metres(a.get(i).toString());
            boards[road] = metres;
        }
        JSONArray p = own.optJSONArray("places");
        places = p == null || p.length() != 4 ? null : new String[]{p.getString(0), p.getString(1), p.getString(2), p.getString(3)};
    }

    private static int number(String[] names, String name) throws JSONException {
        for (int i = 0; i < names.length; i++) if (names[i].equals(name)) return i;
        throw new JSONException("not known: " + name);
    }

    /** "500", "500m", "2km", "0.5mi", "600ft" or "200yd", in metres. */
    static int metres(String distance) throws JSONException {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(m|km|mi|ft|yd)?\\s*").matcher(distance);
        if (!m.matches()) throw new JSONException("not a distance: " + distance);
        String unit = m.group(2) == null ? "m" : m.group(2);
        double each = unit.equals("km") ? 1000 : unit.equals("mi") ? 1609.344 : unit.equals("ft") ? .3048 : unit.equals("yd") ? .9144 : 1;
        return (int) Math.round(Double.parseDouble(m.group(1)) * each);
    }

    String title() { return Lang.code.equals("id") ? name : en; }

    /** The day on which a roadsigns.json was written, "" if that cannot be told. */
    static String updated(String text) {
        try {
            return text == null ? "" : new JSONObject(text).optString("updated");
        } catch (JSONException e) {
            return "";
        }
    }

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
