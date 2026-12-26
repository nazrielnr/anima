package id.anima;

import java.util.ArrayList;
import java.util.List;

/**
 * Learns the gears of a gearbox that no profile describes: in each gear engine and wheels turn in one fixed ratio, so on the road the ratios pile up in a few places.
 * With a clutch these are sharp; a gearbox without steps has none, and then nothing is learned. No Android classes, so the PC can test it.
 */
final class GearLearner {
    private static final double STEP = Math.log(1.02);
    private static final int FROM = 110, BINS = 170; // from 9 to 250 turns a minute for each km/h
    /** Seconds in one place until it counts as a gear, and all of them when older ones begin to fade. */
    private static final float ENOUGH = 10, MANY = 4000;
    /** Two gears are at least so many places apart. */
    private static final int APART = 6;
    /** The first gear of a car turns the engine at least so often for each km/h, the second at least so. */
    private static final float FIRST = 104, SECOND = 60;
    /** So near to its place a gear is believed. */
    private static final float NEAR = .055f;

    private final float[] time = new float[BINS];
    private float all, before = Float.NaN;
    private long at;
    private int rests;
    private int[] number = {};
    private float[] ratio = {};
    private boolean stale;

    void learn(float kmh, int rpm, boolean reverse, long now) {
        float r = kmh >= 9 && rpm >= 1000 && !reverse ? rpm / kmh : Float.NaN, dt = Math.min(1, (now - at) / 1000f);
        at = now;
        rests = Math.abs(r / before - 1) < .015f ? rests + 1 : 0;
        before = r;
        int k = bin(r);
        if (rests < 2 || k < 0) return;
        time[k] += dt;
        all += dt;
        stale = true;
        if (all > MANY) {
            all /= 2;
            for (int i = 0; i < BINS; i++) time[i] /= 2;
        }
    }

    private static int bin(float r) {
        if (!(r > 0)) return -1;
        int k = (int) Math.round(Math.log(r) / STEP) - FROM;
        return k >= 1 && k < BINS - 1 ? k : -1;
    }

    /** The gear that fits, or 0. */
    int gear(float kmh, int rpm) {
        if (stale) find();
        float r = rpm / kmh;
        for (int i = 0; i < ratio.length; i++) if (Math.abs(r / ratio[i] - 1) < NEAR) return number[i];
        return 0;
    }

    private float near(int k) { return time[k - 1] + time[k] + time[k + 1]; }

    private void find() {
        stale = false;
        List<Integer> peaks = new ArrayList<>();
        float held = 0;
        for (int k = BINS - 2; k >= 1; k--) {
            if (near(k) < ENOUGH) continue;
            boolean top = true;
            for (int o = Math.max(1, k - APART + 1); o <= Math.min(BINS - 2, k + APART - 1); o++) top &= near(o) < near(k) || o == k || near(o) == near(k) && o < k;
            if (!top) continue;
            peaks.add(k);
            held += near(k);
        }
        if (peaks.isEmpty() || held < .5f * all) { // spread out evenly: a gearbox without steps
            ratio = new float[0];
            number = new int[0];
            return;
        }
        ratio = new float[peaks.size()];
        number = new int[peaks.size()];
        for (int i = 0; i < ratio.length; i++) {
            int k = peaks.get(i);
            double sum = 0, weight = 0;
            for (int o = k - 1; o <= k + 1; o++) {
                sum += time[o] * (o + FROM);
                weight += time[o];
            }
            ratio[i] = (float) Math.exp(sum / weight * STEP);
            // One that has not been driven in long enough leaves a gap.
            number[i] = i == 0 ? ratio[0] >= FIRST ? 1 : ratio[0] >= SECOND ? 2 : 3 : number[i - 1] + (ratio[i - 1] / ratio[i] > 2.3f ? 2 : 1);
        }
    }

    int known() {
        if (stale) find();
        return ratio.length;
    }

    String write() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < BINS; i++) if (time[i] >= .5f) s.append(i).append(':').append(Math.round(time[i])).append(' ');
        return s.toString();
    }

    void read(String s) {
        if (s == null) return;
        for (String p : s.trim().split(" ")) try {
            int c = p.indexOf(':');
            if (c < 0) continue;
            int k = Integer.parseInt(p.substring(0, c));
            float t = Float.parseFloat(p.substring(c + 1));
            if (k < 1 || k >= BINS - 1 || !(t > 0)) continue;
            time[k] = t;
            all += t;
        } catch (NumberFormatException e) { /* that place begins anew */ }
        stale = true;
    }
}
