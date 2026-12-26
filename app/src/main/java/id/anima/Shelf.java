package id.anima;

import java.io.File;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The dashcam's films and what has happened on them. The folder itself is the list: a film is called by when it begins and how many
 * seconds it has (20261225_163110_060.mp4), an incident is an empty file with its time, kind and speed (20261225_163140_rem_48.insiden).
 * So nothing can get out of step when the power goes, and each can be deleted by itself. No Android classes, so the PC can test it.
 */
final class Shelf {
    /** What has happened; the last one by hand. */
    static final int BRAKE = 0, HIT = 1, SWERVE = 2, MARK = 3;
    private static final String[] WORDS = {"rem", "benturan", "hindar", "tandai"};
    static final String[] NAMES = {"Rem mendadak", "Benturan", "Menghindar tajam", "Ditandai"};
    static final String SIGN = ".insiden";
    /** So much before and after an incident is kept, and shown when it is chosen. */
    static final long BEFORE_MS = 20_000, AFTER_MS = 20_000;
    /** Films that follow each other more closely belong to one drive. */
    static final long GAP_MS = 120_000;

    static final class Film {
        final File file;
        final long from, to, bytes;
        Film(File file, long from, long to, long bytes) {
            this.file = file;
            this.from = from;
            this.to = to;
            this.bytes = bytes;
        }
    }

    static final class Incident {
        final File file;
        final long at;
        final int kind, kmh;
        Incident(File file, long at, int kind, int kmh) {
            this.file = file;
            this.at = at;
            this.kind = kind;
            this.kmh = kmh;
        }
    }

    /** What was filmed without a longer pause. */
    static final class Drive {
        final List<Film> films = new ArrayList<>();
        final List<Incident> incidents = new ArrayList<>();
        long from() { return films.get(0).from; }
        long to() { return films.get(films.size() - 1).to; }
        long bytes() {
            long n = 0;
            for (Film f : films) n += f.bytes;
            return n;
        }
    }

    /** From old to new. */
    final List<Film> films = new ArrayList<>();
    final List<Incident> incidents = new ArrayList<>();

    private static SimpleDateFormat clock() {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT);
        f.setLenient(false);
        return f;
    }

    static String name(long at) { return clock().format(new Date(at)); }

    static String film(long at, long ms) { return name(at) + String.format(Locale.ROOT, "_%03d", Math.max(1, Math.round(ms / 1000f))); }

    static String incident(long at, int kind, int kmh) { return name(at) + "_" + WORDS[kind] + "_" + Math.max(0, kmh) + SIGN; }

    /** When a film or incident began by its name, or -1. */
    static long time(String name) {
        if (name.length() < 15) return -1;
        ParsePosition p = new ParsePosition(0);
        Date d = clock().parse(name.substring(0, 15), p);
        return d == null || p.getIndex() != 15 ? -1 : d.getTime();
    }

    /** Reads the folders; one that is not there counts as empty. */
    static Shelf read(File... folders) {
        Shelf s = new Shelf();
        for (File folder : folders) {
            File[] all = folder == null ? null : folder.listFiles();
            if (all != null) for (File f : all) s.put(f, f.getName(), f.length());
        }
        s.sort();
        return s;
    }

    void put(File f, String name, long bytes) {
        long at = time(name);
        if (at < 0) return;
        String[] w = name.substring(15).split("[_.]");
        try {
            if (name.endsWith(Mp4.DONE) && w.length == 3) films.add(new Film(f, at, at + Integer.parseInt(w[1]) * 1000L, bytes));
            else if (name.endsWith(SIGN) && w.length == 4) for (int k = 0; k < WORDS.length; k++) if (WORDS[k].equals(w[1])) incidents.add(new Incident(f, at, k, Integer.parseInt(w[2])));
        } catch (NumberFormatException e) { /* not one of ours */ }
    }

    void sort() {
        Collections.sort(films, (a, b) -> Long.compare(a.from, b.from));
        Collections.sort(incidents, (a, b) -> Long.compare(a.at, b.at));
    }

    /** Whether something of the film belongs to the incident. */
    static boolean holds(Film f, Incident i) { return f.from < i.at + AFTER_MS && f.to > i.at - BEFORE_MS; }

    private boolean kept(Film f) {
        for (Incident i : incidents) if (holds(f, i)) return true;
        return false;
    }

    /** From new to old. */
    List<Drive> drives() {
        List<Drive> all = new ArrayList<>();
        Drive d = null;
        long end = 0;
        for (Film f : films) {
            if (d == null || f.from - end > GAP_MS) all.add(d = new Drive());
            d.films.add(f);
            end = Math.max(end, f.to);
        }
        for (Incident i : incidents) for (Drive x : all) if (i.at >= x.from() - 2000 && i.at <= x.to() + 2000) {
            x.incidents.add(i);
            break;
        }
        Collections.reverse(all);
        return all;
    }

    /** The films that show an incident, from old to new. */
    List<Film> around(Incident i) {
        List<Film> all = new ArrayList<>();
        for (Film f : films) if (holds(f, i)) all.add(f);
        return all;
    }

    /**
     * What has to go so that all takes no more than most bytes: the oldest films first, but not those with an incident. Those may take
     * half of the room; beyond that the oldest incident goes, too, or one day nothing new could be filmed.
     */
    List<File> tooMuch(long most) {
        List<File> go = new ArrayList<>();
        List<Film> kept = new ArrayList<>(), free = new ArrayList<>();
        long all = 0, held = 0;
        for (Film f : films) {
            boolean k = kept(f);
            (k ? kept : free).add(f);
            all += f.bytes;
            if (k) held += f.bytes;
        }
        for (Film f : kept) {
            if (held <= most / 2 || all <= most) break;
            for (Incident i : incidents) if (holds(f, i) && !go.contains(i.file)) go.add(i.file);
            go.add(f.file);
            held -= f.bytes;
            all -= f.bytes;
        }
        for (Film f : free) {
            if (all <= most) break;
            go.add(f.file);
            all -= f.bytes;
        }
        return go;
    }
}
