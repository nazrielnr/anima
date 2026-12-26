package id.anima;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** All profiles of cars: those that come with the launcher and the user's own ones, and which of them counts. */
final class Garage {
    static final String AUTO = "auto";
    private static final String ASSETS = "profiles", END = ".json";
    private static final int LARGEST = 1 << 20;

    /** One profile in the list. */
    static final class Entry {
        String id, name, note;
        boolean own;
        /** How many signals its sources tell. */
        int signals;
    }

    private Garage() { }

    /** Where the user's own ones lie; other apps and a computer can put some there. */
    static File folder(Context c) {
        File f = c.getExternalFilesDir("profiles");
        if (f == null) f = new File(c.getFilesDir(), "profiles");
        f.mkdirs();
        return f;
    }

    static String text(InputStream in) throws IOException { return text(in, LARGEST); }

    static String text(InputStream in, int largest) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) {
            out.write(b, 0, n);
            if (out.size() > largest) throw new IOException("too large");
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String read(Context c, String id) throws IOException {
        if (!id.matches("[A-Za-z0-9._-]{1,64}")) throw new IOException("not a name of a profile: " + id);
        File own = new File(folder(c), id + END);
        try (InputStream in = own.exists() ? new FileInputStream(own) : c.getAssets().open(ASSETS + "/" + id + END)) { return text(in); }
    }

    static Profile load(Context c, String id) throws IOException {
        // A profile of one's own that extends the one of the same name means the one that came with the launcher.
        return Profile.read(read(c, id), parent -> {
            if (!parent.equals(id)) return read(c, parent);
            try (InputStream in = c.getAssets().open(ASSETS + "/" + parent + END)) { return text(in); }
        });
    }

    static List<Entry> all(Context c) {
        List<Entry> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        String[] own = folder(c).list(), made = null;
        try {
            made = c.getAssets().list(ASSETS);
        } catch (IOException ignored) { }
        for (int i = 0; i < 2; i++) {
            String[] names = i == 0 ? own : made;
            if (names != null) for (String n : names) {
                String id = n.endsWith(END) ? n.substring(0, n.length() - END.length()) : "";
                if (id.isEmpty() || id.startsWith("_") || seen.contains(id)) continue; // _: only a part for others
                try {
                    Profile p = load(c, id);
                    Entry e = new Entry();
                    e.id = id;
                    e.name = p.name;
                    e.note = p.note;
                    e.own = i == 0;
                    Set<String> told = new HashSet<>();
                    for (Profile.Source o : p.sources) for (Rule r : o.rules) told.add(r.signal != null ? r.signal.id : r.extra.id);
                    told.removeAll(p.off);
                    e.signals = told.size();
                    seen.add(id);
                    out.add(e);
                } catch (IOException e) {
                    Log.w(HomeActivity.TAG, id + ": " + e.getMessage());
                }
            }
        }
        Collections.sort(out, (a, b) -> a.own != b.own ? a.own ? -1 : 1 : a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /**
     * The cars of one's own among all profiles: put there by the user, or by an AI that mapped the car from their computer (tools/probe.py push). Not
     * those that the launcher wrote there itself for a car chosen from a list.
     */
    static List<Entry> cars(Context c, List<Entry> all, Set<String> catalog) {
        Set<String> there = new HashSet<>();
        for (Entry e : all) there.add(e.id);
        SharedPreferences p = Prefs.of(c);
        String now = p.getString(Prefs.PROFILE, AUTO), car = p.getString(Prefs.CAR, "");
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) {
            if (!e.own || e.id.equals(CarList.PROFILE) || car.startsWith(e.id + "@")) continue;
            // what "share this profile" has written beside one that is here is not a second car
            boolean copy = e.id.endsWith("-custom") && there.contains(e.id.substring(0, e.id.length() - 7));
            if (e.id.equals(now) || !catalog.contains(e.id) && !copy) out.add(e);
        }
        return out;
    }

    /** Whether what counts now is a car of one's own, and no car from a list stands on top of it. */
    static boolean custom(Context c) {
        SharedPreferences p = Prefs.of(c);
        String id = p.getString(Prefs.PROFILE, AUTO);
        return !p.contains(Prefs.CAR_SPEC) && own(c, id) && !p.getString(Prefs.CAR, "").startsWith(id + "@");
    }

    private static boolean own(Context c, String id) { return !id.equals(CarList.PROFILE) && new File(folder(c), id + END).exists(); }

    /** Makes this profile the one that counts. One of one's own is a car by itself, so a car that was chosen from a list goes. */
    static void use(Context c, String id) {
        SharedPreferences p = Prefs.of(c);
        SharedPreferences.Editor e = p.edit().putString(Prefs.PROFILE, id);
        if (own(c, id) && !p.getString(Prefs.CAR, "").startsWith(id + "@") && (p.contains(Prefs.CAR_SPEC) || p.contains(Prefs.CAR)))
            e.remove(Prefs.CAR_SPEC).remove(Prefs.CAR).remove(Prefs.MODEL).remove(Prefs.MODEL_TURN);
        e.commit();
    }

    static String chosen(Context c) {
        String id = Prefs.of(c).getString(Prefs.PROFILE, AUTO);
        return id.equals(AUTO) ? HeadUnit.profile(c) : id;
    }

    /**
     * Earlier versions took the whole profile of a car of the catalog, also of one without a single signal, and so the head unit was not read any more.
     * Such a choice is put right: the car stays, the signals are read as the unit asks.
     */
    static void mend(Context c) {
        SharedPreferences p = Prefs.of(c);
        String id = p.getString(Prefs.PROFILE, AUTO);
        if (id.equals(AUTO) || p.contains(Prefs.CAR_SPEC) || !p.getString(Prefs.CAR, "").startsWith(id + "@")) return;
        try {
            if (!load(c, id).sources.isEmpty()) return;
            p.edit().remove(Prefs.PROFILE).putString(Prefs.CAR_SPEC, Showroom.about(read(c, id)).toString()).commit();
        } catch (IOException | JSONException e) {
            Log.w(HomeActivity.TAG, id + ": " + e.getMessage());
        }
    }

    /** The profile that counts, with what the user has set on top of it. Always one, or the launcher could not open. */
    static Profile now(Context c) {
        SharedPreferences p = Prefs.of(c);
        Profile out = null;
        for (String id : new String[]{chosen(c), "generic"}) try {
            out = load(c, id);
            break;
        } catch (IOException e) {
            Log.w(HomeActivity.TAG, id + ": " + e.getMessage());
        }
        try {
            if (out == null) out = new Profile(new JSONObject().put("id", "generic"));
            String car = p.getString(Prefs.CAR_SPEC, null);
            if (car != null) out = new Profile(Profile.merge(out.json, new JSONObject(car)));
            String mine = p.getString(Prefs.CHANGES, null);
            if (mine != null) out = new Profile(Profile.merge(out.json, new JSONObject(mine)));
        } catch (JSONException e) {
            Log.w(HomeActivity.TAG, "own changes: " + e.getMessage());
        }
        return out;
    }

    /** What the user has added to the profile: rules of their own, and numbers of the car. */
    static JSONObject changes(Context c) {
        try {
            return new JSONObject(Prefs.of(c).getString(Prefs.CHANGES, "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    static void change(Context c, JSONObject to) { Prefs.of(c).edit().putString(Prefs.CHANGES, to.length() == 0 ? null : to.toString()).apply(); }

    /** All from which this car is heard: what the profile names, and what the user has connected. */
    static List<Profile.Source> sources(Context c, Profile profile) {
        List<Profile.Source> all = new ArrayList<>(profile.sources);
        SharedPreferences p = Prefs.of(c);
        try {
            String obd = p.getString(Prefs.OBD, "off");
            if (!obd.equals("off")) {
                JSONObject o = plug(c, profile, "obd", "_obd");
                o.put("link", obd).put("address", p.getString(Prefs.OBD_ADDRESS, "")).put("host", p.getString(Prefs.OBD_HOST, "192.168.0.10")).put("port", p.getInt(Prefs.OBD_PORT, 35000));
                replace(all, new Profile.Source(o));
            }
            String net = p.getString(Prefs.NET, "off");
            if (!net.equals("off")) {
                JSONObject o = plug(c, profile, "network", null);
                o.put("link", net).put("host", p.getString(Prefs.NET_HOST, "192.168.4.1")).put("port", p.getInt(Prefs.NET_PORT, 3333));
                replace(all, new Profile.Source(o));
            }
        } catch (IOException | JSONException e) {
            Log.w(HomeActivity.TAG, "sources: " + e.getMessage());
        }
        return all;
    }

    /** The source of this kind in the profile, or the one that is usual. */
    private static JSONObject plug(Context c, Profile profile, String type, String usual) throws IOException, JSONException {
        for (Profile.Source s : profile.sources) if (s.type.equals(type)) return new JSONObject(s.options.toString());
        if (usual == null) return new JSONObject().put("type", type).put("id", type);
        JSONObject o = new JSONObject(read(c, usual)).getJSONArray("sources").getJSONObject(0);
        // Rules of the user's own for a source that the profile itself does not have.
        JSONArray own = changes(c).optJSONArray("sources");
        for (int i = 0; own != null && i < own.length(); i++) if (own.getJSONObject(i).optString("type").equals(type)) {
            JSONArray rules = own.getJSONObject(i).optJSONArray("rules");
            for (int k = 0; rules != null && k < rules.length(); k++) o.getJSONArray("rules").put(rules.get(k));
        }
        return o;
    }

    private static void replace(List<Profile.Source> all, Profile.Source s) {
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(s.id)) {
            all.set(i, s);
            return;
        }
        all.add(s);
    }

    /** Takes a profile in from a file that the user has chosen; returns its id. */
    static String take(Context c, String text) throws IOException {
        Profile p = Profile.read(text, parent -> read(c, parent));
        if (!p.id.matches("[A-Za-z0-9._-]{1,64}") || p.id.startsWith("_")) throw new IOException("id: a-z, 0-9, - . _");
        save(new File(folder(c), p.id + END), text);
        return p.id;
    }

    /** Writes the profile that counts now, with all changes, as a file to pass on; returns it. */
    static File give(Context c) throws IOException {
        Profile p = now(c);
        try {
            JSONObject o = new JSONObject(p.json.toString());
            o.put("format", Profile.FORMAT).put("id", p.id + "-custom");
            o.remove("extends");
            File f = new File(folder(c), p.id + "-custom" + END);
            save(f, o.toString(2));
            return f;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private static void save(File f, String text) throws IOException {
        File half = new File(f.getPath() + ".new");
        try (FileOutputStream out = new FileOutputStream(half)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!half.renameTo(f)) throw new IOException("cannot write " + f);
    }
}
