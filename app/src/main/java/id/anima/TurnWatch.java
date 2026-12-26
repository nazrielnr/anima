package id.anima;

/**
 * Which way the car is about to turn, held through the dark half of a blink; hazard lights are no direction. And whether the camera of that side is wanted now.
 * No Android classes, so the PC can test it.
 */
final class TurnWatch {
    static final int NONE = 0, LEFT = 1, RIGHT = 2;
    private static final long HOLD_MS = 900;
    /** So much slower than where it opened it closes again: else it would flicker at that speed. */
    private static final float LESS_KMH = 5;

    private long left = -HOLD_MS, right = -HOLD_MS, both = -HOLD_MS;
    private int refused, shown;

    void look(boolean leftLit, boolean rightLit, long now) {
        if (leftLit && rightLit) both = now;
        else if (leftLit) {
            left = now;
            right = now - HOLD_MS; // the new direction wins at once
        } else if (rightLit) {
            right = now;
            left = now - HOLD_MS;
        }
    }

    int side(long now) { return now - both < HOLD_MS ? NONE : now - left < HOLD_MS ? LEFT : now - right < HOLD_MS ? RIGHT : NONE; }

    /** The user has put it away: until this turn is over. */
    void refuse(long now) { refused = side(now); }

    /** Which side is to be seen now. from, to: the speeds between which it opens; to 0: no upper end. */
    int wanted(float kmh, float from, float to, long now) {
        int side = side(now);
        if (side != refused) refused = NONE;
        float v = Float.isNaN(kmh) ? 0 : kmh;
        boolean fits = v >= (shown == NONE ? from : Math.max(0, from - LESS_KMH)) && (to <= 0 || v <= (shown == NONE ? to : to + LESS_KMH));
        return shown = side == NONE || side == refused || !fits ? NONE : side;
    }
}
