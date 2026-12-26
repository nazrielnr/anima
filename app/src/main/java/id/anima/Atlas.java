package id.anima;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.util.Log;

import org.json.JSONException;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What the launcher knows about countries: the list of them, and what has been fetched for each. Roads to find a way without a network are files of BRouter, five
 * degrees large, which neighbours share. Signs, exits and toll gates are packs of one country, see tools/countries.py. The map itself needs no country.
 */
final class Atlas {
    static final int ROADS = 0, SIGNS = 1, TOLLS = 2, KINDS = 3;
    static final String[] KIND = {"roads", "signs", "tolls"};
    static final String ROAD_DATA = "https://brouter.de/brouter/segments4/", END = ".rd5";
    private static final String PACKS = "https://github.com/" + BuildConfig.REPO + "/releases/download/countries/", INDEX = "index.json", RULES = "roadsigns.json", HOME = "id";
    /** What must stay free on the disk. */
    private static final long SPARE = 200L << 20;

    private Atlas() { }

    private static volatile List<Country> all = Collections.emptyList();

    static File folder(Context c) { return new File(c.getFilesDir(), "nav/packs"); }
    static File roads(Context c) { return new File(c.getFilesDir(), "nav/roads"); }
    static File pack(Context c, String country, int kind) { return new File(folder(c), country + "-" + KIND[kind] + ".zip"); }

    static List<Country> all(Context c) {
        if (!all.isEmpty()) return all;
        File newer = new File(folder(c), INDEX);
        for (int i = 0; i < 2; i++) try (InputStream in = i == 0 ? new FileInputStream(newer) : c.getAssets().open("countries/" + INDEX)) {
            List<Country> read = Country.read(Garage.text(in));
            rules(c, read);
            return all = read;
        } catch (IOException | JSONException e) {
            if (i == 1) Log.w(HomeActivity.TAG, "countries: " + e);
        }
        return all;
    }

    /** The signs of each country: as fetched, or as they came with the launcher, whichever are newer. */
    private static void rules(Context c, List<Country> to) {
        String came = null, fetched = null;
        try (InputStream in = c.getAssets().open("countries/" + RULES)) {
            came = Garage.text(in);
        } catch (IOException e) {
            Log.w(HomeActivity.TAG, RULES + ": " + e);
        }
        File newer = new File(folder(c), RULES);
        if (newer.exists()) try (InputStream in = new FileInputStream(newer)) {
            fetched = Garage.text(in);
        } catch (IOException e) {
            Log.w(HomeActivity.TAG, RULES + ": " + e);
        }
        boolean first = Country.updated(fetched).compareTo(Country.updated(came)) >= 0;
        for (String text : first ? new String[]{fetched, came} : new String[]{came, fetched}) if (text != null) try {
            Country.rules(to, text);
            return;
        } catch (JSONException e) {
            Log.w(HomeActivity.TAG, RULES + ": " + e);
        }
    }

    static Country of(Context c, String id) {
        for (Country k : all(c)) if (k.id.equals(id)) return k;
        return null;
    }

    /** The country that the user has chosen, or the one in which the unit seems to be: two capitals, or nothing. */
    static String where(Context c) {
        String id = Prefs.text(c, Prefs.COUNTRY, "auto");
        if (id.equals("auto")) {
            String net = "";
            try {
                android.telephony.TelephonyManager t = (android.telephony.TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
                if (t != null) net = t.getNetworkCountryIso();
            } catch (RuntimeException ignored) { } // a unit without a phone
            id = net != null && net.length() == 2 ? net : java.util.Locale.getDefault().getCountry();
        }
        return id.toUpperCase(java.util.Locale.ROOT);
    }

    static void settle(Context c) {
        Country k = of(c, where(c).toLowerCase(java.util.Locale.ROOT));
        if (k == null) k = new Country();
        if (k.looks().equals(Country.now.looks())) return;
        Country.now = k;
        Country.changes++;
    }

    /** Not for the UI thread: the newest list. */
    static void renew(Context c) throws IOException {
        String text = Fetch.text(PACKS + INDEX);
        try {
            List<Country> now = Country.read(text);
            if (now.size() < 100) throw new IOException("too short");
            folder(c).mkdirs();
            try (FileOutputStream out = new FileOutputStream(new File(folder(c), INDEX))) { out.write(text.getBytes("UTF-8")); }
            try {
                String signs = Fetch.text(PACKS + RULES);
                Country.rules(now, signs); // only what can be read is kept
                try (FileOutputStream out = new FileOutputStream(new File(folder(c), RULES))) { out.write(signs.getBytes("UTF-8")); }
            } catch (IOException | JSONException e) {
                Log.w(HomeActivity.TAG, RULES + ": " + e); // those that are there stay
            }
            rules(c, now);
            all = now;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** The packs of Indonesia come with the launcher; they are put beside the others once, so that they can be renewed and removed like them. */
    static void unpack(Context c) {
        File done = new File(folder(c), ".unpacked");
        if (done.exists()) return;
        folder(c).mkdirs();
        try {
            for (int kind = SIGNS; kind < KINDS; kind++) try (InputStream in = c.getAssets().open("nav/" + HOME + "-" + KIND[kind] + ".zip"); FileOutputStream out = new FileOutputStream(pack(c, HOME, kind))) { copy(in, out); }
            done.createNewFile();
        } catch (IOException e) {
            Log.w(HomeActivity.TAG, "packs: " + e);
        }
    }

    private static void copy(InputStream in, java.io.OutputStream out) throws IOException {
        byte[] b = new byte[1 << 16];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
    }

    // ---- what is in the packs

    interface Line { void of(String line); }

    static long cell(double lat, double lon) { return (long) Math.floor(lat) * 1000 + (long) Math.floor(lon); }

    /** All cells that come nearer to a place than so many degrees. */
    static Set<Long> cells(double lat, double lon, double reach) {
        Set<Long> all = new HashSet<>();
        for (int y = -1; y < 2; y += 2) for (int x = -1; x < 2; x += 2) all.add(cell(lat + y * reach, lon + x * reach));
        return all;
    }

    /** Reads all lines of those cells, from every country that is there. */
    static void read(File folder, int kind, Set<Long> cells, Line to) {
        String[] names = folder.list();
        if (names == null) return;
        java.util.Arrays.sort(names);
        for (String n : names) if (n.endsWith("-" + KIND[kind] + ".zip")) try (ZipFile z = new ZipFile(new File(folder, n))) {
            for (long cell : cells) {
                long lat = Math.round(cell / 1000.), lon = cell - lat * 1000;
                ZipEntry e = z.getEntry(lon + "_" + lat);
                if (e == null) continue;
                try (BufferedReader in = new BufferedReader(new InputStreamReader(z.getInputStream(e), "UTF-8"), 65536)) {
                    for (String line; (line = in.readLine()) != null; ) if (!line.isEmpty()) to.of(line);
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.w(HomeActivity.TAG, n + ": " + e);
        }
    }

    // ---- what is there, and how much it is

    /** only: of the roads just these, or null. */
    private static List<File> files(Context c, Country k, int kind, List<String> only) {
        List<File> out = new ArrayList<>();
        if (kind == ROADS) for (String r : only == null ? k.roads : only) out.add(new File(roads(c), r + END));
        else out.add(pack(c, k.id, kind));
        return out;
    }

    private static long size(Country k, int kind, File f) {
        if (kind == SIGNS) return k.signs;
        if (kind == TOLLS) return k.tolls;
        synchronized (Country.SIZES) {
            Long n = Country.SIZES.get(f.getName().replace(END, ""));
            return n == null ? 0 : n;
        }
    }

    /** Bytes: [0] all of it, [1] what of it is there already. 0, 0: there is nothing to fetch. */
    static long[] sizes(Context c, Country k, int kind, List<String> only) {
        long[] n = new long[2];
        for (File f : files(c, k, kind, only)) {
            long all = f.exists() ? f.length() : size(k, kind, f);
            n[0] += all;
            if (f.exists()) n[1] += all;
        }
        return n;
    }

    static long free(Context c) {
        try {
            return new StatFs(c.getFilesDir().getPath()).getAvailableBytes();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Takes it off the disk; roads that a neighbour with a pack of its own also needs stay. Returns whether some of them did. */
    static boolean remove(Context c, Country k, int kind) {
        boolean kept = false;
        Set<String> needed = new HashSet<>();
        if (kind == ROADS) for (Country o : all(c)) if (!o.id.equals(k.id) && pack(c, o.id, SIGNS).exists()) needed.addAll(o.roads);
        for (File f : files(c, k, kind, null)) {
            if (needed.contains(f.getName().replace(END, "")) && f.exists()) kept = true;
            else {
                f.delete();
                new File(f.getPath() + ".part").delete();
            }
        }
        return kept;
    }

    // ---- fetching

    /** What is being fetched, one country at a time. */
    static final class Job {
        final Country country;
        final long all;
        volatile long done;
        volatile boolean stop, over;
        /** Why it did not work, or null. */
        volatile String trouble;
        Job(Country c, long all) { country = c; this.all = all; }
    }

    static volatile Job job;

    /** kinds: which of the three. again: also what is there already, to have it newer. then: on the UI thread, when it is over. */
    static void fetch(Context c, Country k, boolean[] kinds, List<String> only, boolean again, Runnable then) {
        if (job != null && !job.over) return;
        List<String> urls = new ArrayList<>();
        List<File> to = new ArrayList<>();
        List<Long> sizes = new ArrayList<>();
        long sum = 0;
        for (int kind = 0; kind < KINDS; kind++) if (kinds[kind]) for (File f : files(c, k, kind, only)) {
            long n = size(k, kind, f);
            if (n == 0 || f.exists() && !again) continue;
            urls.add((kind == ROADS ? ROAD_DATA : PACKS) + f.getName());
            to.add(f);
            sizes.add(n);
            sum += n;
        }
        Job j = job = new Job(k, sum);
        Handler main = new Handler(Looper.getMainLooper());
        roads(c).mkdirs();
        folder(c).mkdirs();
        if (free(c) < sum + SPARE) {
            j.trouble = Lang.f("Ruang tidak cukup: perlu %s, tersisa %s.", bytes(sum), bytes(free(c)));
            j.over = true;
            main.post(then);
            return;
        }
        new Thread(() -> {
            long before = 0;
            try {
                for (int i = 0; i < urls.size(); i++) {
                    long base = before;
                    Fetch.file(urls.get(i), to.get(i), null, (n, all) -> {
                        j.done = base + n;
                        return !j.stop;
                    });
                    before += sizes.get(i);
                    j.done = before;
                }
            } catch (Fetch.Stopped e) {
                j.trouble = null;
            } catch (IOException e) {
                j.trouble = Lang.f("Berhenti: %s. Ketuk unduh untuk melanjutkan.", e.getMessage());
                Log.w(HomeActivity.TAG, "country " + k.id + ": " + e);
            }
            j.over = true;
            main.post(then);
        }, "country").start();
    }

    static String bytes(long n) { return n >= 1L << 30 ? Units.number(n / 1073741824f, 1) + " GB" : n >= 1 << 20 ? Units.number(n / 1048576f, n < 10 << 20 ? 1 : 0) + " MB" : Math.max(1, n >> 10) + " KB"; }

    /** Takes in a pack from a file, such as from a USB stick: CC-signs.zip or CC-tolls.zip. Returns the country's name. */
    static String take(Context c, File f, String name) throws IOException {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([a-z]{2})-(signs|tolls)\\.zip").matcher(name.toLowerCase(java.util.Locale.ROOT));
        if (!m.find()) throw new IOException(Lang.t("Nama berkasnya harus seperti my-signs.zip"));
        try (ZipFile z = new ZipFile(f)) {
            for (java.util.Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) if (!e.nextElement().getName().matches("-?\\d{1,3}_-?\\d{1,2}")) throw new IOException(Lang.t("Bukan paket negara"));
        }
        folder(c).mkdirs();
        try (InputStream in = new FileInputStream(f); FileOutputStream out = new FileOutputStream(pack(c, m.group(1), m.group(2).equals("signs") ? SIGNS : TOLLS))) { copy(in, out); }
        Country k = of(c, m.group(1));
        return k == null ? m.group(1) : k.title();
    }
}
