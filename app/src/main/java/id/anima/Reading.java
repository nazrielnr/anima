package id.anima;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Something about the car as a number for the eye: its name, its text in the user's measure, and whether it is time to look after it. No Android classes, so the PC can test it. */
final class Reading {
    /** How the number is turned into the user's measure. */
    static final int PLAIN = 0, HEAT = 1, PRESSURE = 2, SPEED = 3, LENGTH = 4, VOLUME = 5;

    /** How many numbers stand in the row about the car: which there are is the user's choice. */
    static final int ROW = 4;

    final String id, name;
    private final Signal signal;
    private final Extra extra;
    private final int measure, decimals;
    private final String unit;
    /** The ends of a scale for it. */
    final float min, max;
    final boolean flag;

    private Reading(String id, String name, Signal signal, Extra extra, int measure, String unit, float min, float max, int decimals, boolean flag) {
        this.id = id;
        this.name = name;
        this.signal = signal;
        this.extra = extra;
        this.measure = measure;
        this.unit = unit;
        this.min = min;
        this.max = max;
        this.decimals = decimals;
        this.flag = flag;
    }

    private static final Object[][] KNOWN = {
            {Signal.SPEED, "Kecepatan", SPEED, "", 0, 200, 0}, {Signal.RPM, "Putaran mesin", PLAIN, "rpm", 0, 7000, 0}, {Signal.COOLANT, "Mesin", HEAT, "°C", 40, 130, 0}, {Signal.GEARBOX, "Matic", HEAT, "°C", 40, 140, 0},
            {Signal.VOLTS, "Aki", PLAIN, "V", 10, 16, 1}, {Signal.OIL_LIFE, "Oli", PLAIN, "%", 0, 100, 0}, {Signal.OUTSIDE, "Luar", HEAT, "°C", -20, 50, 0}, {Signal.FUEL, "BBM", VOLUME, "L", 0, 60, 0},
            {Signal.BATTERY, "Baterai", PLAIN, "%", 0, 100, 0}, {Signal.RANGE, "Jarak tempuh", LENGTH, "km", 0, 600, 0}, {Signal.POWER, "Daya", PLAIN, "kW", -60, 150, 0},
            {Signal.TYRE_FL, "Ban kiri depan", PRESSURE, "kPa", 100, 350, 0}, {Signal.TYRE_FR, "Ban kanan depan", PRESSURE, "kPa", 100, 350, 0}, {Signal.TYRE_RL, "Ban kiri belakang", PRESSURE, "kPa", 100, 350, 0}, {Signal.TYRE_RR, "Ban kanan belakang", PRESSURE, "kPa", 100, 350, 0},
            {Signal.STEERING, "Setir", PLAIN, "°", -540, 540, 0}, {Signal.GEAR_STEP, "Gigi", PLAIN, "", 0, 8, 0},
            {Signal.BRAKE, "Rem", PLAIN, "", 0, 1, 0}, {Signal.BELT_OPEN, "Sabuk pengemudi", PLAIN, "", 0, 1, 0}, {Signal.LAMPS_LOW, "Lampu utama", PLAIN, "", 0, 1, 0}, {Signal.LAMPS_HIGH, "Lampu jauh", PLAIN, "", 0, 1, 0}, {Signal.LAMPS_FOG, "Lampu kabut", PLAIN, "", 0, 1, 0}};
    /** Worked out from others. */
    private static final String TYRES = "tyre_lowest", USE = "consumption", ALTITUDE = "altitude";
    /** The ones that are shown; behind the tables above, which it needs. */
    static volatile Reading[] row = usual(Vehicle.FUEL);

    /** What this car can tell according to its profile; null: not known, as in the demo. */
    private static volatile java.util.Set<String> told;

    /** Chooses the row for a car that tells of these signals: the user's own, else the usual ones, those that it does not tell of replaced by others that it does. */
    static void choose(String list, int energy, java.util.Set<String> signals) {
        Reading[] out = read(list, energy);
        if (signals != null && (list == null || list.isEmpty())) {
            List<String> there = new ArrayList<>();
            for (Reading r : usual(energy)) if (signals.contains(r.id)) there.add(r.id);
            for (String id : new String[]{"coolant", "battery", "volts", "outside", "rpm", "range", "oil_temp", "engine_load", "intake_temp", "throttle", ALTITUDE}) if ((signals.contains(id) || id.equals(ALTITUDE)) && !there.contains(id)) there.add(id);
            for (int i = 0, n = 0; i < ROW; i++) if (!signals.contains(out[i].id)) {
                while (n < there.size() && has(out, there.get(n))) n++;
                if (n < there.size()) out[i] = of(there.get(n++));
            }
        }
        told = signals;
        row = out;
    }

    private static boolean has(Reading[] all, String id) {
        for (Reading r : all) if (r.id.equals(id)) return true;
        return false;
    }

    /** Nothing in this car tells of it, so there is no use in showing that it is missing. */
    boolean missing(CarState s) { return told != null && !told.contains(id) && !known(s); }

    /** The same for the tank or the battery. */
    static boolean dry(CarState s) {
        boolean electric = Vehicle.now.electric();
        return told != null && Float.isNaN(electric ? s.battery : s.fuel) && !told.contains("battery") && (electric || !told.contains("fuel") && !told.contains("fuel_percent"));
    }

    /** The one of this name, or null. */
    static Reading of(String id) {
        if (id.equals(TYRES)) return new Reading(id, "Ban terendah", null, null, PRESSURE, "kPa", 100, 350, 0, false);
        if (id.equals(USE)) return new Reading(id, "Konsumsi", null, null, PLAIN, "", 0, 20, 1, false);
        if (id.equals(ALTITUDE)) return new Reading(id, "Ketinggian", null, null, PLAIN, "m", 0, 2000, 0, false);
        Signal s = Signal.of(id);
        if (s != null) for (Object[] k : KNOWN) if (k[0] == s) return new Reading(id, (String) k[1], s, null, (Integer) k[2], (String) k[3], (Integer) k[4], (Integer) k[5], (Integer) k[6], s.kind == 'f');
        Extra e = Extra.of(id);
        return e == null ? null : new Reading(id, e.name, null, e, e.measure, e.unit, e.min, e.max, e.decimals, e.flag);
    }

    /** All there are: the usual ones first. */
    static List<Reading> all() {
        List<Reading> out = new ArrayList<>();
        for (Object[] k : KNOWN) out.add(of(((Signal) k[0]).id));
        for (String id : new String[]{TYRES, USE, ALTITUDE}) out.add(of(id));
        for (Extra e : Extra.all()) out.add(of(e.id));
        return out;
    }

    static Reading[] usual(int energy) {
        String[] ids = energy == Vehicle.ELECTRIC ? new String[]{"range", "power", "volts", "outside"} : energy == Vehicle.HYBRID ? new String[]{"coolant", "battery", "volts", "range"} : new String[]{"coolant", "gearbox", "volts", "oil_life"};
        Reading[] out = new Reading[ROW];
        for (int i = 0; i < ROW; i++) out[i] = of(ids[i]);
        return out;
    }

    /** "coolant,rpm,,volts": what is empty or not known is as usual. */
    static Reading[] read(String list, int energy) {
        Reading[] out = usual(energy);
        String[] part = list == null ? new String[0] : list.split(",", -1);
        for (int i = 0; i < Math.min(ROW, part.length); i++) {
            Reading r = part[i].isEmpty() ? null : of(part[i]);
            if (r != null) out[i] = r;
        }
        return out;
    }

    /** The number itself, NaN while it is not known; flags are 0 or 1. */
    float raw(CarState s) {
        if (signal != null) return signal.of(s);
        if (extra != null) return s.more[extra.slot];
        if (id.equals(TYRES)) {
            int least = 0;
            for (int kpa : s.tyre) if (kpa > 0 && (least == 0 || kpa < least)) least = kpa;
            return least == 0 ? Float.NaN : least;
        }
        return id.equals(USE) ? s.trip.use() : s.altitude;
    }

    boolean known(CarState s) { return !Float.isNaN(raw(s)) && (signal == null || !flag || raw(s) != 0 || s.kmh >= 0 || s.rpm >= 0); }

    /** The number in the user's measure, without what stands behind it; null while it is not known. */
    String number(CarState s) {
        float v = raw(s);
        if (Float.isNaN(v)) return null;
        if (flag) return Lang.t(v != 0 ? "Ya" : "Tidak");
        switch (measure) {
            case HEAT: return decimals == 0 ? String.valueOf(Units.heat(v)) : fixed(Units.fahrenheit ? v * 1.8f + 32 : v, decimals);
            case PRESSURE: return Units.pressure(v);
            case SPEED: return String.valueOf(Math.round(Units.speed(v)));
            case LENGTH: return String.format(Lang.locale(), "%,d", Math.round(Units.length(v)));
            case VOLUME: return Units.volumeOf(v);
            default:
                if (signal == Signal.RPM) v = Math.round(v / 50) * 50;
                return fixed(v, decimals);
        }
    }

    private static String fixed(float v, int decimals) { return decimals == 0 ? String.valueOf(Math.round(v)) : String.format(Lang.locale(), "%." + decimals + "f", v); }

    /** What stands behind it. */
    String unit() {
        switch (measure) {
            case HEAT: return Units.heatName();
            case PRESSURE: return Units.pressureName();
            case SPEED: return Units.speedName();
            case LENGTH: return Units.lengthName();
            case VOLUME: return Units.volumeName(false);
            default: return id.equals(USE) ? Units.useName(Vehicle.now.electric()) : Lang.t(unit);
        }
    }

    /** Both, as short as the rows need it. */
    String text(CarState s) {
        String n = number(s);
        if (n == null || flag) return n;
        if (measure == HEAT) return (signal == Signal.GEARBOX ? "~" : "") + n + "°"; // the gearbox tells it only roughly
        String u = unit();
        return u.isEmpty() ? n : u.equals("%") || u.equals("°") ? n + u : n + " " + u;
    }

    /** The part of the car that it tells of, one of CarRoom's places, or null. */
    String spot() {
        if (extra != null) return extra.spot;
        if (signal == null) return id.equals(USE) ? Vehicle.now.electric() ? "pack" : "tank" : null;
        switch (signal) {
            case COOLANT: case OIL_LIFE: case RPM: return "engine";
            case GEARBOX: case GEAR_STEP: return "gearbox";
            case VOLTS: return "battery";
            case FUEL: return "tank";
            case BATTERY: case POWER: return "pack";
            case RANGE: return Vehicle.now.energy == Vehicle.FUEL ? "tank" : "pack";
            case OUTSIDE: return "cabin";
            case TYRE_FL: return "wheel_fl";
            case TYRE_FR: return "wheel_fr";
            case TYRE_RL: return "wheel_rl";
            case TYRE_RR: return "wheel_rr";
            default: return null;
        }
    }

    /** Its name where the part of the car already stands above it. */
    String brief() {
        if (signal != null) switch (signal) {
            case COOLANT: return Lang.t("Air pendingin");
            case OIL_LIFE: return Lang.t("Sisa umur oli");
            case GEARBOX: return Lang.t("Suhu oli");
            case VOLTS: return Lang.t("Tegangan");
            case FUEL: return Lang.t("Isi tangki");
            case BATTERY: return Lang.t("Terisi");
            case TYRE_FL: case TYRE_FR: case TYRE_RL: case TYRE_RR: return Lang.t("Tekanan");
            default:
        }
        return id.startsWith("tyre_temp") || id.equals("battery_temp") ? Lang.t("Suhu") : Lang.t(name);
    }

    /** 0: fine or not known, 1: look after it, 2: at once. */
    int warns(CarState s) {
        float v = raw(s);
        if (Float.isNaN(v)) return 0;
        Vehicle car = Vehicle.now;
        if (extra != null) return v > extra.alarm ? 2 : v > extra.high || v < extra.low ? 1 : 0;
        if (measure == PRESSURE) return v < car.tyreFlat ? 2 : v < car.tyreLow || v > car.tyreHigh ? 1 : 0;
        if (signal == null) return 0;
        switch (signal) {
            case COOLANT: return v >= 112 ? 2 : 0;
            case VOLTS: return v < (s.rpm > 0 ? 13 : 11.8f) ? 1 : 0;
            case OIL_LIFE: return v <= 15 ? 1 : 0;
            case FUEL: return s.fuel <= car.reserve ? 2 : s.fuel <= car.soon ? 1 : 0;
            case BATTERY: return s.battery <= car.batteryReserve ? 2 : s.battery <= car.batterySoon ? 1 : 0;
            case BELT_OPEN: return v != 0 && s.driving ? 2 : 0;
            default: return 0;
        }
    }

    /** Whether it is time to fill up or to charge: 0 no, 1 soon, 2 now. */
    static int low(CarState s) {
        Vehicle v = Vehicle.now;
        if (v.electric()) return s.battery <= v.batteryReserve ? 2 : s.battery <= v.batterySoon ? 1 : 0;
        return s.fuel <= v.reserve ? 2 : s.fuel <= v.soon ? 1 : 0;
    }

    static String search(String s) { return s.toLowerCase(Locale.ROOT); }
}
