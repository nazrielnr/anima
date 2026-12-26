package id.anima;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The cars that others have already mapped: each with its profile and, if it has one, its 3D model. The list comes with the launcher, so there is something to
 * choose without a network; the newest one is fetched from the project's own pages when the user opens it. See catalog/README.md.
 */
final class Showroom {
    /** PROVEN: its numbers have been compared with the car's own instruments; WORKS: its contributor drives with it; START: only what the maker says about the car, the sensors are still to be mapped. */
    static final int START = 0, WORKS = 1, PROVEN = 2;
    private static final String HOME = "cars/", INDEX = "index.json";
    private static final String[] BASES = {"https://raw.githubusercontent.com/" + BuildConfig.REPO + "/main/catalog/", "https://cdn.jsdelivr.net/gh/" + BuildConfig.REPO + "@main/catalog/"};

    static final class Car {
        String id, make, model, unit, gearbox, energy, by, updated, profileSum, model3d, modelSum, body;
        int from, to, status;
        long size;
        final List<String> signals = new ArrayList<>();
        /** Only of a car in a head unit's own list: that list, what reads this one in it (-1: what every car there tells), and how much it tells. */
        CarList list;
        int reader = -1, told;
        String variant = "", canbox = "", key = "", shape = "";
        private String words;

        /** "2014-", "2007-2011", "2020" or nothing. */
        void span(String years) {
            if (years.isEmpty()) return;
            int cut = years.indexOf('-');
            from = year(cut < 0 ? years : years.substring(0, cut));
            to = cut < 0 ? from : year(years.substring(cut + 1));
        }

        private static int year(String s) { return s.trim().matches("(19|20)\\d\\d") ? Integer.parseInt(s.trim()) : 0; }

        String years() { return from == 0 ? "" : to == from ? String.valueOf(from) : from + "–" + (to == 0 ? Lang.t("sekarang") : String.valueOf(to)); }
        boolean fits(String asked) {
            if (words == null) words = (Showroom.brand(make) + " " + make + " " + model + " " + unit + " " + years() + " " + canbox + " " + variant).toLowerCase(Locale.ROOT);
            String all = words;
            for (String w : asked.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
                if (w.matches("(19|20)\\d\\d")) {
                    int y = Integer.parseInt(w);
                    if (from != 0 && (y < from || to != 0 && y > to)) return false;
                } else if (!all.contains(w)) return false;
            }
            return true;
        }
    }

    private Showroom() { }

    private static List<Brand> brands = new ArrayList<>();
    /** What the makes are called that only the lists of the head units name. */
    private static final Map<String, String> names = new ConcurrentHashMap<>();
    static String brand(String make) {
        for (Brand b : brands) if (b.id.equals(make)) return b.name;
        String called = names.get(make);
        if (called != null) return called;
        return make.isEmpty() ? make : Character.toUpperCase(make.charAt(0)) + make.substring(1);
    }
    static Brand sign(String make) {
        for (Brand b : brands) if (b.id.equals(make)) return b;
        return null;
    }

    static List<Car> read(String text) throws JSONException {
        List<Car> out = new ArrayList<>();
        JSONArray a = new JSONObject(text).getJSONArray("cars");
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Car c = new Car();
            c.id = o.getString("id");
            if (!c.id.matches("[a-z0-9-]{1,64}")) continue;
            c.make = o.optString("make");
            c.model = o.optString("model", c.id);
            c.from = o.optInt("from");
            c.to = o.optInt("to");
            c.unit = o.optString("unit");
            c.gearbox = o.optString("transmission");
            c.energy = o.optString("energy", "fuel");
            c.body = o.optString("body");
            c.by = o.optString("by");
            c.updated = o.optString("updated");
            String s = o.optString("status");
            c.status = s.equals("proven") ? PROVEN : s.equals("works") ? WORKS : START;
            c.profileSum = o.optString("profileSha256");
            c.model3d = o.optString("model3d");
            c.modelSum = o.optString("modelSha256");
            c.size = o.optLong("size");
            JSONArray n = o.optJSONArray("signals");
            for (int k = 0; n != null && k < n.length(); k++) c.signals.add(n.getString(k));
            out.add(c);
        }
        return out;
    }

    /** What is there without a network: the list fetched last, or that of this version. */
    static List<Car> kept(Context c) {
        brands = Brand.all(c);
        File f = new File(c.getFilesDir(), "showroom.json");
        for (int i = 0; i < 2; i++) try (InputStream in = i == 0 ? new FileInputStream(f) : c.getAssets().open(HOME + INDEX)) {
            return read(Garage.text(in));
        } catch (IOException | JSONException e) {
            if (i == 1) Log.w(HomeActivity.TAG, "cars: " + e);
        }
        return new ArrayList<>();
    }

    /** Not for the UI thread. */
    static List<Car> fresh(Context c) throws IOException {
        String text = Fetch.text(BASES[0] + HOME + INDEX, BASES[1] + HOME + INDEX);
        try {
            List<Car> all = read(text);
            try (FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), "showroom.json"))) { out.write(text.getBytes("UTF-8")); }
            return all;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** The lists of head units' own apps that suit this family; both when the launcher cannot tell which it is. */
    static String[] lists(String family) {
        if (family.equals(HeadUnit.NWD) || family.equals(HeadUnit.FYT)) return new String[]{family};
        return family.equals(HeadUnit.OTHER) ? new String[]{HeadUnit.NWD, HeadUnit.FYT} : new String[0];
    }

    /** The cars of those lists. They are long: not for the UI thread. */
    static List<Car> units(Context c) {
        List<Car> out = new ArrayList<>();
        for (String family : lists(HeadUnit.family(c))) try (InputStream in = c.getAssets().open("units/" + family + ".json")) {
            CarList u = new CarList(Garage.text(in, 1 << 24));
            names.putAll(u.makes);
            out.addAll(u.cars);
        } catch (IOException | JSONException e) {
            Log.w(HomeActivity.TAG, "units: " + e);
        }
        return out;
    }

    /**
     * Whether the car's mapping can be used on a head unit of this family: there are signals, and they were heard on the same kind of unit. Else only what is said
     * about the car itself counts, and the signals stay as the unit is read.
     */
    static boolean reads(Car car, String family) { return !car.signals.isEmpty() && !family.equals(HeadUnit.OTHER) && car.unit.toLowerCase(Locale.ROOT).contains(family); }

    /** The part of a car's profile that is about the car and not about how it is heard. */
    static JSONObject about(String profile) throws JSONException {
        JSONObject out = new JSONObject(profile);
        for (String k : new String[]{"id", "extends", "sources", "note"}) out.remove(k);
        return out;
    }

    /** Not for the UI thread. Fetches all that belongs to the car and makes it the one that counts; returns what went wrong without being in the way, or null. */
    static String take(Context c, Car car, Fetch.Progress p) throws IOException {
        if (car.list != null) {
            try {
                Garage.take(c, car.list.profile(car, (brand(car.make) + " " + car.model + " " + car.years()).trim()).toString());
            } catch (JSONException e) {
                throw new IOException(e);
            }
            Prefs.of(c).edit().putString(Prefs.PROFILE, CarList.PROFILE).remove(Prefs.CAR_SPEC).remove(Prefs.MODEL).remove(Prefs.MODEL_TURN).putString(Prefs.CAR, car.id + "@").commit();
            return null;
        }
        String profile = null;
        File f = new File(c.getCacheDir(), "car.json");
        IOException last = null;
        for (String base : BASES) try {
            Fetch.file(base + HOME + car.id + "/profile.json", f, car.profileSum, null);
            try (InputStream in = new FileInputStream(f)) { profile = Garage.text(in); }
            break;
        } catch (IOException e) {
            last = e;
        }
        if (profile == null) try (InputStream in = c.getAssets().open(HOME + car.id + "/profile.json")) { // that of this version is better than none
            profile = Garage.text(in);
        } catch (IOException e) {
            throw last;
        }
        last = null;
        String model = "";
        if (!car.model3d.isEmpty()) {
            model = car.id + ".glb";
            File to = new File(Cars.folder(c), model);
            if (!to.exists() || !car.modelSum.equalsIgnoreCase(Fetch.sum(to))) {
                for (String base : BASES) try {
                    Fetch.file(base + HOME + car.id + "/" + new File(car.model3d).getName(), to, car.modelSum, p);
                    last = null;
                    break;
                } catch (Fetch.Stopped e) {
                    throw e;
                } catch (IOException e) {
                    last = e;
                }
                if (last != null) model = ""; // the car runs without it, with the shape that its profile names
            }
        }
        SharedPreferences p0 = Prefs.of(c);
        SharedPreferences.Editor e = p0.edit().putString(Prefs.MODEL, model).remove(Prefs.MODEL_TURN);
        try {
            if (reads(car, HeadUnit.family(c))) e.putString(Prefs.PROFILE, Garage.take(c, profile)).remove(Prefs.CAR_SPEC);
            else {
                // a profile that came with the car taken before goes with it; one that the user has chosen stays
                if (cameWithACar(p0)) e.remove(Prefs.PROFILE);
                e.putString(Prefs.CAR_SPEC, about(profile).toString());
            }
        } catch (JSONException bad) {
            throw new IOException(bad);
        }
        e.putString(Prefs.CAR, car.id + "@" + car.profileSum).commit(); // what the user has mapped stays: it is the same car and the same unit
        return last == null ? null : Lang.f("Profil dipakai, tetapi model 3D gagal diunduh: %s", last.getMessage());
    }

    /** Whether the profile that counts came with the car chosen before, and so goes with it. */
    static boolean cameWithACar(SharedPreferences p) {
        String profile = p.getString(Prefs.PROFILE, Garage.AUTO);
        return profile.equals(CarList.PROFILE) || p.getString(Prefs.CAR, "").startsWith(profile + "@");
    }

    /** Puts all that others need for this car into one file to hand in; returns it. */
    static File pack(Context c, String make, String model, String years, String by) throws IOException {
        Profile p = Garage.now(c);
        String name = (make + "-" + model + "-" + years).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        String[] y = years.split("\\D+");
        File folder = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), f = new File(folder, "anima-" + name + ".zip");
        folder.mkdirs();
        try {
            JSONObject profile = new JSONObject(p.json.toString()).put("format", Profile.FORMAT).put("id", name).put("name", Showroom.brand(make) + " " + model + " " + years);
            profile.remove("extends");
            profile.remove("note");
            JSONObject car = new JSONObject().put("id", name).put("make", make).put("model", model).put("from", y.length > 0 && !y[0].isEmpty() ? Integer.parseInt(y[0]) : 0)
                    .put("to", y.length > 1 ? Integer.parseInt(y[1]) : y.length > 0 && !y[0].isEmpty() ? Integer.parseInt(y[0]) : 0).put("unit", HeadUnit.name(c) + ", Android " + android.os.Build.VERSION.RELEASE).put("status", "works").put("by", by).put("licence", "CC0-1.0")
                    .put("updated", new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new java.util.Date()));
            String own = Prefs.text(c, Prefs.MODEL, "");
            File glb = own.endsWith(".glb") ? new File(Cars.folder(c), new File(own).getName()) : null;
            if (glb != null && glb.exists()) car.put("model3d", "model.glb");
            ZipOutputStream out;
            try {
                out = new ZipOutputStream(new FileOutputStream(f));
            } catch (IOException e) { // no leave to write there
                out = new ZipOutputStream(new FileOutputStream(f = new File(Garage.folder(c), f.getName())));
            }
            try (ZipOutputStream z = out) {
                z.putNextEntry(new ZipEntry(name + "/car.json"));
                z.write(car.toString(2).getBytes("UTF-8"));
                z.putNextEntry(new ZipEntry(name + "/profile.json"));
                z.write(profile.toString(2).getBytes("UTF-8"));
                if (glb != null && glb.exists()) {
                    z.putNextEntry(new ZipEntry(name + "/model.glb"));
                    byte[] b = new byte[1 << 16];
                    try (InputStream in = new FileInputStream(glb)) { for (int n; (n = in.read(b)) > 0; ) z.write(b, 0, n); }
                }
            }
            return f;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }
}
