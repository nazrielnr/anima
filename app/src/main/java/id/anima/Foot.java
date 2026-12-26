package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.View;

/**
 * What lies behind the dock: map and road go on there, more and more out of focus where Android can do that, and sink away towards the foot, as they do
 * behind the status bar. It lies below the cards and the apps, so it never covers one of them.
 */
@SuppressLint("ViewConstructor")
final class Foot extends View {
    /** So much further up than the dock itself it begins. */
    static final int RISE = 26;
    private static final int HIGH = Dock.HEIGHT + RISE;

    private final Edges edges = new Edges();
    private final Glass glass;
    private final RectF at = new RectF();
    private float from, to, there;
    private boolean night;

    Foot(Context c, Glass glass) {
        super(c);
        this.glass = glass;
    }

    /** The map lies here from one side to the other, pixels, and is so far there, 0 to 1. */
    void look(float from, float to, float there, boolean night) {
        if (this.from == from && this.to == to && this.there == there && this.night == night) return;
        this.from = from;
        this.to = to;
        this.there = there;
        this.night = night;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float k = Theme.scale, end = getHeight() / k;
        if (k <= 0) return;
        c.scale(k, k);
        if (there > 0 && to > from) {
            c.save();
            c.translate(0, Screen.bar);
            at.set(from / k, end - HIGH - Screen.bar, to / k, end - Screen.bar);
            glass.melt(c, at, night, there);
            c.restore();
        }
        c.translate(0, end - HIGH);
        edges.foot(c, getWidth() / k, HIGH, night);
    }
}
