package id.anima;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * What the user, or the profile of the car, has switched off: a signal that this car does not tell rightly, or a part of the screen that is of no use here.
 * Nothing is lost by it: what has been mapped stays, and is there again once it is switched on. No Android classes, so the PC can test it.
 */
final class Switch {
    /** Parts of the screen; signals are called by their own names. */
    static final String SPEED = "ui:speed", GEAR = "ui:gear", LAMPS = "ui:lamps", FUEL = "ui:fuel", ARROWS = "ui:arrows", ROW = "ui:row", DOORS = "ui:doors", WEATHER = "ui:weather", TABS = "ui:tabs", CARDS = "ui:cards", TILES = "ui:shortcuts";
    static final String[] PARTS = {SPEED, GEAR, ARROWS, LAMPS, FUEL, ROW, DOORS, WEATHER, CARDS, TILES};
    static final String[] NAMES = {"Speedometer", "Posisi gigi", "Panah sein", "Lampu mobil", "Bensin di status bar", "Deret angka di layar mobil", "Label pintu terbuka", "Cuaca di status bar", "Kartu", "Pintasan di bawah pencarian"};

    /** As the profile says; the user's own word counts more: "gear" off, "+gear" on again. */
    private static Set<String> off = Collections.emptySet();

    private Switch() { }

    static void set(Iterable<String> profile, String user) {
        Set<String> now = new HashSet<>();
        for (String s : profile) now.add(s);
        for (String s : (user == null ? "" : user).split(",")) if (s.startsWith("+")) now.remove(s.substring(1));
        else if (!s.isEmpty()) now.add(s);
        off = now;
    }

    static boolean on(String id) { return !off.contains(id); }

    /** The user's list with this one switched. */
    static String with(String user, String id, boolean on) {
        StringBuilder out = new StringBuilder();
        for (String s : (user == null ? "" : user).split(",")) if (!s.isEmpty() && !s.equals(id) && !s.equals("+" + id)) out.append(s).append(',');
        return out.append(on ? "+" : "").append(id).toString();
    }
}
