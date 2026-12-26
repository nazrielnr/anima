package id.anima;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds places by name with Photon (OpenStreetMap data, no account). It gets the words typed and the
 * area rounded to about 1 km, nothing else. Earlier destinations stay on this device.
 */
final class Places {
    private static final int KEPT = 12;
    private static final Pattern NUMBERS = Pattern.compile("\\s*(-?\\d{1,2}\\.\\d+)\\s*[, ]\\s*(-?\\d{1,3}\\.\\d+)\\s*");

    private final SharedPreferences saved;

    Places(Context c) { saved = c.getSharedPreferences("places", Context.MODE_PRIVATE); }

    /** Asks the service: not for the UI thread. lat may be NaN. */
    static List<NavState.Place> search(String words, double lat, double lon) throws Exception {
        List<NavState.Place> out = new ArrayList<>();
        Matcher m = NUMBERS.matcher(words);
        if (m.matches()) {
            out.add(place(words.trim(), Lang.t("Titik koordinat"), Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))));
        } else {
            // Street names are written out in the map data.
            Country k = Country.now;
            String q = k.home() ? words.trim().replaceAll("(?i)\\bjl\\b\\.?", "jalan").replaceAll("(?i)\\bgg\\b\\.?", "gang") : words.trim();
            // The country and a little beyond its borders, unless the car is somewhere else.
            boolean there = Double.isNaN(lat) || lon > k.box[0] - 1 && lon < k.box[2] + 1 && lat > k.box[1] - 1 && lat < k.box[3] + 1;
            String url = "https://photon.komoot.io/api/?limit=8" + (there ? String.format(Locale.US, "&bbox=%.1f,%.1f,%.1f,%.1f", Math.max(-180, k.box[0] - 1), Math.max(-90, k.box[1] - 1), Math.min(180, k.box[2] + 1), Math.min(90, k.box[3] + 1)) : "") + "&q=" + URLEncoder.encode(q, "UTF-8");
            if (!Double.isNaN(lat)) url += String.format(Locale.US, "&lat=%.2f&lon=%.2f&zoom=11", lat, lon);
            read(url, null, out);
        }
        if (!Double.isNaN(lat)) for (NavState.Place p : out) p.away = (float) Route.distance(lat, lon, p.lat, p.lon);
        return out;
    }

    /** Places of one kind near the car, nearest first. Not for the UI thread. */
    static List<NavState.Place> near(Shortcut kind, double lat, double lon) throws Exception {
        List<NavState.Place> out = new ArrayList<>();
        String url = String.format(Locale.US, kind.words() == null
                ? "https://photon.komoot.io/reverse?limit=24&radius=" + kind.radius + "&lat=%.2f&lon=%.2f&osm_tag=" + kind.tag
                : "https://photon.komoot.io/api/?limit=24&zoom=14&lat=%.2f&lon=%.2f&osm_tag=" + kind.tag + "&q=" + kind.words(), lat, lon);
        read(url, Lang.t(kind.label()), out);
        for (NavState.Place p : out) p.away = (float) Route.distance(lat, lon, p.lat, p.lon);
        out.removeIf(p -> p.away > kind.radius * 1300f);
        out.sort((a, b) -> Float.compare(a.away, b.away));
        return out;
    }

    /** Appends what the service answers. unnamed: what to call a place without a name, null for its street or town. */
    private static void read(String url, String unnamed, List<NavState.Place> out) throws Exception {
        JSONArray all = new JSONObject(Weather.get(url)).getJSONArray("features");
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < all.length(); i++) {
            JSONObject f = all.getJSONObject(i), is = f.getJSONObject("properties");
            JSONArray at = f.getJSONObject("geometry").getJSONArray("coordinates");
            String street = is.optString("street"), number = is.optString("housenumber");
            if (!street.isEmpty() && !number.isEmpty()) street += " " + number;
            String name = is.optString("name", unnamed != null ? unnamed : street);
            if (name.isEmpty()) name = is.optString("city", Lang.t("Tempat tanpa nama"));
            Set<String> where = new LinkedHashSet<>();
            for (String s : new String[]{street, is.optString("district"), is.optString("city"), is.optString("state")})
                if (!s.isEmpty() && !s.equals(name)) where.add(s);
            String detail = String.join(", ", where);
            if (seen.add(name + "|" + detail)) out.add(place(name, detail, at.getDouble(1), at.getDouble(0)));
        }
    }

    /** Home or work, or null while the user has not set it. */
    NavState.Place own(Shortcut which) {
        String s = saved.getString("own_" + which.name(), null);
        try { return s == null ? null : read(new JSONObject(s)); } catch (JSONException e) { return null; }
    }

    /** null: it is forgotten. */
    void own(Shortcut which, NavState.Place p) { saved.edit().putString("own_" + which.name(), p == null ? null : write(p).toString()).apply(); }

    static NavState.Place place(String name, String detail, double lat, double lon) {
        NavState.Place p = new NavState.Place();
        p.name = name;
        p.detail = detail;
        p.lat = lat;
        p.lon = lon;
        return p;
    }

    /** Earlier destinations, latest first, that contain the words. */
    List<NavState.Place> known(String words, double lat, double lon) {
        List<NavState.Place> out = new ArrayList<>();
        String w = words.trim().toLowerCase(Locale.ROOT);
        try {
            JSONArray a = new JSONArray(saved.getString("last", "[]"));
            for (int i = 0; i < a.length(); i++) {
                NavState.Place p = read(a.getJSONObject(i));
                if (!(p.name + " " + p.detail).toLowerCase(Locale.ROOT).contains(w)) continue;
                p.known = true;
                if (!Double.isNaN(lat)) p.away = (float) Route.distance(lat, lon, p.lat, p.lon);
                out.add(p);
            }
        } catch (JSONException e) {
            Log.w(HomeActivity.TAG, "places: " + e);
        }
        return out;
    }

    void remember(NavState.Place p) {
        List<NavState.Place> all = known("", Double.NaN, Double.NaN);
        all.removeIf(o -> Route.distance(o.lat, o.lon, p.lat, p.lon) < 40);
        all.add(0, p);
        JSONArray a = new JSONArray();
        for (NavState.Place o : all) if (a.length() < KEPT) a.put(write(o));
        saved.edit().putString("last", a.toString()).apply();
    }

    /** The destination of a running drive, so that it survives a restart; null ends it. */
    void running(NavState.Place p) {
        if (p == null) saved.edit().remove("running").apply();
        else saved.edit().putString("running", write(p).toString()).putLong("since", System.currentTimeMillis()).apply();
    }

    NavState.Place running(long maxAge) {
        String s = saved.getString("running", null);
        if (s == null || Math.abs(System.currentTimeMillis() - saved.getLong("since", 0)) > maxAge) return null;
        try { return read(new JSONObject(s)); } catch (JSONException e) { return null; }
    }

    private static JSONObject write(NavState.Place p) {
        try {
            return new JSONObject().put("name", p.name).put("detail", p.detail).put("lat", p.lat).put("lon", p.lon);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static NavState.Place read(JSONObject o) throws JSONException {
        return place(o.getString("name"), o.optString("detail"), o.getDouble("lat"), o.getDouble("lon"));
    }
}