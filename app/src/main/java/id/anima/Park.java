package id.anima;

/**
 * The parking sensors: up to four at each side of the car, in centimetres. Which of them there are, the car says: one that has never told anything is not drawn.
 * No Android classes, so the PC can test it.
 */
final class Park {
    /** Front and rear are counted from the car's left to its right, the two sides from the front to the rear. */
    static final int FRONT = 0, REAR = 1, LEFT = 2, RIGHT = 3, SIDES = 4, EACH = 4;
    private static final String[] ID = {"park_front_", "park_rear_", "park_left_", "park_right_"};
    private static final String[][] NAME = {
            {"Parkir depan 1 (kiri luar)", "Parkir depan 2 (kiri dalam)", "Parkir depan 3 (kanan dalam)", "Parkir depan 4 (kanan luar)"},
            {"Parkir belakang 1 (kiri luar)", "Parkir belakang 2 (kiri dalam)", "Parkir belakang 3 (kanan dalam)", "Parkir belakang 4 (kanan luar)"},
            {"Parkir kiri 1 (depan)", "Parkir kiri 2 (pintu depan)", "Parkir kiri 3 (pintu belakang)", "Parkir kiri 4 (belakang)"},
            {"Parkir kanan 1 (depan)", "Parkir kanan 2 (pintu depan)", "Parkir kanan 3 (pintu belakang)", "Parkir kanan 4 (belakang)"}};
    /** Centimetres: from here on nothing is in the way, a little, near, and stop. */
    static final float FAR = 150, NEAR = 80, CLOSE = 35;

    private Park() { }

    static String id(int side, int i) { return ID[side] + (i + 1); }
    static String name(int side, int i) { return NAME[side][i]; }

    /** The first of the sixteen places in CarState.more; they lie one after the other. */
    private static final class First { static final int SLOT = Extra.of(id(0, 0)).slot; }

    /** Centimetres, NaN if this sensor says nothing. */
    static float at(CarState s, int side, int i) { return s.more[First.SLOT + side * EACH + i]; }

    static boolean known(CarState s, int side) {
        for (int i = 0; i < EACH; i++) if (!Float.isNaN(at(s, side, i))) return true;
        return false;
    }

    static boolean known(CarState s) {
        for (int i = 0; i < SIDES; i++) if (known(s, i)) return true;
        return false;
    }

    /** The nearest thing at this side, or at any for -1; NaN if there is none. */
    static float nearest(CarState s, int side) {
        float least = Float.NaN;
        for (int k = 0; k < SIDES; k++) if (side < 0 || side == k) for (int i = 0; i < EACH; i++) {
            float v = at(s, k, i);
            if (v >= 0 && !(v >= least)) least = v;
        }
        return least;
    }

    /** 0: free, 1: something is there, 2: near, 3: stop. */
    static int level(float cm) { return !(cm < FAR) ? 0 : cm < CLOSE ? 3 : cm < NEAR ? 2 : 1; }

    /** Milliseconds from one tone to the next, 0: one that goes on, -1: none. */
    static int beat(float cm) { return !(cm < FAR) ? -1 : cm < CLOSE ? 0 : Math.round(Mat.lerp(140, 760, (cm - CLOSE) / (FAR - CLOSE))); }
}
