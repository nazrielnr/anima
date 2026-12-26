package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Everything drawn over the car below the status bar: speed, direction arrows, how the car is doing, and labels on open doors. */
final class HudPainter {
    private static final String[] PART = {"Pintu depan kiri", "Pintu depan kanan", "Pintu belakang kiri",
            "Pintu belakang kanan", "Bagasi", "Kap mesin"};
    /** Where a label's line touches the car, in metres. */
    private static final float[][] ANCHOR = {{.45f, 1.05f, -1.35f}, {.45f, 1.05f, 1.35f}, {-.6f, 1.05f, -1.35f},
            {-.6f, 1.05f, 1.35f}, {-1.95f, 1.86f, 0}, {1.6f, 1.44f, 0}};

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Icons icons;
    private final float[] at = new float[2];
    private final float[] camera = new float[16];
    /** The outline of the car's top from the rear to the front, metres: how far along, how high, how far to either side. */
    private static final float[][] TOP = {{-1.95f, 1.12f, .66f}, {-1.55f, 1.58f, .5f}, {-.6f, 1.71f, .55f}, {.1f, 1.68f, .55f}, {1.1f, 1.17f, .72f}, {2f, .92f, .65f}};
    /** Where the open tailgate and the open front hood are hinged and where they end. */
    private static final float[][] LID = {{-1.4f, 1.58f, .5f, -2.4f, 1.98f, .5f}, {1.1f, 1.16f, .6f, 2.03f, 1.62f, .6f}};
    /** Upper edge of an open door, from its hinge to its far end: front, rear. */
    private static final float[][] DOOR = {{.8f, 1.2f, .8f, .27f, 1.5f, 1.6f}, {-.24f, 1.55f, .75f, -.79f, 1.5f, 1.6f}};
    /** From a name's upper end to the car, from one name to the next above it, highest place. */
    private static final float ABOVE = 60, ROW = 56, HIGHEST = 22;
    private final float[] px = new float[CarState.PARTS], py = new float[CarState.PARTS], from = new float[CarState.PARTS], to = new float[CarState.PARTS], want = new float[CarState.PARTS];
    private final int[] order = new int[CarState.PARTS], done = new int[CarState.PARTS];
    /** The upper end of each name, eased; NaN while it is not there. */
    private final float[] top = {Float.NaN, Float.NaN, Float.NaN, Float.NaN, Float.NaN, Float.NaN};
    /** A name is on its way to another height: draw again. */
    boolean settling;

    /** The speed stands in the upper right corner, at the driver's side, whatever else is seen: its size there, and how much place it may need. */
    private static final float BASE = 76, UNIT = 105, SIZE = 98, CORNER = 190;
    /** The first line of the row with temperatures, battery and oil. */
    private static float values() { return CardPainter.top - 60; }
    /** Which card lies in the car's panel, eased: the one about the car says the same as the row. */
    float page;

    HudPainter(Icons icons) { this.icons = icons; }

    /** How far what belongs to driving is there; an app over the whole screen hides it. */
    static float driving(CarScene.Frame f) { return Mat.clamp(f.going * 1.6f - .6f, 0, 1) * (1 - f.over); }

    /** Whether the speed lies at x, y; parked there is none. */
    static boolean onSpeed(CarScene.Frame f, float x, float y) { return f.going > .5f && x > f.width - StatusPainter.MARGIN - CORNER && y < UNIT + 8; }

    /** How much of the upper right corner it takes with its arrows, from the edge of the screen; and down to where from below the status bar. */
    static final float SPEED_TAKES = StatusPainter.MARGIN + 190 + 100, SPEED_HIGH = 111;

    /** The short line that says: this edge between map and car can be pulled. hold: from 0, left alone, to 1, in the hand. */
    void handle(Canvas c, Theme t, CarScene.Frame f, float hold) {
        if (!f.tall) {
            handle(c, t, f, Mat.clamp(f.left + 11, 11, f.width - 11), hold);
            return;
        }
        float y = Mat.clamp(f.deep - 11, 11, f.height - f.bar - 11), half = Mat.lerp(28, 36, hold); // there it lies across the screen
        pen(t, hold);
        c.drawLine(f.width / 2f - half, y, f.width / 2f + half, y, line);
    }

    /** How far below the status bar the middle of the lines between views lies. */
    static float middle(CarScene.Frame f) { return f.tall ? f.deep / 2f : f.deep / 2f - 40; }

    /** The same at x, for a border between two views. */
    void handle(Canvas c, Theme t, CarScene.Frame f, float x, float hold) {
        float mid = middle(f), half = Mat.lerp(28, 36, hold);
        pen(t, hold);
        c.drawLine(x, mid - half, x, mid + half, line);
    }

    private void pen(Theme t, float hold) {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeWidth(Mat.lerp(5, 6, hold));
        line.setColor(Theme.alpha(t.ink, Mat.lerp(.32f, .5f, hold)));
    }

    /**
     * drive runs 0 (parked) to 1 (driving). speed is the eased number to show, left and right are the
     * eased brightness of the direction arrows, label[i] the eased visibility of part i's label.
     */
    void draw(Canvas c, CarState s, Theme t, CarScene.Frame f, float speed, float left, float right, float[] label) {
        float in = driving(f), drive = f.going;
        if (!Switch.on(Switch.ARROWS)) left = right = 0;
        if (in > 0) {
            icons.outline(Theme.alpha(t.outline, in), StatusPainter.OUTLINE);
            speed(c, s, t, f, speed, left, right);
            icons.outline(0, 0);
        }
        speed(c, s, t, f, speed, left, right);

        float show = Mat.clamp((f.split - .75f) * 4, 0, 1) * Mat.clamp(1 - (f.split - 1) * 5, 0, 1) * Mat.clamp(1 - drive * 3, 0, 1) * Mat.clamp(1 - Math.max(f.tuck, f.away) * 4, 0, 1)
                * Mat.clamp(Math.abs(page - Deck.index(Deck.CAR)) * 2, 0, 1);
        if (show > 0 && Switch.on(Switch.ROW)) values(c, text, s, t, f.pagesLeft() + CardPainter.MARGIN, f.width - CardPainter.MARGIN, values() + (1 - show) * 10, show);

        if (f.left < f.width) { // these stand where the car really is
            int save = Flip.back(c, 0, f.width);
            boolean turned = Flip.on;
            Flip.on = false;
            if (Switch.on(Switch.DOORS)) labels(c, s, t, f, label);
            Flip.on = turned;
            c.restoreToCount(save);
        }
    }

    /** So far down speed and arrows make way for a card. */
    float lower;

    /** The speed and the direction arrows, or their outline. */
    private void speed(Canvas c, CarState s, Theme t, CarScene.Frame f, float speed, float left, float right) {
        float drive = f.going, in = driving(f), end = f.width - StatusPainter.MARGIN, low = (f.tall ? 16 : 0) + lower; // the map's edge lies right above it there
        if (in > 0 && Switch.on(Switch.SPEED)) {
            type(SIZE, Theme.regular, Theme.alpha(t.ink, in), Paint.Align.RIGHT);
            text.setLetterSpacing(-.032f);
            text.setFontFeatureSettings("tnum");
            Flip.text(c, Float.isNaN(speed) ? "–" : String.valueOf(Math.round(Units.speed(speed))), end + 3, BASE + low + (1 - in) * 14, text);
            text.setLetterSpacing(0);
            text.setFontFeatureSettings(null);
            int n = 0, one = 0;
            for (int i = 0; i < CarState.PARTS; i++) if (s.open[i]) { n++; one = i; }
            type(21, Theme.medium, Theme.alpha(n > 0 ? t.red : mix(t.second, t.ink, .7f), in), Paint.Align.RIGHT);
            Flip.text(c, n == 0 ? Units.speedName() : n == 1 ? Lang.f("%s terbuka", Lang.t(PART[one])) : Lang.f("%s pintu terbuka", n), end, UNIT + low, text);
        }
        // Both arrows stand beside the number, each at its own side.
        float ax = end - CORNER * drive - 75, ay = Mat.lerp(28, BASE - SIZE * .36f, drive) + low * drive;
        left *= 1 - f.over;
        right *= 1 - f.over;
        if (left > .01f) icons.turn(c, Flip.on ? ax + 50 : ax, ay, 44, -1, Theme.alpha(t.green, left));
        if (right > .01f) icons.turn(c, Flip.on ? ax : ax + 50, ay, 44, 1, Theme.alpha(t.green, right));
    }

    /** Temperatures, battery and oil between two places of the screen; y: the foot of the numbers. */
    private static void values(Canvas c, Paint text, CarState s, Theme t, float left, float right, float y, float a) {
        text.setTextAlign(Paint.Align.CENTER);
        Reading[] all = Reading.row;
        int n = 0, at = 0;
        for (Reading g : all) if (!g.missing(s)) n++;
        float each = (right - left) / Math.max(3, n), from = (left + right - n * each) / 2;
        for (Reading g : all) if (!g.missing(s)) value(c, text, s, t, g, from + each * (at++ + .5f), y, 20, 27, a);
    }

    /** A value with its name below it, which is small and lies down lower; the text's alignment is the caller's. */
    static void value(Canvas c, Paint text, CarState s, Theme t, Reading g, float x, float y, float small, float down, float a) {
        if (g.missing(s)) return;
        String value = g.text(s);
        int warns = g.warns(s);
        text.setTypeface(Theme.medium);
        text.setTextSize(27);
        text.setColor(Theme.alpha(warns == 2 ? t.red : warns == 1 ? t.amber : t.ink, a));
        Flip.text(c, value == null ? "–" : value, x, y, text);
        text.setTypeface(Theme.regular);
        text.setTextSize(small);
        text.setColor(Theme.alpha(t.second, a));
        Flip.text(c, Lang.t(g.name), x, y + down, text);
    }

    /**
     * Name and line of each open part. A name stands close above that part of the car that lies under it, where nothing hides it;
     * only where two would meet, or a line would cross a name, one goes up.
     */
    private void labels(Canvas c, CarState s, Theme t, CarScene.Frame f, float[] label) {
        settling = false;
        float show = 1 - Mat.clamp(Math.max(f.drive, f.looks) * 3, 0, 1);
        int n = 0;
        boolean any = false;
        for (float l : label) any |= l * show >= .01f;
        if (any) CarCamera.look(f, camera); // once for all points of a picture
        for (int i = 0; i < CarState.PARTS; i++) {
            if (label[i] * show < .01f || !project(f, ANCHOR[i][0], ANCHOR[i][1], ANCHOR[i][2])) {
                top[i] = Float.NaN;
                continue;
            }
            px[i] = at[0];
            py[i] = at[1];
            int k = n++; // from the right to the left
            while (k > 0 && px[i] > px[order[k - 1]]) order[k] = order[--k];
            order[k] = i;
        }
        if (n == 0) return;
        for (int k = 0; k < n; k++) {
            int i = order[k];
            type(18, Theme.regular, 0, Paint.Align.LEFT);
            float wide = 14 + text.measureText(Lang.t(PART[i]));
            boolean flip = px[i] + wide > (f.flip ? f.across() : f.width) - StatusPainter.MARGIN;
            if (px[i] - wide > (f.flip ? 0 : f.width - f.across()) + 12) for (int m = 0; m < k; m++) // the line of the one beside would go through the name
                flip |= left(order[m]) && px[order[m]] < px[i] + wide;
            from[i] = flip ? px[i] - wide : px[i];
            to[i] = from[i] + wide;
            want[i] = Math.min(outline(f, from[i], to[i], TOP.length, label) - ABOVE, py[i] - 80);
        }
        // Names at the right of their line from the right on, then those at the left from the left on: so each has to mind only those before it.
        float highest = HIGHEST;
        int placed = 0;
        for (int k = 0; k < 2 * n; k++) {
            int i = k < n ? order[k] : order[2 * n - 1 - k];
            if (left(i) != k >= n) continue;
            for (boolean again = true; again; ) {
                again = false;
                for (int m = 0; m < placed; m++) {
                    int o = done[m];
                    boolean meet = from[i] < to[o] + 16 && from[o] < to[i] + 16 && Math.abs(want[i] - want[o]) < ROW - 1;
                    boolean cross = px[o] > from[i] - 6 && px[o] < to[i] + 6 && want[i] > want[o] - ROW + 1 && want[i] < py[o];
                    if (meet || cross) {
                        want[i] = want[o] - ROW;
                        again = true;
                    }
                }
            }
            done[placed++] = i;
            highest = Math.min(highest, want[i]);
        }
        for (int k = 0; k < n; k++) {
            int i = order[k];
            float goal = want[i] + HIGHEST - highest; // too many for the space: all lower, over the car
            if (Float.isNaN(top[i]) || Math.abs(goal - top[i]) < .5f) top[i] = goal;
            else {
                top[i] += (goal - top[i]) * .22f;
                settling = true;
            }
            float a = label[i] * show, x = px[i], y = top[i];
            line.setStyle(Paint.Style.FILL);
            line.setColor(Theme.alpha(t.red, a));
            c.drawRect(x - .8f, y, x + .8f, Mat.lerp(y, py[i], Mat.smooth(a)), line);
            if (a > .9f) c.drawCircle(x, py[i], 4.5f, line);
            // The car is black: a name that has to stand on it turns white.
            float dark = Mat.clamp((y + 44 - outline(f, from[i], to[i], TOP.length, null)) / 16, 0, 1);
            Paint.Align align = left(i) ? Paint.Align.RIGHT : Paint.Align.LEFT;
            type(18, Theme.regular, Theme.alpha(mix(t.second, 0xffe6eaf0, dark), a), align);
            c.drawText(Lang.t(PART[i]), x + (left(i) ? -14 : 14), y + 14, text);
            type(23, Theme.medium, Theme.alpha(mix(t.ink, 0xffffffff, dark), a), align);
            c.drawText(Lang.t("Terbuka"), x + (left(i) ? -14 : 14), y + 42, text);
        }
    }

    /** Whether name i stands at the left of its line. */
    private boolean left(int i) { return from[i] < px[i]; }

    /** The highest place of the car between two places of the screen, along the first points of its outline and, with label, its open lids. */
    private float outline(CarScene.Frame f, float a, float b, int points, float[] label) {
        float y = f.height;
        for (int side = -1; side < 2; side += 2) {
            for (int i = 0; i + 1 < points; i++) {
                float[] p = TOP[i], q = TOP[i + 1];
                y = Math.min(y, edge(f, a, b, p[0], p[1], side * p[2], q[0], q[1], side * q[2]));
                if (side > 0) y = Math.min(y, edge(f, a, b, q[0], q[1], -q[2], q[0], q[1], q[2]));
            }
            if (label != null) for (int i = 0; i < 2; i++) if (label[2 * i + (side + 1) / 2] > 0) {
                float[] p = DOOR[i];
                y = Math.min(y, edge(f, a, b, p[0], p[1], side * p[2], p[3], p[4], side * p[5]));
            }
            if (label != null) for (int i = 0; i < 2; i++) if (label[CarState.TRUNK + i] > 0) {
                float[] p = LID[i];
                float up = Mat.smooth(Math.min(label[CarState.TRUNK + i] * 2, 1)), e = Mat.lerp(p[1], p[4], up);
                y = Math.min(y, edge(f, a, b, p[0], p[1], side * p[2], p[3], e, side * p[5]));
                if (side > 0) y = Math.min(y, edge(f, a, b, p[3], e, -p[5], p[3], e, p[5]));
            }
        }
        return y;
    }

    /** Where a place of the car is seen. All places here are those of a car of the usual size. */
    private boolean project(CarScene.Frame f, float x, float y, float z) {
        float[] car = CarCamera.size;
        return CarCamera.project(f, camera, x * car[0], y * car[1], z * car[2], at);
    }

    /** The highest place between a and b of the line from one point of the car to another; the screen's foot if it is not there. */
    private float edge(CarScene.Frame f, float a, float b, float x0, float y0, float z0, float x1, float y1, float z1) {
        if (!project(f, x0, y0, z0)) return f.height;
        float u = at[0], v = at[1];
        if (!project(f, x1, y1, z1)) return f.height;
        float w = at[0] - u, low = Math.min(u, at[0]), high = Math.max(u, at[0]);
        if (high < a || low > b) return f.height;
        float k = Math.abs(w) < 1 ? 0 : Mat.clamp((a - u) / w, 0, 1), m = Math.abs(w) < 1 ? 1 : Mat.clamp((b - u) / w, 0, 1);
        return Math.min(Mat.lerp(v, at[1], k), Mat.lerp(v, at[1], m));
    }

    static int mix(int a, int b, float k) {
        int out = 0;
        for (int i = 0; i < 32; i += 8) out |= Math.round(Mat.lerp(a >>> i & 255, b >>> i & 255, k)) << i;
        return out;
    }

    private void type(float size, android.graphics.Typeface face, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(face);
        icons.ink(text, size, color);
        text.setTextAlign(align);
    }
}
