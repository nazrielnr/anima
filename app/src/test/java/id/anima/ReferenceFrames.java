package id.anima;

/**
 * The reader that was proven at the car, before profiles existed; the tests hold the profile against it.
 * Turns the messages of the car's CAN box (Raise, GM profile) into CarState. Each one is 2E, type, length, data, checksum.
 * What the numbers mean was proven at the car, see docs/SENSORS.md. No Android classes, so the PC can test it with recordings.
 */
final class ReferenceFrames {
    /** What a message has changed: nothing, something of the 3D car only, or something on a card or in the status bar. */
    static final int NOTHING = 0, QUIET = 1, SHOWN = 2;

    /** The box's speed in km/h; which speed is shown decides Speed. */
    float kmh = Float.NaN;
    /** The tyres have come in the finer message, so the coarse one is not needed. */
    private boolean fine;

    /** Whether this is a whole message. */
    static boolean whole(byte[] b) {
        if (b == null || b.length < 5 || b[0] != 0x2E) return false;
        int n = b[2] & 255, sum = 0;
        if (n == 0 || b.length < n + 4) return false;
        for (int i = 1; i < n + 3; i++) sum += b[i];
        return ((sum ^ 0xff) & 255) == (b[n + 3] & 255);
    }

    /** A message as the log writes it, or null. */
    static byte[] read(String line) {
        int from = line.lastIndexOf("--2E");
        if (from < 0) return null;
        int n = (line.length() - from - 2) / 2;
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            int high = Character.digit(line.charAt(from + 2 + 2 * i), 16), low = Character.digit(line.charAt(from + 3 + 2 * i), 16);
            if (high < 0 || low < 0) return null;
            b[i] = (byte) (high << 4 | low);
        }
        return b;
    }

    int take(byte[] b, CarState s) {
        if (!whole(b)) return NOTHING;
        int n = b[2] & 255;
        switch (b[1]) {
            case 0x7D: return common(b, n, s);
            case 0x4A: return trip(b, n, s);
            case 0x14: return n < 2 ? NOTHING : rpm(big(b, 0), s);
            case 0x24: return n < 2 ? NOTHING : doors(at(b, 0) & 0xf8 | (at(b, 1) >> 7) << 2, s) | reverse((at(b, 1) & 1) == 1, s) | lever(at(b, 1), s);
            case 0x33: {
                if (n < 8) return NOTHING;
                fine = true;
                if ((big(b, 0) | big(b, 2) | big(b, 4) | big(b, 6)) == 0) return NOTHING; // it has started anew: the last ones still hold
                int news = NOTHING;
                for (int i = 0; i < 4; i++) news |= tyre(i, big(b, 2 * i), s);
                return news;
            }
            case 0x03: {
                if (n < 6) return NOTHING;
                float before = s.outside;
                s.outside = b[3 + 5];
                return s.outside == before ? NOTHING : SHOWN;
            }
            default: return NOTHING;
        }
    }

    /** What the box sends in the same way for every make; numbers begin with the low byte. */
    private int common(byte[] b, int n, CarState s) {
        switch (at(b, 0)) {
            case 0x01: {
                if (n < 2) return NOTHING;
                boolean l = (at(b, 1) & 16) != 0, r = (at(b, 1) & 8) != 0, same = l == s.leftLit && r == s.rightLit;
                s.leftLit = l;
                s.rightLit = r;
                return same ? NOTHING : SHOWN;
            }
            case 0x03: {
                if (n < 3) return NOTHING;
                float before = kmh;
                kmh = little(b, 1) / 100f;
                return kmh == before ? NOTHING : QUIET;
            }
            case 0x05: return n < 2 ? NOTHING : doors(at(b, 1), s);
            case 0x08: return n < 3 ? NOTHING : steering(-(short) little(b, 1), s);
            case 0x0A: return n < 3 ? NOTHING : rpm(little(b, 1) / 4, s);
            default: return NOTHING;
        }
    }

    /** The trip computer of GM; numbers begin with the high byte. */
    private int trip(byte[] b, int n, CarState s) {
        if (at(b, 0) == 1 && n >= 6 && !fine) {
            if ((at(b, 2) | at(b, 3) | at(b, 4) | at(b, 5)) == 0) return NOTHING;
            int news = NOTHING;
            for (int i = 0; i < 4; i++) news |= tyre(i, at(b, 2 + i) * 4, s);
            return news;
        }
        if (at(b, 0) != 4 || n < 6 || at(b, 1) == 0) return NOTHING; // -40 degrees: it has just started anew, as it does in R, and knows nothing yet
        float coolant = at(b, 1) - 40, fuel = at(b, 3), volts = big(b, 4) / 10f;
        if (fuel == 0) fuel = s.fuel; // each number comes back at its own time
        if (volts == 0) volts = s.volts;
        int oil = at(b, 2);
        float gearbox = n < 10 || at(b, 9) == 0 ? s.gearbox : at(b, 9) - 40;
        boolean same = Float.compare(gearbox, s.gearbox) == 0 && coolant == s.coolant && Float.compare(fuel, s.fuel) == 0 && Float.compare(volts, s.volts) == 0 && oil == s.oil;
        s.coolant = coolant;
        s.gearbox = gearbox;
        s.oil = oil <= 100 ? oil : -1;
        s.fuel = fuel <= 53 + 10 ? fuel : Float.NaN;
        s.volts = volts;
        return same ? NOTHING : SHOWN;
    }

    static int rpm(int now, CarState s) {
        if (now > 9000) return NOTHING;
        int before = s.rpm;
        s.rpm = now;
        return (now + 25) / 50 == (before + 25) / 50 && before >= 0 ? NOTHING : s.driving ? SHOWN : QUIET;
    }

    /** Bits from the highest: FL, FR, RR, RL, tailgate, hood. The front ones as the owner saw them at the car; the head unit itself takes them the other way round. */
    private static int doors(int bits, CarState s) {
        return open(CarState.FL, bits & 128, s) | open(CarState.FR, bits & 64, s) | open(CarState.RR, bits & 32, s) | open(CarState.RL, bits & 16, s)
                | open(CarState.TRUNK, bits & 8, s) | open(CarState.HOOD, bits & 4, s);
    }

    private static int open(int part, int bit, CarState s) {
        boolean before = s.open[part];
        s.open[part] = bit != 0;
        return s.open[part] == before ? NOTHING : SHOWN;
    }

    private static int reverse(boolean on, CarState s) {
        boolean before = s.reverse;
        s.reverse = on;
        return on == before ? NOTHING : SHOWN;
    }

    /** 4: P, bit 0: R, else bit 1: one of N, D and M. */
    private static int lever(int bits, CarState s) {
        int before = s.lever;
        s.lever = (bits & 1) != 0 ? CarState.REVERSE : (bits & 2) != 0 ? CarState.AHEAD : (bits & 4) != 0 ? CarState.PARK : CarState.UNKNOWN;
        if (s.lever == CarState.PARK || s.lever == CarState.REVERSE) s.forward = false;
        if (s.lever != CarState.UNKNOWN) s.parked = s.lever == CarState.PARK; // a box that has just started knows nothing yet
        return s.lever == before ? NOTHING : SHOWN;
    }

    /** Whether this message tells of the lever. The box sends it only when the lever or a door moves, and a few times when it starts. */
    static boolean lever(byte[] b) { return whole(b) && b[1] == 0x24 && (b[2] & 255) >= 2; }

    /** After a long silence: the lever may have moved and the tyres have cooled down since. */
    static void forget(CarState s) {
        s.lever = CarState.UNKNOWN;
        s.forward = false;
        s.shift = 0;
        java.util.Arrays.fill(s.tyre, 0);
    }

    private static int steering(float left, CarState s) {
        if (Math.abs(left) > 800 || Math.abs(left - s.steering) < 1) return NOTHING; // trembles by a degree
        s.steering = left;
        return QUIET;
    }

    private static int tyre(int i, int kpa, CarState s) {
        int before = s.tyre[i];
        s.tyre[i] = kpa < 600 ? kpa : 0;
        return s.tyre[i] == before ? NOTHING : SHOWN;
    }

    /**
     * The same from the head unit's own CAN service, which hands less on: 6E, type, length, data.
     * Only while the box itself cannot be heard.
     */
    static int service(byte[] b, CarState s) {
        if (b == null || b.length < 6 || b[0] != 0x6E) return NOTHING;
        switch (b[1]) {
            case 2: {
                if (b.length < 3 + 29) return NOTHING;
                boolean l = at(b, 28) == 1, r = at(b, 27) == 1, same = l == s.leftLit && r == s.rightLit;
                s.leftLit = l;
                s.rightLit = r;
                int engine = big(b, 2);
                return (same ? NOTHING : SHOWN) | (engine == 0xffff ? NOTHING : rpm(engine, s));
            }
            case 3: // each pair the other way round than in the box's own message
                int d = at(b, 0);
                return doors((d & 64) << 1 | (d & 128) >> 1 | (d & 16) << 1 | (d & 32) >> 1 | d & 12, s);
            case 6: {
                if (b.length < 5) return NOTHING;
                int v = at(b, 0) + (at(b, 1) & 127) * 256;
                return steering((at(b, 1) & 128) != 0 ? v : -v, s);
            }
            default: return NOTHING;
        }
    }

    /** What the service says about the speed, or NaN. */
    static float serviceSpeed(byte[] b) {
        return b == null || b.length < 3 + 29 || b[0] != 0x6E || b[1] != 2 || big(b, 0) == 0xffff ? Float.NaN : big(b, 0);
    }

    private static int at(byte[] b, int i) { return b[3 + i] & 255; }
    private static int big(byte[] b, int i) { return at(b, i) << 8 | at(b, i + 1); }
    private static int little(byte[] b, int i) { return at(b, i) | at(b, i + 1) << 8; }
}
