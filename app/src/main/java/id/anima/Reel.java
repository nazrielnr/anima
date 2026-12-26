package id.anima;

import java.util.List;

/** Films one behind the other as if they were a single one, or the part of them around an incident. Times in milliseconds from its beginning. No Android classes, so the PC can test it. */
final class Reel {
    final List<Shelf.Film> films;
    /** What happened on it, as places on it. */
    final long[] marks;
    final int[] kinds;
    /** Where on the first film it begins, and how long it is. */
    private final long skip;
    final long length;

    /** from, to: which part, by the clock. */
    Reel(List<Shelf.Film> films, List<Shelf.Incident> incidents, long from, long to) {
        this.films = films;
        skip = Math.max(0, from - films.get(0).from);
        long all = 0, end = 0;
        for (Shelf.Film f : films) {
            end = all + Math.min(f.to, Math.max(f.from, to)) - f.from;
            all += f.to - f.from;
        }
        length = Math.max(1000, end - skip);
        marks = new long[incidents.size()];
        kinds = new int[marks.length];
        for (int i = 0; i < marks.length; i++) {
            marks[i] = Math.max(0, Math.min(length, at(incidents.get(i).at)));
            kinds[i] = incidents.get(i).kind;
        }
    }

    static Reel of(Shelf.Drive d) { return new Reel(d.films, d.incidents, d.from(), d.to()); }

    /** Null if its films are gone, or it is not yet on one. */
    static Reel of(Shelf s, Shelf.Incident i) {
        List<Shelf.Film> f = s.around(i);
        return f.isEmpty() ? null : new Reel(f, java.util.Collections.singletonList(i), i.at - Shelf.BEFORE_MS, i.at + Shelf.AFTER_MS);
    }

    /** Which place a time of the clock has. */
    private long at(long clock) {
        long all = 0;
        for (Shelf.Film f : films) {
            if (clock < f.to) return all + Math.max(0, clock - f.from) - skip;
            all += f.to - f.from;
        }
        return all - skip;
    }

    /** Which film is seen at this place. */
    int film(long at) {
        long all = -skip;
        for (int i = 0; i < films.size(); i++) if (at < (all += films.get(i).to - films.get(i).from)) return i;
        return films.size() - 1;
    }

    /** Where this film begins; less than 0 for the first one of an incident. */
    long begins(int film) {
        long all = -skip;
        for (int i = 0; i < film; i++) all += films.get(i).to - films.get(i).from;
        return all;
    }

    /** What the clock said at this place. */
    long clock(long at) {
        int f = film(at);
        return films.get(f).from + at - begins(f);
    }
}
