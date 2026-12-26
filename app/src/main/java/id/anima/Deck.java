package id.anima;

import java.util.ArrayList;
import java.util.List;

/**
 * Which cards there are, in the user's order; the first one is the wide one where cards lie side by side. A card is known by a word:
 * one of KINDS, or "r:" with the name of a reading (see Reading). At the end there is always one more, which leads to all the others.
 */
final class Deck {
    static final String MUSIC = "music", CAR = "car", TYRES = "tyres", WEATHER = "weather", TRIP = "trip", ENGINE = "engine", POWER = "power", CABIN = "cabin", CLOCK = "clock", COMPASS = "compass", APPS = "apps", ADD = "+", OF = "r:";
    static final String[] KINDS = {MUSIC, CAR, TYRES, WEATHER, TRIP, ENGINE, POWER, CABIN, CLOCK, COMPASS, APPS};
    static final String USUAL = "music,car,tyres,weather";
    static final int MOST = 14;

    static List<String> cards = read(null);

    private Deck() { }

    static List<String> read(String s) {
        List<String> all = new ArrayList<>();
        for (String c : (s == null ? USUAL : s).split(",")) if (known(c) && !all.contains(c) && all.size() < MOST) all.add(c);
        if (all.isEmpty()) all.add(CLOCK); // something always has to be there
        return all;
    }

    /** Before the user has chosen: what the profile wants ("cards"), or what suits a car that tells of these signals; GPS is always there. */
    static List<String> usual(org.json.JSONArray wanted, java.util.Set<String> told) {
        if (wanted != null && wanted.length() > 0) {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < wanted.length(); i++) s.append(i == 0 ? "" : ",").append(wanted.optString(i));
            return read(s.toString());
        }
        boolean car = false, tyres = false;
        for (String s : told) {
            car |= s.startsWith("fuel") || s.equals("battery") || s.equals("coolant") || s.equals("volts");
            tyres |= s.startsWith("tyre_");
        }
        return read(MUSIC + (car ? "," + CAR : "") + (tyres ? "," + TYRES : "") + "," + WEATHER + (car && tyres ? "" : "," + TRIP + "," + COMPASS));
    }

    static String write(List<String> all) {
        StringBuilder s = new StringBuilder();
        for (String c : all) s.append(s.length() == 0 ? "" : ",").append(c);
        return s.toString();
    }

    private static boolean known(String c) {
        if (c.startsWith(OF)) return Reading.of(c.substring(OF.length())) != null;
        for (String k : KINDS) if (k.equals(c)) return true;
        return false;
    }

    /** With the one that leads to the others. */
    static int size() { return cards.size() + 1; }
    static String at(int i) { return i < cards.size() ? cards.get(i) : ADD; }
    static int index(String card) { return cards.indexOf(card); }

    static String name(String card) {
        if (card.startsWith(OF)) {
            Reading r = Reading.of(card.substring(OF.length()));
            return r == null ? card : Lang.t(r.name);
        }
        switch (card) {
            case MUSIC: return Lang.t("Musik");
            case CAR: return Lang.t(Vehicle.now.electric() ? "Baterai dan mobil" : "Bensin dan mobil");
            case TYRES: return Lang.t("Tekanan ban");
            case WEATHER: return Lang.t("Cuaca");
            case TRIP: return Lang.t("Perjalanan");
            case ENGINE: return Lang.t("Mesin dan gigi");
            case POWER: return Lang.t("Aliran daya");
            case CABIN: return Lang.t("Kabin dan AC");
            case CLOCK: return Lang.t("Jam");
            case COMPASS: return Lang.t("Kompas dan ketinggian");
            case APPS: return Lang.t("Aplikasi favorit");
            default: return Lang.t("Tambah kartu");
        }
    }

    static int icon(String card) {
        switch (card) {
            case MUSIC: return Icons.NOTE;
            case CAR: return Vehicle.now.electric() ? Icons.BOLT : Icons.FUEL;
            case TYRES: return Icons.TYRE;
            case WEATHER: return Icons.HEAT;
            case TRIP: return Icons.FLAG;
            case ENGINE: return Icons.GEARBOX;
            case POWER: return Icons.BOLT;
            case CABIN: return Icons.CAR;
            case CLOCK: return Icons.CLOCK;
            case COMPASS: return Icons.COMPASS;
            case APPS: return Icons.APPS;
            default: return card.equals(ADD) ? Icons.PLUS : Icons.WAVE;
        }
    }

    /** Whether the car has said what this card is about. */
    static boolean alive(String card, CarState s) {
        if (card.startsWith(OF)) {
            Reading r = Reading.of(card.substring(OF.length()));
            return r != null && r.known(s);
        }
        switch (card) {
            case CAR: return !Float.isNaN(Vehicle.now.electric() ? s.battery : s.fuel);
            case TYRES: return s.tyre[0] > 0 || s.tyre[1] > 0 || s.tyre[2] > 0 || s.tyre[3] > 0;
            case WEATHER: return !Float.isNaN(s.temperature);
            case ENGINE: return s.rpm > 0 || s.gear() != 0;
            case POWER: return !Float.isNaN(Reading.of("power").raw(s));
            case COMPASS: return !Float.isNaN(s.altitude) || !Float.isNaN(s.heading);
            default: return true;
        }
    }
}
