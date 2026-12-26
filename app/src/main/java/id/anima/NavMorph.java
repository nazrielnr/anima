package id.anima;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * Turns one navigation card into the next: the plate glides to its new place and size while the old content
 * goes out of focus and the new one comes into focus. The same happens, led by the finger, when the edge
 * between map and car is pulled and the cards go from the one layout to the other. A card that says the same as
 * before stays sharp: every card has its own clock, and a pull only blurs one that has another size at its end.
 */
final class NavMorph {
    static final int MOST = 2;
    private static final long TIME = 460;

    /** One card as it is on the screen. */
    private static final class Card {
        final RectF at = new RectF();
        final Blur picture = new Blur();
    }

    private final NavPainter painter;
    private Card[] now = {new Card(), new Card()}, before = {new Card(), new Card()};
    private int count, countBefore, shape = -1, mode = -1;
    private final long[] start = {Long.MIN_VALUE / 2, Long.MIN_VALUE / 2};
    /** How blurred the old contents were when they were replaced. */
    private final float[] blurBefore = new float[MOST];
    /** The old card out of which each new one grows, or -1, and which of the old ones become nothing. */
    private final int[] from = {-1, -1};
    private final boolean[] leaves = new boolean[MOST];
    private boolean dirty = true;
    private final RectF home = new RectF(), map = new RectF(), to = new RectF();
    /** The first card's upper edge, and how clearly its content can be seen, for the text field on it. */
    float top, clear;

    NavMorph(NavPainter painter) { this.painter = painter; }

    /** The content has changed. */
    void changed() { dirty = true; }

    /** How far the cards have gone from the first layout to the one with the map. */
    static float way(float split) { return Mat.smooth(Mat.clamp((split - .06f) / .84f, 0, 1)); }

    private float progress(long t, int i) { return Mat.clamp((t - start[i]) / (float) TIME, 0, 1); }

    private static float blur(float p) { return 1 - Mat.smooth(Mat.clamp((p - .3f) / .7f, 0, 1)); }

    /** Draws everything; true as long as it has to be drawn again. t: milliseconds. */
    boolean draw(Canvas c, NavState s, Theme theme, float split, boolean open, int pressed, long t) {
        float e = way(split);
        boolean first = e < .5f;
        int wanted = NavPainter.shape(s, open), cards = NavPainter.count(s);
        if (wanted != shape) {
            // On the way only the card with the turn becomes another one; the trip under it stays as it is.
            if (shape >= 0 && count == 2 && cards == 2 && s.mode == mode) {
                if (progress(t, 1) > .45f) {
                    replace(1, t);
                    from[1] = 1;
                    leaves[1] = false;
                }
            } else {
                // Replaced before it could be seen: then the morph goes on, only to something else.
                if (shape >= 0 && progress(t, 0) > .45f) {
                    for (int i = 0; i < MOST; i++) replace(i, t);
                    countBefore = count;
                }
                count = cards;
                origins(s, open, e);
            }
            shape = wanted;
            mode = s.mode;
            dirty = true;
        }
        count = cards;
        if (dirty) {
            dirty = false;
            for (int i = 0; i < count; i++) {
                NavPainter.plate(s, i, false, open, map);
                painter.content(now[i].picture.take(map.right - map.left, map.bottom - map.top), s, theme, i, first, open, NavPainter.NOTHING);
            }
        }
        // A pull is slow enough to be read half way, so it only softens there.
        float pulled = (float) Math.sin(Math.PI * e);
        boolean moving = false;
        for (int j = 0; j < countBefore; j++) {
            float p = progress(t, 0);
            if (!leaves[j] || p >= 1) continue;
            Card b = before[j];
            painter.plate(c, b.at, theme, gone(p));
            content(c, b, b.at, old(p, j), gone(p));
        }
        for (int i = 0; i < count; i++) {
            Card n = now[i];
            float p = progress(t, i), glide = 1 - (1 - p) * (1 - p) * (1 - p), shown = Mat.smooth(Mat.clamp((p - .2f) / .5f, 0, 1));
            int from = p < 1 ? this.from[i] : -1;
            moving |= p < 1;
            target(s, i, open, e);
            float blur = Math.max(blur(p), sameSize() ? 0 : pulled);
            if (from >= 0) {
                RectF b = before[from].at;
                n.at.set(Mat.lerp(b.left, to.left, glide), Mat.lerp(b.top, to.top, glide), Mat.lerp(b.right, to.right, glide), Mat.lerp(b.bottom, to.bottom, glide));
            } else n.at.set(to.left, to.top, to.right, to.bottom);
            painter.plate(c, n.at, theme, from >= 0 || countBefore == 0 ? 1 : shown);
            if (from >= 0) content(c, before[from], n.at, old(p, from), gone(p));
            content(c, n, n.at, Mat.clamp(blur * 2 - 1, 0, 1), shown * Mat.clamp(blur * 2, 0, 1));
            float sharp = shown * Mat.clamp(2 - 2 * blur, 0, 1);
            if (i == 0) {
                top = n.at.top;
                clear = sharp;
            }
            if (sharp <= .004f) continue;
            int save = sharp < 1 ? c.saveLayerAlpha(n.at.left, n.at.top, n.at.right, n.at.bottom, Math.round(sharp * 255)) : c.save();
            c.clipRect(n.at.left, n.at.top, n.at.right, n.at.bottom);
            c.translate(n.at.left, n.at.top);
            painter.content(c, s, theme, i, first, open, pressed);
            c.restoreToCount(save);
        }
        return moving;
    }

    private static void content(Canvas c, Card of, RectF in, float blur, float alpha) {
        c.save();
        c.clipRect(in.left, in.top, in.right, in.bottom);
        c.translate(in.left, in.top);
        of.picture.draw(c, of.picture.width, of.picture.height, blur, alpha);
        c.restore();
    }

    private void target(NavState s, int i, boolean open, float e) {
        NavPainter.plate(s, i, true, open, home);
        NavPainter.plate(s, i, false, open, map);
        to.set(Mat.lerp(home.left, map.left, e), Mat.lerp(home.top, map.top, e), Mat.lerp(home.right, map.right, e), Mat.lerp(home.bottom, map.bottom, e));
    }

    /** Whether the card target() was asked for is as large on both layouts: then it also says the same on both. */
    private boolean sameSize() { return home.right - home.left == map.right - map.left && home.bottom - home.top == map.bottom - map.top; }

    private static float gone(float p) { return 1 - Mat.smooth(Mat.clamp(p / .55f, 0, 1)); }

    /** How blurred the j-th old card is on its way out. */
    private float old(float p, int j) { return Math.max(blurBefore[j], Mat.clamp(p / .35f, 0, 1)); }

    /** The i-th card begins to become another one. */
    private void replace(int i, long t) {
        float p = progress(t, i);
        Card x = before[i];
        before[i] = now[i];
        now[i] = x;
        blurBefore[i] = p < 1 ? blur(p) : 0;
        start[i] = t;
    }

    /** Which old card becomes which new one, and which just leave. */
    private void origins(NavState s, boolean open, float e) {
        java.util.Arrays.fill(leaves, true);
        for (int i = 0; i < MOST; i++) {
            from[i] = i < count ? origin(s, i, open, e) : -1;
            if (from[i] >= 0) leaves[from[i]] = false;
        }
    }

    /** The old card that becomes the i-th new one, or -1: with one card on either side the nearest. */
    private int origin(NavState s, int i, boolean open, float e) {
        if (countBefore == 0) return -1;
        if (countBefore == count) return count == 1 ? 0 : s.mode == NavState.IDLE ? i == 0 ? 1 : -1 : i == 1 ? 0 : -1; // the field and the turn have the same place
        int best = 0;
        float least = 1e9f;
        if (count == 1) {
            target(s, 0, open, e);
            for (int j = 0; j < countBefore; j++) {
                float d = Math.abs(before[j].at.top - to.top);
                if (d < least) { least = d; best = j; }
            }
            return best;
        }
        for (int j = 0; j < count; j++) {
            target(s, j, open, e);
            float d = Math.abs(before[0].at.top - to.top);
            if (d < least) { least = d; best = j; }
        }
        return best == i ? 0 : -1;
    }
}
