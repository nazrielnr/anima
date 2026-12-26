package id.anima;

/**
 * Which of its gears an automatic gearbox is in, where the car does not tell: it follows from how often the engine turns for the speed, and from the
 * ratios in the car's profile.
 * The converter slips: pulling, the engine turns faster than the gear says, rolling a little slower. So each gear has a wide range,
 * and it counts only once the ratio rests. No Android classes, so the PC can test it with recordings.
 */
final class Gears {
    private static final float MOST = 8;
    /** Below this the engine idles and turns as it likes, in N too. */
    private static final int IDLE = 950;
    /** Slower than this no gear can be told. */
    private static final float ROLLS = 5;
    /** So little may the ratio change from one speed to the next, half a second later, when a new gear is in. */
    private static final float RESTS = .07f;
    /** So near to its place a gear is believed at once; farther off it may be the converter that slips for a second, and has to rest longer. */
    private static final float NEAR = .07f;
    /** How long the last gear is still shown without a clear one, and how old the engine's number may be. */
    private static final long HOLD_MS = 2000, FRESH_MS = 1200;

    private int rpm, last, gear;
    /** How often in a row the ratio has rested in the same gear. */
    private int rested;
    private float ratio = Float.NaN;
    private long engineAt = -FRESH_MS, at = -FRESH_MS, sureAt;

    void engine(int rpm, long now) {
        this.rpm = rpm;
        engineAt = now;
    }

    /** With each speed of the car's own: the gear from 1 on, or 0 while it is not certain. */
    int car(float kmh, boolean reverse, long now) {
        if (Vehicle.now.gears.length == 0) return learned(kmh, reverse, now);
        float before = ratio;
        ratio = now - engineAt > FRESH_MS || !(kmh >= ROLLS) || rpm < IDLE ? Float.NaN : rpm / (kmh * Vehicle.now.direct);
        int g = of(ratio);
        boolean rests = now - at <= FRESH_MS && Math.abs(ratio / before - 1) < RESTS;
        at = now;
        rested = g != 0 && g == last && rests ? rested + 1 : 0;
        if (g != 0 && g == last && (g == gear || rested >= (Math.abs(ratio / Vehicle.now.gears[g - 1] - 1) < NEAR ? 1 : 2))) {
            gear = g;
            sureAt = now;
        } else if (now - sureAt > HOLD_MS) gear = 0;
        last = g;
        if (reverse || !(kmh >= 1)) gear = last = 0;
        return gear;
    }

    /** No ratios are known: they are learned on the road. */
    final GearLearner learner = new GearLearner();

    private int learned(float kmh, boolean reverse, long now) {
        if (Vehicle.now.electric()) return 0;
        boolean fresh = now - engineAt <= FRESH_MS;
        if (fresh) learner.learn(kmh, rpm, reverse, now);
        int g = fresh && !reverse && kmh >= ROLLS && rpm >= IDLE ? learner.gear(kmh, rpm) : 0;
        rested = g != 0 && g == last ? rested + 1 : 0;
        last = g;
        if (rested > 0) {
            gear = g;
            sureAt = now;
        } else if (now - sureAt > HOLD_MS || reverse || !(kmh >= 1)) gear = 0;
        return gear;
    }

    private static int of(float ratio) {
        if (!(ratio < MOST)) return 0;
        float[] least = Vehicle.now.gearsLeast;
        for (int i = 0; i < least.length; i++) if (ratio >= least[i]) return i + 1;
        return 0;
    }
}
