package id.anima;

/**
 * How a road turns, out of the straight pieces that a map has instead of bends. Each corner is spread evenly over half of the pieces
 * beside it, as far as the road still keeps to its place, so that a bend out of many corners turns all the way as it does in
 * reality, instead of only at the corners. No Android classes.
 */
final class Bends {
    /** Metres that the road may leave the corner aside, and over how many a corner is spread at least and at most to each side. */
    private static final float ASIDE = 1.5f, LEAST = 9, MOST = 60;
    /** Metres before and after a place over which it is evened out: nobody turns the wheel at once. */
    private static final float EVEN = 11;

    private final float[] at, turn, before, after;
    /** Of the first piece, and all turned up to each corner; radians, to the right. */
    private final double[] sum;
    private final int n;

    /** at: metres at each point, heading: radians of the piece behind it, to the right. */
    Bends(float[] at, double[] heading, int points) {
        n = Math.max(0, points - 2);
        this.at = new float[n];
        turn = new float[n];
        before = new float[n];
        after = new float[n];
        sum = new double[n + 1];
        sum[0] = points > 1 ? heading[0] : 0;
        for (int i = 0; i < n; i++) {
            this.at[i] = at[i + 1];
            double d = heading[i + 1] - heading[i];
            while (d > Math.PI) d -= 2 * Math.PI;
            while (d < -Math.PI) d += 2 * Math.PI;
            turn[i] = (float) d;
            sum[i + 1] = sum[i] + d;
            float far = Mat.clamp(4 * ASIDE / Math.max(.01f, (float) Math.abs(d)), LEAST, MOST);
            before[i] = Math.max(1, Math.min(far, (at[i + 1] - at[i]) / 2));
            after[i] = Math.max(1, Math.min(far, (at[i + 2] - at[i + 1]) / 2));
        }
    }

    private int first(float metres) {
        int lo = 0, hi = n;
        while (lo < hi) {
            int mid = (lo + hi) / 2;
            if (at[mid] < metres) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    /** 1 / metres, to the right. */
    float bend(float metres) {
        double all = 0;
        for (int i = first(metres - MOST - EVEN); i < n && at[i] < metres + MOST + EVEN; i++) {
            float from = Math.max(at[i] - before[i], metres - EVEN), to = Math.min(at[i] + after[i], metres + EVEN);
            if (to > from) all += turn[i] * (to - from) / (before[i] + after[i]);
        }
        return (float) (all / (2 * EVEN));
    }

    /** The direction there in radians; not brought back into one circle. */
    double heading(float metres) {
        int i = first(metres - MOST);
        double all = sum[i];
        for (; i < n && at[i] < metres + MOST; i++) all += turn[i] * Mat.clamp((metres - at[i] + before[i]) / (before[i] + after[i]), 0, 1);
        return all;
    }
}
