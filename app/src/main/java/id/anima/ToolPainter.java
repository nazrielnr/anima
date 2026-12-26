package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * One button at the map's lower right corner: it brings the map back to the car, or opens the tools above it: direction,
 * view from above, scale, whole route, Google Maps. They are also there as long as the map does not follow the car.
 * A narrow map only has the way back.
 */
final class ToolPainter {
    static final int NONE = -1, NORTH = 0, TILT = 1, PLUS = 2, MINUS = 3, WHOLE = 4, GOOGLE = 5, BACK = 6, MORE = 7;
    static final float SIZE = 64, MARGIN = 16;
    private static final float STEP = 56, ABOVE = 8;

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Icons icons;
    /** The map behind the buttons, or null. */
    Glass glass;
    /** How far the tools are open, eased; NaN before the first picture. */
    private float open = Float.NaN;
    /** They are on their way: draw again. */
    boolean settling;

    ToolPainter(Icons icons) { this.icons = icons; }

    static float shown(CarScene.Frame f) { return Mat.clamp((f.mapped - .7f) / .3f, 0, 1); }

    private static float left(CarScene.Frame f) { return f.map - MARGIN - SIZE; }

    /** How far the map alone fills the screen: then speed and cards lie on it. */
    private static float whole(CarScene.Frame f) { return Mat.clamp(f.split - 1, 0, 1) * (1 - f.over); }

    /** The button's upper edge: above the cards where they lie on the map. */
    private static float backTop(CarScene.Frame f) {
        float foot = f.deep - CardPainter.UNDER;
        return (f.tall ? foot : Mat.lerp(foot, foot - CardPainter.HEIGHT - 12, f.narrow() ? 1 : whole(f))) - SIZE;
    }

    /** Which button lies at x, y. moved: the map no longer follows the car; open: the user wants to see the tools. */
    static int at(CarScene.Frame f, boolean route, boolean moved, boolean open, float x, float y) {
        if (shown(f) < .5f || x < left(f) - 8 || x > left(f) + SIZE + 8) return NONE;
        float top = backTop(f);
        if (y >= top - ABOVE / 2 && y <= top + SIZE + 8) return moved ? BACK : f.narrow() ? NONE : MORE;
        if (f.narrow() || !moved && !open) return NONE;
        int n = route ? 6 : 5, i = (int) Math.floor((y - (top - ABOVE - n * STEP)) / STEP);
        return i < 0 || i >= n ? NONE : i == WHOLE && !route ? GOOGLE : i;
    }

    /** needle: how far north is turned from straight up, degrees. */
    void draw(Canvas c, CarScene.Frame f, Theme t, boolean route, boolean moved, boolean open, boolean flat, boolean north, float needle, int pressed) {
        float a = shown(f), l = left(f), back = backTop(f), want = moved || open ? 1 : 0;
        this.open = Float.isNaN(this.open) || a == 0 || Math.abs(want - this.open) < .01f ? want : this.open + (want - this.open) * .3f;
        settling = this.open != want;
        if (a <= 0) return;
        if (moved || !f.narrow()) {
            r.set(l, back, l + SIZE, back + SIZE);
            plate(c, t, a);
            if (pressed == BACK || pressed == MORE) press(c, t, l, back, SIZE, a);
            icons.draw(c, Icons.LOCATE, l + SIZE / 2 - 1, back + SIZE / 2 + 1, 32, Theme.alpha(moved ? t.blue : t.ink, a));
        }
        a *= this.open;
        int n = f.narrow() || a <= .004f ? 0 : route ? 6 : 5;
        float y = back - ABOVE - n * STEP + (1 - this.open) * 12;
        r.set(l, y, l + SIZE, y + n * STEP);
        if (n > 0) plate(c, t, a);
        for (int i = 0; i < n; i++) {
            int what = i == WHOLE && !route ? GOOGLE : i;
            float cx = l + SIZE / 2, cy = y + i * STEP + STEP / 2;
            if (what == pressed) press(c, t, l, y + i * STEP, STEP, a);
            int ink = Theme.alpha(t.ink, a);
            if (what == NORTH) {
                c.save();
                c.translate(cx, cy);
                c.rotate(Flip.on ? -needle : needle);
                icons.draw(c, Icons.NORTH, 0, 0, 32, north ? Theme.alpha(t.blue, a) : ink);
                c.restore();
            } else if (what == TILT) {
                text.setTypeface(Theme.medium);
                text.setTextSize(22);
                text.setTextAlign(Paint.Align.CENTER);
                text.setColor(ink);
                Flip.text(c, flat ? "3D" : "2D", cx, cy + 8, text);
            } else icons.draw(c, what == PLUS ? Icons.PLUS : what == MINUS ? Icons.MINUS : what == WHOLE ? Icons.WHOLE : Icons.MAPS, cx, cy, 30, ink);
        }
    }

    private void plate(Canvas c, Theme t, float a) {
        if (glass != null) glass.plate(c, r, t, a, 0, 0, 1, 1);
        else {
            fill.setColor(Theme.alpha(t.card, a));
            c.drawRoundRect(r, Theme.ROUND, Theme.ROUND, fill);
        }
        Glass.rim(c, r, t, a);
    }

    private void press(Canvas c, Theme t, float left, float top, float high, float a) {
        r.set(left + 5, top + 5, left + SIZE - 5, top + high - 5);
        fill.setColor(Theme.alpha(t.line, a));
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
    }
}
