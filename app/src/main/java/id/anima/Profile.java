package id.anima;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * A car as a file: what it is like, and how each of its signals is heard. See docs/PROFILES.md.
 * No Android classes, so the PC can test it.
 */
final class Profile {
    /** The newest form of these files that is understood. */
    static final int FORMAT = 1;

    /** One place from which signals come. The first one in the list that speaks of a signal and is alive is believed. */
    static final class Source {
        final String id, type;
        final JSONObject options;
        final Framing framing;
        final List<Rule> rules = new ArrayList<>();

        Source(JSONObject o) throws JSONException {
            type = o.getString("type");
            id = o.optString("id", type);
            options = o;
            framing = new Framing(o.optJSONObject("frame"));
            JSONArray a = o.optJSONArray("rules");
            for (int i = 0; a != null && i < a.length(); i++) try {
                rules.add(new Rule(a.getJSONObject(i)));
            } catch (JSONException e) {
                throw new JSONException("source \"" + id + "\", rule " + (i + 1) + ": " + e.getMessage());
            }
        }
    }

    interface Library {
        /** The text of the profile with this name. */
        String read(String id) throws IOException;
    }

    final String id, name, note;
    final Vehicle vehicle;
    final List<Source> sources = new ArrayList<>();
    /** What this car does not have or tells wrongly, see Switch. */
    final List<String> off = new ArrayList<>();
    /** All of it in one, with what it takes from others. */
    final JSONObject json;

    Profile(JSONObject o) throws JSONException {
        if (o.optInt("format", 1) > FORMAT) throw new JSONException("made for a newer version of the launcher");
        json = o;
        id = o.getString("id");
        String called = o.optString("name", id);
        name = Lang.t(called); // those that come with the launcher speak its language
        note = o.optString("note", "");
        vehicle = Vehicle.read(name, o.optJSONObject("car"));
        vehicle.controls = o.optJSONObject("controls");
        JSONArray own = o.optJSONArray("signals");
        for (int i = 0; own != null && i < own.length(); i++) Extra.declare(own.getJSONObject(i));
        JSONArray no = o.optJSONArray("off");
        for (int i = 0; no != null && i < no.length(); i++) off.add(no.getString(i));
        JSONArray a = o.optJSONArray("sources");
        for (int i = 0; a != null && i < a.length(); i++) sources.add(new Source(a.getJSONObject(i)));
    }

    static Profile read(String text, Library library) throws IOException {
        try {
            return new Profile(whole(new JSONObject(text), library, 0));
        } catch (JSONException e) {
            throw new IOException("profile: " + e.getMessage(), e);
        }
    }

    /** The profile together with the one that it extends. */
    static JSONObject whole(JSONObject o, Library library, int depth) throws JSONException, IOException {
        String parent = o.optString("extends", "");
        if (parent.isEmpty()) return o;
        if (depth > 4) throw new JSONException("extends goes round in circles");
        return merge(whole(new JSONObject(library.read(parent)), library, depth + 1), o);
    }

    /** What the child says counts, and where both have a source of the same id, the child's rules come first and the parent's still hold for all other signals. */
    static JSONObject merge(JSONObject parent, JSONObject child) throws JSONException {
        JSONObject out = new JSONObject(parent.toString());
        for (Iterator<String> i = child.keys(); i.hasNext(); ) {
            String k = i.next();
            if (k.equals("extends") || k.equals("sources") || k.equals("car") || k.equals("signals")) continue;
            out.put(k, child.get(k));
        }
        JSONObject car = child.optJSONObject("car");
        if (car != null) {
            JSONObject all = out.optJSONObject("car");
            if (all == null) all = new JSONObject();
            for (Iterator<String> i = car.keys(); i.hasNext(); ) {
                String k = i.next();
                all.put(k, car.get(k));
            }
            out.put("car", all);
        }
        JSONArray named = child.optJSONArray("signals");
        if (named != null) {
            JSONArray both = out.optJSONArray("signals");
            if (both == null) both = new JSONArray();
            for (int i = 0; i < named.length(); i++) both.put(named.get(i)); // the later one counts
            out.put("signals", both);
        }
        JSONArray mine = child.optJSONArray("sources"), theirs = out.optJSONArray("sources"), all = new JSONArray();
        if (mine == null) return out;
        List<String> done = new ArrayList<>();
        for (int i = 0; i < mine.length(); i++) {
            JSONObject s = mine.getJSONObject(i), other = find(theirs, name(s));
            done.add(name(s));
            all.put(other == null || s.optBoolean("replace", false) ? s : joined(other, s));
        }
        for (int i = 0; theirs != null && i < theirs.length(); i++) if (!done.contains(name(theirs.getJSONObject(i)))) all.put(theirs.getJSONObject(i));
        return out.put("sources", all);
    }

    private static String name(JSONObject source) { return source.optString("id", source.optString("type")); }

    private static JSONObject find(JSONArray a, String id) throws JSONException {
        for (int i = 0; a != null && i < a.length(); i++) if (name(a.getJSONObject(i)).equals(id)) return a.getJSONObject(i);
        return null;
    }

    private static JSONObject joined(JSONObject parent, JSONObject child) throws JSONException {
        JSONObject out = new JSONObject(parent.toString());
        for (Iterator<String> i = child.keys(); i.hasNext(); ) {
            String k = i.next();
            if (!k.equals("rules")) out.put(k, child.get(k));
        }
        JSONArray mine = child.optJSONArray("rules"), theirs = parent.optJSONArray("rules"), rules = new JSONArray();
        List<String> told = new ArrayList<>();
        for (int i = 0; mine != null && i < mine.length(); i++) {
            rules.put(mine.getJSONObject(i));
            told.add(mine.getJSONObject(i).optString("signal") + mine.getJSONObject(i).optString("when"));
        }
        for (int i = 0; theirs != null && i < theirs.length(); i++) {
            JSONObject r = theirs.getJSONObject(i);
            if (!told.contains(r.optString("signal") + r.optString("when"))) rules.put(r);
        }
        return out.put("rules", rules);
    }
}
