package id.anima;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Pictures of what a country's data bring to the road, for the settings: the signs of an exit, a toll gate with a kilometre post, and the
 * signs that warn.
 * The signs are painted by SignPainter, so they look as the ones on the road do, in the colours and words of the country, with names
 * of places from there.
 */
final class SignExample {
    static final int SIGNS = 0, TOLLS = 1, WARNS = 2;
    /** The units a picture is drawn in. */
    static final float WIDE = 384, HIGH = 152;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    /** Painted once, and again only for another country or language. */
    private String painted;
    private Bitmap exit, on, name, lane, post;
    /** The warnings that are shown: another road joins, or gets a lane of its own, the road gets narrower, a railway with gates. */
    private static final int[] SHOWN = {Lay.Thing.MERGES, Lay.Thing.ADDED, Lay.Thing.NARROW, Lay.Thing.TRAINS};
    private final Bitmap[] warns = new Bitmap[SHOWN.length];

    void draw(Canvas c, int what) {
        String now = Country.now.id + Country.changes + Lang.code;
        if (!now.equals(painted)) {
            paint();
            painted = now;
        }
        if (what == SIGNS) signs(c);
        else if (what == TOLLS) tolls(c);
        else warnings(c);
    }

    private void paint() {
        SignPainter p = new SignPainter();
        String[] here = Country.now.places != null ? Country.now.places : new String[]{Lang.t("Kota A"), Lang.t("Kota B"), Lang.t("Kota C"), Lang.t("Nama gerbang")}; // elsewhere the places have no names
        Lay.Board b = new Lay.Board();
        b.toll = true;
        b.left = true; // where one leaves as a rule: on the side the country drives on
        b.number = "72";
        b.exit = here[0];
        b.next = new String[]{here[1], here[2]};
        int[] boards = Country.now.boards(Route.Way.MOTORWAY);
        Bitmap board = p.boardPicture(b, boards[Math.min(1, boards.length - 1)]);
        exit = half(board, SignPainter.EXIT);
        on = half(board, SignPainter.ON);
        name = half(p.gatePicture(here[3]));
        Bitmap fixed = p.fixedPicture();
        lane = half(fixed, SignPainter.LANE);
        for (int i = 0; i < SHOWN.length; i++) warns[i] = part(fixed, SignPainter.WARNS[SHOWN[i] - 1]);
        post = half(p.postPicture(72, "B"));
    }

    private static Bitmap half(Bitmap of) { return Bitmap.createScaledBitmap(of, of.getWidth() / 2, of.getHeight() / 2, true); }

    /** A part of a picture at half its size: drawn much smaller at once, its letters would fray. */
    private static Bitmap half(Bitmap of, float[] at) { return half(part(of, at)); }

    private static Bitmap part(Bitmap of, float[] at) { return Bitmap.createBitmap(of, Math.round(at[0]), Math.round(at[1]), Math.round(at[2] - at[0]), Math.round(at[3] - at[1])); }

    /** Over the road: the exit on the side one drives on, and what lies straight ahead with an arrow for each lane. */
    private void signs(Canvas c) {
        float x = 6, y = 24, w = SignPainter.W, gap = WIDE - 2 * x - 2 * w, under = y + SignPainter.TAB;
        boolean left = Country.now.left;
        box(c, 0, under + 14, WIDE, under + 22, 0, STEEL);
        box(c, 0, under + 62, WIDE, under + 70, 0, STEEL);
        box(c, 0, under + 8, 6, HIGH, 0, STEEL);
        box(c, WIDE - 6, under + 8, WIDE, HIGH, 0, STEEL);
        picture(c, exit, left ? x : x + w + gap, y, w, SignPainter.H + SignPainter.TAB);
        picture(c, on, left ? x + w + gap : x, under, w, SignPainter.H);
    }

    /** A toll gate with its name and the signs over its lanes, and a kilometre post on the side away from the edge one drives on. */
    private void tolls(Canvas c) {
        boolean left = Country.now.left;
        float from = left ? 4 : WIDE - 296, to = from + 292, roof = 16, lanes = 3, each = (to - from - 24) / lanes;
        box(c, 0, HIGH - 12, WIDE, HIGH - 9, 0, STEEL);
        for (int i = 0; i <= lanes; i++) {
            float x = from + 12 + i * each;
            box(c, x - 4, roof + 40, x + 4, HIGH - 12, 0, STEEL);
            box(c, x - 11, HIGH - 50, x + 11, HIGH - 12, 3, BOOTH);
            box(c, x - 8, HIGH - 45, x + 8, HIGH - 30, 1, GLASS);
        }
        box(c, from, roof, to, roof + 40, 4, ROOF);
        box(c, from + 3, roof + 5, to - 3, roof + 35, 2, TRIM);
        float wide = 270, high = wide * SignPainter.GATE_HIGH / SignPainter.GATE_WIDE;
        picture(c, name, (from + to - wide) / 2, roof + 20 - high / 2, wide, high);
        for (int i = 0; i < lanes; i++) picture(c, lane, from + 12 + (i + .5f) * each - 25, roof + 44, 50, 25);
        float at = left ? 316 : WIDE - 370;
        box(c, at + 24, HIGH - 80, at + 30, HIGH - 9, 0, STEEL);
        picture(c, post, at, 40, 54, 81);
    }

    /** The signs beside the road, each on its post. Where one drives on the right they are seen mirrored, as on the road: what joins comes from the other side. */
    private void warnings(Canvas c) {
        float each = WIDE / SHOWN.length, size = 82;
        box(c, 0, HIGH - 12, WIDE, HIGH - 9, 0, STEEL);
        for (int i = 0; i < SHOWN.length; i++) {
            float x = (i + .5f) * each;
            box(c, x - 3, 24 + size * .7f, x + 3, HIGH - 9, 0, STEEL);
            c.save();
            if (!Country.now.left) c.scale(-1, 1, x, 0);
            picture(c, warns[i], x - size / 2, 20, size, size);
            c.restore();
        }
    }

    private static final int STEEL = 0xff8a9099, ROOF = 0xfff4f5f8, TRIM = 0xff1252a8, BOOTH = 0xffc9ccd2, GLASS = 0xff1f2933;

    private void box(Canvas c, float l, float t, float right, float b, float round, int color) {
        r.set(l, t, right, b);
        fill.setColor(color);
        c.drawRoundRect(r, round, round, fill);
    }

    private void picture(Canvas c, Bitmap b, float x, float y, float w, float h) {
        r.set(x, y, x + w, y + h);
        fill.setColor(0xff000000);
        c.drawBitmap(b, null, r, fill);
    }
}
