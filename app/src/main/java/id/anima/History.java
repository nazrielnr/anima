package id.anima;

import java.util.HashMap;
import java.util.Map;

/** The last minutes of the readings that have a card, one number every two seconds. UI thread. */
final class History {
    static final int KEPT = 90;
    private static final long EACH_MS = 2000;
    private static final Map<String, float[]> ALL = new HashMap<>();
    private static long at = Long.MIN_VALUE / 2;
    /** Where the newest one lies in all of them. */
    private static int head;

    private History() { }

    static void step(CarState s, long now) {
        if (now - at < EACH_MS) return;
        at = now;
        head = (head + 1) % KEPT;
        for (String c : Deck.cards) {
            if (!c.startsWith(Deck.OF)) continue;
            float[] h = ALL.get(c);
            if (h == null) {
                java.util.Arrays.fill(h = new float[KEPT], Float.NaN);
                ALL.put(c, h);
            }
            Reading r = Reading.of(c.substring(Deck.OF.length()));
            h[head] = r == null ? Float.NaN : r.raw(s);
        }
    }

    /** i: 0 the oldest, KEPT - 1 the newest; NaN where nothing was known. */
    static float of(String card, int i) {
        float[] h = ALL.get(card);
        return h == null ? Float.NaN : h[(head + 1 + i) % KEPT];
    }
}
