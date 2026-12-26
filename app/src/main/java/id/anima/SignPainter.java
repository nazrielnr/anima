package id.anima;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.nio.ByteBuffer;

/**
 * Paints the signs of the road for Gantry. In Indonesia they are made as PM 13/2014 says: over the road the exit on green with its number on
 * white, and what lies straight ahead on blue; between road and ramp both on green; there the round blue arrows and the yellow and black
 * of the obstacle; kilometre posts, and the sign where a toll road begins. Other countries have
 * their own colours, words, posts and shapes of warning for them, see Country.
 */
final class SignPainter {
    /** The picture with the four signs of a fork, points; and where each of them lies in it: left, top, right, bottom. */
    static final int WIDE = 1024, HIGH = 512;
    /** One sign, in the units it is painted in: how wide, how high over the road and between the roads, and the exit's number above it. */
    static final float W = 180, H = 88, LOW = 64, TAB = 22;
    private static final float K = 2.75f;
    static final float[] EXIT = place(4, 4, H + TAB), ON = place(516, 4, H), NOSE_RAMP = place(4, 320, LOW), NOSE_ON = place(516, 320, LOW);

    /** The picture of what is always the same, points, and what lies where in it. */
    static final int FIXED = 512;
    static final float[] TO_LEFT = {2, 2, 126, 126}, TO_RIGHT = {130, 2, 254, 126}, CHEVRONS = {260, 2, 348, 178}, BARRIER = {2, 260, 254, 384}, TOLL = {260, 260, 508, 416};
    /** Warnings, in the country's shape: another road joins from the left, or gets a lane of its own; this one joins another from the left; the road gets narrower; a railway with gates, and without. See Lay.Thing. */
    static final float[][] WARNS = {{2, 130, 126, 254}, {130, 130, 254, 254}, {2, 386, 126, 510}, {130, 386, 254, 510}, {260, 420, 348, 508}, {352, 420, 440, 508}};
    /** The cross at a railway. */
    static final float[] CROSS = {356, 84, 504, 200};
    /** Above each lane of a toll gate. */
    static final float[] LANE = {352, 2, 508, 80};
    /** The picture with the name of a toll gate. */
    static final int GATE_WIDE = 512, GATE_HIGH = 48;
    /** The picture of a kilometre post. */
    static final int POST_WIDE = 128, POST_HIGH = 192;

    private static final int GREEN = 0xff0b7347, BLUE = 0xff1557b0, WHITE = 0xffffffff, INK = 0xff14171b, YELLOW = 0xfff6b70c, RED = 0xffc8232c, BLACK = 0xff15171a, AMBER = 0xffffd200;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    /** What was painted last: it is the same for many positions of the car. */
    private final Lay.Thing[] last = new Lay.Thing[3];
    private int next;
    private Lay.Thing post, gate;

    private static float[] place(float x, float y, float high) { return new float[]{x, y, x + W * K, y + high * K}; }

    /** Paints all signs of a plan that have not been painted yet. */
    void paint(Lanes.Plan p) {
        for (Lay.Thing t : p.things) if (t.kind == Lay.Thing.OVER) t.art = over(t);
        else if (t.kind == Lay.Thing.POST) {
            if (post == null || !post.same(t)) {
                t.art = post(t.km, t.way);
                post = t;
            } else t.art = post.art;
        }
        for (Lay.Thing t : p.things) if (t.kind == Lay.Thing.GATE) {
            if (gate == null || !gate.same(t)) {
                t.art = gate(t.way);
                gate = t;
            } else t.art = gate.art;
        }
        if (p.board == null || p.boardAt > 200) return;
        Lay.Thing t = new Lay.Thing(); // the signs between the roads are in every one of its pictures
        t.kind = Lay.Thing.OVER;
        t.km = 200;
        t.board = p.board;
        p.board.art = over(t);
    }

    private ByteBuffer over(Lay.Thing t) {
        for (Lay.Thing o : last) if (o != null && o.same(t)) return o.art;
        t.art = board(t.board, t.km);
        last[next++ % last.length] = t;
        return t.art;
    }

    ByteBuffer board(Lay.Board b, int metres) { return points(boardPicture(b, metres)); }

    Bitmap boardPicture(Lay.Board b, int metres) {
        Bitmap p = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(p);
        String[] ramp = b.ramp != null ? b.ramp.places : b.exit != null ? new String[]{b.exit} : new String[0], on = b.on != null ? b.on.places : b.next != null ? b.next : new String[0];
        String road = number(b.ramp), further = number(b.on);
        String far = Country.now.far(metres);
        // The one that the route takes is bright; without a route both are.
        boolean takes = !b.guided || b.takes, stays = !b.guided || !b.takes, left = b.left == Country.now.left; // else the board has been worked out in the mirror
        int exit = Country.now.exit, ahead = Country.now.ahead;
        begin(c, EXIT);
        if (b.toll) tab(c, b.number, left);
        c.translate(0, TAB);
        sign(c, H, exit, takes, left ? -45 : 45, left, 1, ramp, road, far);
        c.restore();
        begin(c, ON);
        sign(c, H, ahead, stays, 180, true, b.lanes, on, further, null);
        c.restore();
        begin(c, NOSE_RAMP);
        sign(c, LOW, exit, takes, left ? -45 : 45, left, 1, ramp, road, null);
        c.restore();
        begin(c, NOSE_ON);
        sign(c, LOW, exit, stays, 0, !left, 1, on, further, null);
        c.restore();
        return p;
    }

    private static void begin(Canvas c, float[] at) {
        c.save();
        c.translate(at[0], at[1]);
        c.scale(K, K);
    }

    /** The number of the national road; those of smaller ones are written on no such sign. */
    private static String number(Route.Sign s) {
        if (s != null) for (String n : s.roads) if (n.matches(Country.now.home() ? "\\d{1,2}" : "[\\p{L}\\d][\\p{L}\\d .-]{0,5}")) return n;
        return null;
    }

    /** KELUAR and the exit's number, which is the kilometre. */
    private void tab(Canvas c, String number, boolean left) {
        type(13.5f, INK, Paint.Align.LEFT);
        String says = Country.now.word;
        if (says.isEmpty() && number == null) return;
        float word = says.isEmpty() ? 0 : text.measureText(says) + 16, n = number == null ? 0 : text.measureText(number) + 16, x = left ? 6 : W - 6 - word - n;
        plate(c, x, 1, word + n, TAB - 2, 3, WHITE, INK);
        c.drawText(says, x + 8, 15.8f, text);
        if (number == null) return;
        if (word > 0) c.drawRect(x + word - .6f, 1, x + word + .6f, TAB - 1, fill(INK));
        c.drawText(number, x + word + 8, 15.8f, text);
    }

    /** A plate with a border inside its rim. */
    private void plate(Canvas c, float x, float y, float w, float h, float round, int color, int border) {
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, round, round, fill(color));
        r.set(x + 1.6f, y + 1.6f, x + w - 1.6f, y + h - 1.6f);
        c.drawRoundRect(r, round - 1, round - 1, fill(border));
        r.set(x + 2.9f, y + 2.9f, x + w - 2.9f, y + h - 2.9f);
        c.drawRoundRect(r, round - 1.6f, round - 1.6f, fill(color));
    }

    /** turn: degrees to the right of the arrow, 180 for one that points down at each lane; first: it stands at the left of the names. */
    private void sign(Canvas c, float h, int color, boolean bright, float turn, boolean first, int lanes, String[] names, String road, String far) {
        int ink = bright ? WHITE : 0xffc3cfd2;
        plate(c, 0, 0, W, h, 5, bright ? color : mix(color, 0xff10151a, .42f), ink);
        int n = Math.min(2, names.length), rows = n + (far == null ? 0 : 1);
        boolean down = turn == 180;
        float row = down && n > 0 ? 20 : rows > 2 ? 24 : 26, size = down && n > 1 ? 19 : 20.5f;
        float from = down ? 12 : first ? 43 : 13, to = down || first ? W - 11 : W - 43, high = down ? h - 28 : h, base = high / 2 - rows * row / 2 + row * .5f + size * .35f + (down ? 3 : 0);
        // The arrow is small and stands beside the first name; only where there is no name it has the sign for itself.
        if (down) for (int i = 0; i < lanes; i++) arrow(c, W * (i + .5f) / lanes, n > 0 ? h - 17 : h / 2, n > 0 ? 22 : 38, 180, ink);
        else if (rows == 0) arrow(c, W / 2, h / 2, h * .56f, turn, ink);
        else arrow(c, first ? 25 : W - 25, base - size * .35f + 1, 25, turn, ink);
        if (rows == 0) return;
        if (road != null && n > 0) {
            float w = Math.max(20, 11 + road.length() * 8);
            r.set(to - w, base - size * .35f - 10, to, base - size * .35f + 10);
            c.drawRoundRect(r, 10, 10, fill(ink));
            type(14, bright ? color : 0xff10151a, Paint.Align.CENTER);
            c.drawText(road, to - w / 2, base - size * .35f + 5, text);
        }
        for (int i = 0; i < rows; i++) {
            String s = i < n ? names[i] : far;
            type(i < n ? size : size - 2, ink, down && road == null ? Paint.Align.CENTER : Paint.Align.LEFT);
            float room = to - from - (i == 0 && road != null ? 32 : 0), wide = text.measureText(s);
            if (wide > room) text.setTextSize(size * Math.max(.72f, room / wide));
            c.drawText(fit(s, room), down && road == null ? W / 2 : from, base + i * row, text);
        }
    }

    /** One that is size long, pointing up and then turned to the right. */
    private void arrow(Canvas c, float x, float y, float size, float turn, int color) {
        c.save();
        c.translate(x, y);
        c.rotate(turn);
        float h = size / 2, w = size * .43f, s = size * .11f; // a broad head on a short stem
        path.reset();
        path.moveTo(0, -h);
        path.lineTo(w, -h + size * .60f);
        path.lineTo(s, -h + size * .52f);
        path.lineTo(s, h);
        path.lineTo(-s, h);
        path.lineTo(-s, -h + size * .52f);
        path.lineTo(-w, -h + size * .60f);
        path.close();
        c.drawPath(path, fill(color));
        c.restore();
    }

    // ---- what is always the same

    ByteBuffer fixed() { return points(fixedPicture()); }

    Bitmap fixedPicture() {
        Bitmap p = Bitmap.createBitmap(FIXED, FIXED, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(p);
        // Pass at this side.
        for (int i = 0; i < 2; i++) {
            float[] at = i == 0 ? TO_LEFT : TO_RIGHT;
            float x = (at[0] + at[2]) / 2, y = (at[1] + at[3]) / 2, half = (at[2] - at[0]) / 2;
            c.drawCircle(x, y, half, fill(WHITE));
            c.drawCircle(x, y, half - 5, fill(BLUE));
            arrow(c, x, y, half * 1.36f, i == 0 ? 225 : 135, WHITE);
        }
        stripes(c, CHEVRONS, 30);
        stripes(c, BARRIER, 44);
        // Where a toll road begins.
        c.save();
        c.translate(TOLL[0], TOLL[1]);
        boolean home = Country.now.home();
        plate(c, 0, 0, TOLL[2] - TOLL[0], TOLL[3] - TOLL[1], 9, home ? BLUE : Country.now.ahead, WHITE);
        float mid = (TOLL[2] - TOLL[0]) / 2;
        if (!home) motorway(c, mid, (TOLL[3] - TOLL[1]) / 2);
        if (home) type(33, WHITE, Paint.Align.CENTER);
        if (home) {
            c.drawText("JALAN TOL", mid, 45, text);
            type(18.5f, WHITE, Paint.Align.CENTER);
            c.drawText("HANYA UNTUK", mid, 76, text);
            c.drawText("KENDARAAN BERMOTOR", mid, 103, text);
            c.drawText("RODA EMPAT ATAU LEBIH", mid, 130, text);
        }
        c.restore();
        for (int i = 0; i < WARNS.length; i++) warn(c, WARNS[i], i + 1);
        for (int i = -1; i < 2; i += 2) {
            c.save();
            c.translate((CROSS[0] + CROSS[2]) / 2, (CROSS[1] + CROSS[3]) / 2);
            c.rotate(i * 33);
            r.set(-72, -13, 72, 13);
            c.drawRoundRect(r, 3, 3, fill(RED));
            c.drawRect(-67, -8, 67, 8, fill(WHITE));
            c.restore();
        }
        // This lane is open, with a card.
        r.set(LANE[0], LANE[1], LANE[2], LANE[3]);
        c.drawRoundRect(r, 8, 8, fill(BLACK));
        type(46, WHITE, Paint.Align.LEFT);
        c.drawText(Country.now.home() ? "GTO" : "ETC", LANE[0] + 10, 58, text);
        arrow(c, LANE[2] - 28, 41, 56, 180, 0xff2fd06a);
        return p;
    }

    /** Two halves of a road that run to the horizon under a bridge: the sign that all countries understand. */
    private void motorway(Canvas c, float x, float y) {
        path.reset();
        for (int i = -1; i < 2; i += 2) {
            path.moveTo(x + i * 5, y - 50);
            path.lineTo(x + i * 14, y - 50);
            path.lineTo(x + i * 46, y + 54);
            path.lineTo(x + i * 7, y + 54);
            path.close();
        }
        c.drawPath(path, fill(WHITE));
        c.drawRect(x - 62, y - 32, x + 62, y - 14, fill(Country.now.ahead));
        c.drawRect(x - 62, y - 29, x + 62, y - 18, fill(WHITE));
    }

    /** A square on its corner or a triangle, with black lines on it. */
    private void warn(Canvas c, float[] at, int what) {
        c.save();
        c.translate((at[0] + at[2]) / 2, (at[1] + at[3]) / 2);
        c.scale((at[2] - at[0]) / 124, (at[2] - at[0]) / 124);
        int shape = Country.now.warning(), ground = shape == Country.TRIANGLE ? WHITE : YELLOW;
        if (shape == Country.DIAMOND) {
            c.save();
            c.rotate(45);
            r.set(-43, -43, 43, 43);
            c.drawRoundRect(r, 7, 7, fill(YELLOW));
            r.set(-40, -40, 40, 40);
            c.drawRoundRect(r, 5, 5, fill(BLACK));
            r.set(-37, -37, 37, 37);
            c.drawRoundRect(r, 4, 4, fill(YELLOW));
            c.restore();
            c.scale(.82f, .82f); // within the black line, also at the corners
        } else {
            boolean black = shape == Country.BLACK_TRIANGLE;
            triangle(c, 1, black ? BLACK : RED);
            triangle(c, black ? .82f : .74f, ground);
            c.translate(0, 12); // what is drawn for the square has less room here
            c.scale(.68f, .68f);
        }
        if (what == Lay.Thing.JOINS) { // the same as joining, seen from the other road
            c.rotate(27);
            c.scale(-1, 1);
        }
        path.reset();
        if (what == Lay.Thing.TRAINS) { // a gate
            for (int i = -2; i < 3; i++) c.drawRect(i * 11 - 3, -19, i * 11 + 3, 22, fill(BLACK));
            for (int i = 0; i < 2; i++) c.drawRect(-30, -11 + i * 18, 30, -5 + i * 18, fill(BLACK));
        } else if (what == Lay.Thing.TRAIN) { // an engine
            c.drawRect(-26, -8, 14, 12, fill(BLACK));
            c.drawRect(6, -24, 27, 12, fill(BLACK));
            c.drawRect(-21, -22, -13, -6, fill(BLACK));
            c.drawRect(3, -28, 30, -23, fill(BLACK));
            for (int i = 0; i < 3; i++) c.drawCircle(-18 + i * 18, 16, 7, fill(BLACK));
            c.drawRect(11, -18, 22, -8, fill(ground));
        } else if (what == Lay.Thing.NARROW) {
            for (int i = -1; i < 2; i += 2) {
                path.moveTo(i * 13, 33);
                path.lineTo(i * 22, 33);
                path.lineTo(i * 22, 6);
                path.lineTo(i * 14, -9);
                path.lineTo(i * 14, -33);
                path.lineTo(i * 5, -33);
                path.lineTo(i * 5, -6);
                path.lineTo(i * 13, 9);
                path.close();
            }
        } else {
            boolean own = what == Lay.Thing.ADDED;
            if (own) c.translate(3, 0); // two lanes side by side, in the middle
            float foot = own ? 28 : 34;
            // One painted after the other: in one shape, what lies over each other would be left open.
            up(own ? 14 : 5, own ? 29 : 35);
            c.drawPath(path, fill(BLACK));
            path.reset();
            if (own) {
                up(-12, 6);
                c.drawPath(path, fill(BLACK));
                path.reset();
            }
            // From the left below into it.
            float to = own ? -12 : 5, y = own ? 2 : -8;
            path.moveTo(to - 4.5f, y);
            path.cubicTo(to - 4.5f, y + 14, to - 19, y + 16, to - 19, foot);
            path.lineTo(to - 9, foot);
            path.cubicTo(to - 9, y + 22, to + 4.5f, y + 18, to + 4.5f, y);
            path.close();
            if (own) for (int i = 0; i < 3; i++) c.drawRect(-.5f, -34 + i * 13, 2.5f, -26 + i * 13, fill(BLACK));
        }
        c.drawPath(path, fill(BLACK));
        c.restore();
    }

    /** With a rounded corner above; part: how much of it, around its middle. */
    private void triangle(Canvas c, float part, int color) {
        float middle = 12;
        path.reset();
        path.moveTo(0, middle - 66 * part);
        path.lineTo(57 * part, middle + 33 * part);
        path.lineTo(-57 * part, middle + 33 * part);
        path.close();
        Paint p = fill(color);
        p.setStyle(Paint.Style.FILL_AND_STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(8 * part);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        path.reset();
    }

    /** An arrow that points up, from there. */
    private void up(float x, float from) {
        path.moveTo(x - 4.5f, from);
        path.lineTo(x - 4.5f, -19);
        path.lineTo(x - 11, -17);
        path.lineTo(x, -37);
        path.lineTo(x + 11, -17);
        path.lineTo(x + 4.5f, -19);
        path.lineTo(x + 4.5f, from);
        path.close();
    }

    /** Yellow and black, up to the middle and down again. */
    private void stripes(Canvas c, float[] at, float each) {
        c.save();
        c.clipRect(at[0], at[1], at[2], at[3]);
        c.drawRect(at[0], at[1], at[2], at[3], fill(YELLOW));
        float mid = (at[0] + at[2]) / 2, half = mid - at[0], rise = half * .85f;
        for (float y = at[1] - each * .5f; y < at[3] + rise; y += 2 * each) {
            path.reset();
            path.moveTo(mid, y - rise);
            path.lineTo(at[2], y);
            path.lineTo(at[2], y + each);
            path.lineTo(mid, y - rise + each);
            path.lineTo(at[0], y + each);
            path.lineTo(at[0], y);
            path.close();
            c.drawPath(path, fill(BLACK));
        }
        c.restore();
    }

    ByteBuffer gate(String name) { return points(gatePicture(name)); }

    Bitmap gatePicture(String name) {
        Bitmap p = Bitmap.createBitmap(GATE_WIDE, GATE_HIGH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(p);
        String s = ((Country.now.home() ? "GERBANG TOL " : "") + name).trim().toUpperCase(java.util.Locale.ROOT);
        float size = 38;
        type(size, WHITE, Paint.Align.CENTER);
        float wide = text.measureText(s);
        if (wide > GATE_WIDE - 12) text.setTextSize(size *= Math.max(.6f, (GATE_WIDE - 12) / wide));
        c.drawText(fit(s, GATE_WIDE - 8), GATE_WIDE / 2f, GATE_HIGH / 2f + size * .36f, text);
        return p;
    }

    ByteBuffer post(int km, String way) { return points(postPicture(km, way)); }

    Bitmap postPicture(int km, String way) {
        Bitmap p = Bitmap.createBitmap(POST_WIDE, POST_HIGH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(p);
        int kind = Country.now.post();
        String number = String.valueOf(km);
        float size = km > 99 ? 60 : 74;
        if (kind == Country.HOME_POST) {
            board(c, 2, POST_HIGH - 2, INK, WHITE);
            c.save();
            c.clipRect(0, 138, POST_WIDE, POST_HIGH);
            c.drawRoundRect(r, 9, 9, fill(GREEN));
            c.restore();
            word(c, "KM", 33, INK, 43);
            word(c, number, size, INK, km > 99 ? 109 : 114);
            word(c, way, 40, WHITE, 176);
        } else if (kind == Country.WIDE_POST) { // wide and low, with the number alone
            board(c, 30, 130, WHITE, GREEN);
            word(c, number, size, WHITE, 80 + size * .36f);
        } else if (kind == Country.BRITISH_POST) { // which carriageway, and how far, without a unit
            board(c, 2, 170, WHITE, BLUE);
            word(c, way, 52, AMBER, 66);
            word(c, number, size * .9f, AMBER, 142);
        } else if (kind == Country.INDIAN_POST) {
            r.set(2, 2, POST_WIDE - 2, POST_HIGH - 2);
            c.drawRoundRect(r, 56, 56, fill(INK));
            r.set(6, 6, POST_WIDE - 6, POST_HIGH - 6);
            c.drawRoundRect(r, 52, 52, fill(WHITE));
            c.save();
            c.clipRect(0, 0, POST_WIDE, 78);
            c.drawRoundRect(r, 52, 52, fill(YELLOW));
            c.restore();
            word(c, "km", 33, INK, 54);
            word(c, number, size, INK, 148);
        } else {
            boolean white = kind == Country.WHITE_POST;
            int ink = white ? INK : WHITE;
            board(c, 2, 160, ink, white ? WHITE : kind == Country.BLUE_POST ? BLUE : GREEN);
            word(c, kind == Country.MILE_POST ? "MILE" : "km", 33, ink, 45);
            word(c, number, size, ink, km > 99 ? 118 : 123);
        }
        return p;
    }

    /** A plate across the whole picture, from top to bottom, with its rim; r is then what lies inside the rim. */
    private void board(Canvas c, float top, float bottom, int rim, int color) {
        r.set(2, top, POST_WIDE - 2, bottom);
        c.drawRoundRect(r, 12, 12, fill(rim));
        r.set(6, top + 4, POST_WIDE - 6, bottom - 4);
        c.drawRoundRect(r, 9, 9, fill(color));
    }

    /** One line in the middle of a post. */
    private void word(Canvas c, String s, float size, int color, float base) {
        type(size, color, Paint.Align.CENTER);
        c.drawText(s, POST_WIDE / 2f, base, text);
    }

    // ----

    /** The colours from the upper left corner on, already darkened by how much is seen of them. */
    private static ByteBuffer points(Bitmap p) {
        int w = p.getWidth(), h = p.getHeight();
        int[] ink = new int[w * h];
        p.getPixels(ink, 0, w, 0, 0, w, h);
        byte[] to = new byte[ink.length * 4];
        for (int i = 0, k = 0; i < ink.length; i++) {
            int v = ink[i], a = v >>> 24;
            to[k++] = (byte) ((v >> 16 & 255) * a / 255);
            to[k++] = (byte) ((v >> 8 & 255) * a / 255);
            to[k++] = (byte) ((v & 255) * a / 255);
            to[k++] = (byte) a;
        }
        ByteBuffer b = ByteBuffer.allocateDirect(to.length);
        b.put(to).rewind();
        return b;
    }

    private static int mix(int a, int b, float t) {
        int c = 0xff;
        for (int s = 16; s >= 0; s -= 8) c = c << 8 | Math.round(Mat.lerp(a >> s & 255, b >> s & 255, t));
        return c;
    }

    private Paint fill(int color) {
        fill.setColor(color);
        return fill;
    }

    private void type(float size, int color, Paint.Align align) {
        text.setTypeface(Theme.medium);
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
    }

    private String fit(String s, float w) {
        if (text.measureText(s) <= w) return s;
        int n = s.length();
        while (n > 1 && text.measureText(s.substring(0, n) + "…") > w) n--;
        return s.substring(0, n).trim() + "…";
    }
}
