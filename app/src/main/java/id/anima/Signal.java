package id.anima;

/**
 * All that a car can tell the launcher, the same for every car. Its name is what a profile calls it, see docs/PROFILES.md.
 * No Android classes, so the PC can test it.
 */
enum Signal {
    SPEED("speed", "km/h", 'n'), RPM("rpm", "rpm", 'n'), GEAR("gear", "", 'g'), GEAR_STEP("gear_step", "", 'n'), REVERSE("reverse", "", 'f'), STEERING("steering", "°", 'n'),
    FUEL("fuel", "L", 'n'), FUEL_PERCENT("fuel_percent", "%", 'n'), BATTERY("battery", "%", 'n'), RANGE("range", "km", 'n'), POWER("power", "kW", 'n'),
    COOLANT("coolant", "°C", 'n'), GEARBOX("gearbox", "°C", 'n'), OUTSIDE("outside", "°C", 'n'), VOLTS("volts", "V", 'n'), OIL_LIFE("oil_life", "%", 'n'),
    TYRE_FL("tyre_fl", "kPa", 'n'), TYRE_FR("tyre_fr", "kPa", 'n'), TYRE_RL("tyre_rl", "kPa", 'n'), TYRE_RR("tyre_rr", "kPa", 'n'),
    DOOR_FL("door_fl", "", 'f'), DOOR_FR("door_fr", "", 'f'), DOOR_RL("door_rl", "", 'f'), DOOR_RR("door_rr", "", 'f'), TRUNK("trunk", "", 'f'), HOOD("hood", "", 'f'),
    TURN_LEFT("turn_left", "", 'f'), TURN_RIGHT("turn_right", "", 'f'), LAMPS_SMALL("lamps_small", "", 'f'), LAMPS_LOW("lamps_low", "", 'f'), LAMPS_HIGH("lamps_high", "", 'f'),
    LAMPS_FOG("lamps_fog", "", 'f'), BRAKE("brake", "", 'f'), BELT_OPEN("belt_open", "", 'f');

    /** What a new value has changed: nothing, something of the 3D car only, or something on a card or in the status bar. */
    static final int NOTHING = 0, QUIET = 1, SHOWN = 2;
    static final int COUNT = values().length;
    private static final java.util.Map<String, Signal> NAMES = new java.util.HashMap<>();
    static { for (Signal s : values()) NAMES.put(s.id, s); }

    final String id, unit;
    /** n: a number, f: on or off, g: where the lever stands, as in CarState. */
    final char kind;

    Signal(String id, String unit, char kind) {
        this.id = id;
        this.unit = unit;
        this.kind = kind;
    }

    /** The signal of this name, or null. */
    static Signal of(String id) { return NAMES.get(id); }

    /** Where the lever stands, from its letter; NaN for any other text. */
    static float lever(String s) {
        if (s.isEmpty()) return Float.NaN;
        switch (s.charAt(0)) {
            case 'P': case 'p': return CarState.PARK;
            case 'R': case 'r': return CarState.REVERSE;
            case 'N': case 'n': return CarState.NEUTRAL;
            case 'D': case 'd': case 'S': case 's': case 'M': case 'm': return CarState.DRIVE;
            case 'A': case 'a': return CarState.AHEAD;
            case '?': return CarState.UNKNOWN;
            default: return s.charAt(0) >= '1' && s.charAt(0) <= '9' ? CarState.FIRST + s.charAt(0) - '1' : Float.NaN;
        }
    }

    /** Takes a new value over. Speed, lever and reverse are looked after by Fusion. */
    int put(CarState s, float v) {
        switch (this) {
            case RPM: {
                if (v < 0 || v > 20_000) return NOTHING;
                int now = (int) v, before = s.rpm;
                s.rpm = now;
                return (now + 25) / 50 == (before + 25) / 50 && before >= 0 ? NOTHING : s.driving ? SHOWN : QUIET;
            }
            case GEAR_STEP: {
                int before = s.shift;
                s.shift = v >= 1 && v <= 10 ? (int) v : 0;
                return s.shift == before ? NOTHING : SHOWN;
            }
            case STEERING:
                if (Math.abs(v) > 900 || Math.abs(v - s.steering) < 1) return NOTHING; // trembles by a degree
                s.steering = v;
                return QUIET;
            case FUEL: return changed(s.fuel, s.fuel = v);
            case FUEL_PERCENT: return changed(s.fuel, s.fuel = v / 100 * Vehicle.now.tank);
            case BATTERY: return changed(s.battery, s.battery = Mat.clamp(v, 0, 100));
            case RANGE: return changed(s.range, s.range = v);
            case POWER: return changed(s.power, s.power = v);
            case COOLANT: return changed(s.coolant, s.coolant = v);
            case GEARBOX: return changed(s.gearbox, s.gearbox = v);
            case OUTSIDE: return changed(s.outside, s.outside = v);
            case VOLTS: return changed(s.volts, s.volts = v);
            case OIL_LIFE: return changed(s.oil, s.oil = (int) v);
            case TYRE_FL: case TYRE_FR: case TYRE_RL: case TYRE_RR: {
                int i = ordinal() - TYRE_FL.ordinal(), before = s.tyre[i];
                s.tyre[i] = Math.round(v);
                return s.tyre[i] == before ? NOTHING : SHOWN;
            }
            case DOOR_FL: case DOOR_FR: case DOOR_RL: case DOOR_RR: case TRUNK: case HOOD: {
                int i = ordinal() - DOOR_FL.ordinal();
                return flag(s.open[i], s.open[i] = v != 0);
            }
            case TURN_LEFT: return flag(s.leftLit, s.leftLit = v != 0);
            case TURN_RIGHT: return flag(s.rightLit, s.rightLit = v != 0);
            case LAMPS_SMALL: return flag(s.smallLamps, s.smallLamps = v != 0);
            case LAMPS_LOW: return flag(s.headlight, s.headlight = v != 0);
            case LAMPS_HIGH: return flag(s.highBeam, s.highBeam = v != 0);
            case LAMPS_FOG: return flag(s.fog, s.fog = v != 0);
            case BRAKE: return flag(s.brake, s.brake = v != 0) == NOTHING ? NOTHING : QUIET;
            case BELT_OPEN: return flag(s.belt, s.belt = v != 0);
            default: return NOTHING;
        }
    }

    private static int changed(float before, float now) { return Float.compare(before, now) == 0 ? NOTHING : SHOWN; }
    private static int flag(boolean before, boolean now) { return before == now ? NOTHING : SHOWN; }

    /** Its source is silent: what cannot be true for long without news is not known any more. */
    int forget(CarState s) {
        switch (this) {
            case RPM: {
                boolean ran = s.rpm > 0;
                s.rpm = -1;
                return ran ? SHOWN : NOTHING;
            }
            case GEAR: {
                boolean known = s.lever != CarState.UNKNOWN;
                s.lever = CarState.UNKNOWN;
                s.forward = false;
                return known ? SHOWN : NOTHING;
            }
            case GEAR_STEP: return changed(s.shift, s.shift = 0);
            case TURN_LEFT: return flag(s.leftLit, s.leftLit = false);
            case TURN_RIGHT: return flag(s.rightLit, s.rightLit = false);
            case BRAKE: return flag(s.brake, s.brake = false);
            case POWER: return changed(s.power, s.power = Float.NaN);
            default: return NOTHING;
        }
    }

    /** The value now, NaN while it is not known; flags are 0 or 1. */
    float of(CarState s) {
        switch (this) {
            case SPEED: return s.kmh;
            case RPM: return s.rpm < 0 ? Float.NaN : s.rpm;
            case GEAR: return s.lever == CarState.UNKNOWN ? Float.NaN : s.lever;
            case GEAR_STEP: return s.shift == 0 ? Float.NaN : s.shift;
            case REVERSE: return s.reverse ? 1 : 0;
            case STEERING: return s.steering;
            case FUEL: return s.fuel;
            case FUEL_PERCENT: return s.fuel / Vehicle.now.tank * 100;
            case BATTERY: return s.battery;
            case RANGE: return s.range;
            case POWER: return s.power;
            case COOLANT: return s.coolant;
            case GEARBOX: return s.gearbox;
            case OUTSIDE: return s.outside;
            case VOLTS: return s.volts;
            case OIL_LIFE: return s.oil < 0 ? Float.NaN : s.oil;
            case TYRE_FL: case TYRE_FR: case TYRE_RL: case TYRE_RR: {
                int kpa = s.tyre[ordinal() - TYRE_FL.ordinal()];
                return kpa == 0 ? Float.NaN : kpa;
            }
            case DOOR_FL: case DOOR_FR: case DOOR_RL: case DOOR_RR: case TRUNK: case HOOD: return s.open[ordinal() - DOOR_FL.ordinal()] ? 1 : 0;
            case TURN_LEFT: return s.leftLit ? 1 : 0;
            case TURN_RIGHT: return s.rightLit ? 1 : 0;
            case LAMPS_SMALL: return s.smallLamps ? 1 : 0;
            case LAMPS_LOW: return s.headlight ? 1 : 0;
            case LAMPS_HIGH: return s.highBeam ? 1 : 0;
            case LAMPS_FOG: return s.fog ? 1 : 0;
            case BRAKE: return s.brake ? 1 : 0;
            case BELT_OPEN: return s.belt ? 1 : 0;
            default: return Float.NaN;
        }
    }
}
