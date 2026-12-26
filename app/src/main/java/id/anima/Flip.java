package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * For a driver who sits at the left everything lies the other way round. All places are worked out for a driver at the right; the canvas
 * is turned over once for all of them, and whatever is to be read or recognised is turned back where it stands. UI thread only.
 */
final class Flip {
    /** What is drawn at this moment is turned over, and how wide the screen is, in the measure of the layout. */
    static boolean on;
    static float width;

    private Flip() { }

    /** Turns the whole picture over if that is wanted; end() puts everything back. */
    static int begin(Canvas c, CarScene.Frame f) {
        int save = c.save();
        on = f.flip;
        width = f.width;
        if (on) {
            c.translate(width, 0);
            c.scale(-1, 1);
        }
        return save;
    }

    static void end(Canvas c, int save) {
        c.restoreToCount(save);
        on = false;
    }

    /** Turns what lies between l and r back, as one thing. The caller sets "on" to false for what is drawn in it, and then to what it was. */
    static int back(Canvas c, float l, float r) {
        int save = c.save();
        if (on) {
            c.translate(l + r, 0);
            c.scale(-1, 1);
        }
        return save;
    }

    /** Where something between l and r really lies on the screen. */
    static float left(float l, float r) { return on ? width - r : l; }

    static void text(Canvas c, String s, float x, float y, Paint p) {
        if (!on) {
            c.drawText(s, x, y, p);
            return;
        }
        float w = p.measureText(s), l = p.getTextAlign() == Paint.Align.LEFT ? x : p.getTextAlign() == Paint.Align.CENTER ? x - w / 2 : x - w;
        c.save();
        c.translate(2 * l + w, 0);
        c.scale(-1, 1);
        c.drawText(s, x, y, p);
        c.restore();
    }
}
