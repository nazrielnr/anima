package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Draws the navigation: the search field with its shortcuts, the list of places, the route on offer, the
 * guidance and the trip. Coordinates start below the car's top bar, as in HudPainter. The first and the
 * last also have a place on the first layout, where the car fills the screen (home).
 */
final class NavPainter {
    static final int NOTHING = 0, FIELD = 1, CLOSE = 2, START = 3, TOLL = 4, OTHER_APP = 5, MUTE = 6, STOP = 7, CARD = 8, TURNS = 9, WHOLE = 10, PICTURE = 11,
            RESULT = 20, TILE = 40;
    /** ROW is just low enough for five places above the row of cards. */
    static final float LEFT = 16, TOP = 4, WIDE = 448, FIELD_HEIGHT = 68, ROW = 72;
    static final int ROWS = 5;
    /** The lower end of the cards on the first layout, and on the map; NavView moves the second one down where it draws all of them smaller. */
    static float foot = 708, bottom = foot;
    /** Between the field and the shortcuts, and these: three beside one another, the last opens Google Maps. */
    private static final int COLUMNS = 3;
    /** The last tile, behind those of the user's choice. */
    static int google() { return TILE + Shortcut.shown().size(); }
    private static float tiles() { return Switch.on(Switch.TILES) ? (Shortcut.shown().size() + COLUMNS) / COLUMNS * TILE_HEIGHT + 4 : 0; }
    private static float quick() { return FIELD_HEIGHT + (Switch.on(Switch.TILES) ? APART + tiles() : 0); }
    private static final float APART = 8, TILE_WIDTH = WIDE / COLUMNS, TILE_HEIGHT = 62;
    /** The turn: where its arrow has its middle and its text begins. */
    private static final float OFFER = 268, TRIP = 102, TURN = 112, STEP = 58, FOLLOW = 62, BETWEEN = 8, ARROW = 54, SAYS = 106, SIDE = 22;
    private static final float END = 126, MUTE_WIDE = 62;

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Icons icons;
    private final JunctionPainter junction;
    /** Metres to the turn at this moment, between two positions; NavView moves it. */
    float far;
    /** The map behind the cards, or null, and how large they are drawn. */
    Glass glass;
    float scale = 1;
    /** How far they have slid out at the left together with the map. */
    float pushed;

    NavPainter(Icons icons) {
        this.icons = icons;
        junction = new JunctionPainter(icons);
    }

    /** Whether the list has something to say instead of places. */
    private static boolean note(NavState s) { return s.found.isEmpty() && (s.busy || s.trouble != null || s.query.trim().length() > 2); }

    /** Whether there is a choice between toll and other roads. */
    private static boolean tolls(NavState s) { return s.hasToll || s.noToll; }

    /** How many further turns the open card shows. */
    private static int steps(NavState s, boolean home, boolean open) { return open && !home && s.trouble == null && !s.arrived ? s.next : 0; }

    /** How high the picture of the turn is, 0 without one. */
    static float picture(NavState s, boolean home, boolean open) {
        return s.junction == null || home || s.trouble != null || s.arrived || steps(s, false, open) > 0 ? 0 : JunctionPainter.height(s.at);
    }

    /** The card with the next turn. */
    private static float turnHeight(NavState s, boolean home, boolean open) {
        float list = steps(s, home, open), picture = picture(s, home, open);
        return TURN + (list > 0 ? list * STEP + 8 : (picture > 0 ? picture + BETWEEN : 0) + (fits(s, picture) ? FOLLOW : 0));
    }

    /** On the home screen it stands on the card with the trip. */
    private static float turnTop(NavState s, boolean home, boolean open) { return home ? foot - TRIP - CardPainter.GAP - turnHeight(s, true, open) : TOP; }

    private static float quickTop(boolean home) { return home ? foot - quick() : TOP; }

    /** What a touch at x, y means. open: the list of turns is open. */
    static int at(NavState s, boolean home, boolean open, float x, float y) {
        x -= LEFT;
        if (x < 0 || x > WIDE) return NOTHING;
        if (s.mode == NavState.IDLE) {
            float in = y - quickTop(home);
            if (in < 0 || in > quick()) return NOTHING;
            if (in <= FIELD_HEIGHT) return FIELD;
            in -= FIELD_HEIGHT + APART + 2;
            int i = Math.min(COLUMNS - 1, (int) (x / TILE_WIDTH)) + COLUMNS * (int) (in / TILE_HEIGHT);
            return in >= 0 && i <= Shortcut.shown().size() ? TILE + i : CARD;
        }
        if (s.mode == NavState.SEARCH) {
            float in = y - TOP;
            if (home || in < 0) return NOTHING;
            if (in <= FIELD_HEIGHT) return x < 76 ? CLOSE : CARD;
            int row = (int) ((in - FIELD_HEIGHT) / ROW);
            if (row < Math.min(ROWS, s.found.size())) return RESULT + row;
            return row == 0 && note(s) ? CARD : NOTHING;
        }
        if (s.mode == NavState.PREVIEW) {
            float in = y - (bottom - OFFER);
            if (home || in < 0 || y > bottom) return NOTHING;
            if (in < 76 && x > WIDE - 80) return CLOSE;
            if (in < OFFER - 88 || !s.hasRoute) return CARD;
            return x < (tolls(s) ? 178 : 310) ? START : x < 310 ? TOLL : OTHER_APP;
        }
        float in = y - turnTop(s, home, open);
        if (in >= 0 && in <= turnHeight(s, home, open)) return home ? CARD : in > TURN && in < TURN + picture(s, home, open) ? PICTURE : TURNS;
        in = y - ((home ? foot : bottom) - TRIP);
        if (in < 0 || in > TRIP) return NOTHING;
        return x > WIDE - END - 16 ? STOP : x > WIDE - END - 16 - MUTE_WIDE ? MUTE : WHOLE;
    }

    /** How many cards there are: the field (0) and the shortcuts (1), on the way the trip (0) and the next turn (1), otherwise one. */
    static int count(NavState s) { return s.mode == NavState.SEARCH || s.mode == NavState.PREVIEW ? 1 : 2; }

    /** The i-th card's place. Search and offer need the map; they grow out of where the first layout has its card. */
    static void plate(NavState s, int i, boolean home, boolean open, RectF out) {
        float top, h;
        if (s.mode == NavState.IDLE || home && count(s) == 1) {
            top = quickTop(home) + (i == 0 ? 0 : FIELD_HEIGHT + APART);
            h = i == 0 ? FIELD_HEIGHT : tiles();
        } else if (count(s) == 2) {
            top = i == 0 ? (home ? foot : bottom) - TRIP : turnTop(s, home, open);
            h = i == 0 ? TRIP : turnHeight(s, home, open);
        } else {
            if (s.mode == NavState.PREVIEW) {
                h = OFFER;
                top = bottom - OFFER;
            } else {
                int rows = Math.min(ROWS, s.found.size());
                h = FIELD_HEIGHT + (rows > 0 ? rows * ROW + 8 : note(s) ? 72 : 0);
                top = TOP;
            }
        }
        out.set(LEFT, top, LEFT + WIDE, top + h);
    }

    /** Changes whenever the cards say something of another kind, not when only a number moves on. */
    static int shape(NavState s, boolean open) {
        int k = s.mode * 31 + (s.kind == null ? 0 : s.kind.ordinal() + 1);
        k = k * 8 + (s.mode == NavState.SEARCH ? Math.min(ROWS, s.found.size()) : 0);
        k = k * 8 + (s.mode == NavState.SEARCH && note(s) ? s.busy ? 1 : 2 : s.mode == NavState.PREVIEW && s.hasRoute ? 3 : 0);
        if (count(s) == 2) k = k * 8 + (s.arrived ? 1 : s.trouble != null ? 2 : steps(s, false, open) > 0 ? 3 : picture(s, false, open) > 0 ? fits(s, picture(s, false, open)) ? 7 : 6 : follows(s) ? 4 : 5);
        if (picture(s, false, open) > 0) k = k * 31 + s.at.index;
        return k;
    }

    private static boolean follows(NavState s) { return s.trouble == null && !s.arrived && s.then >= 0; }

    /** The turn after the next; the picture of the next takes its place, unless the map is so wide that both leave enough of it. */
    private static boolean fits(NavState s, float picture) { return follows(s) && (picture <= 0 || JunctionPainter.large > .8f && TURN + picture + BETWEEN + FOLLOW <= bottom - TRIP - CardPainter.GAP - TOP); }

    /** All cards at rest. */
    void draw(Canvas c, NavState s, Theme t, boolean home, boolean open, int pressed) {
        if (home && (s.mode == NavState.SEARCH || s.mode == NavState.PREVIEW)) return;
        for (int i = 0; i < count(s); i++) {
            plate(s, i, home, open, r);
            float top = r.top;
            plate(c, r, t, 1);
            c.save();
            c.translate(LEFT, top);
            content(c, s, t, i, home, open, pressed);
            c.restore();
        }
    }

    /** What the i-th card says; its upper left corner is at 0, 0. */
    void content(Canvas c, NavState s, Theme t, int i, boolean home, boolean open, int pressed) {
        switch (s.mode) {
            case NavState.IDLE:
                if (i == 0) field(c, t, pressed);
                else if (Switch.on(Switch.TILES)) shortcuts(c, s, t, pressed);
                break;
            case NavState.SEARCH: search(c, s, t, pressed); break;
            case NavState.PREVIEW: offer(c, s, t, pressed); break;
            default:
                if (i == 1) guide(c, s, t, 0, steps(s, home, open), picture(s, home, open));
                else trip(c, s, t, pressed);
        }
    }

    private void field(Canvas c, Theme t, int pressed) {
        if (pressed == FIELD) press(c, 5, 5, WIDE - 5, FIELD_HEIGHT - 5, t);
        icons.draw(c, Icons.SEARCH, 34, FIELD_HEIGHT / 2, 30, t.ink);
        type(24, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(Lang.t("Mau ke mana?"), 64, FIELD_HEIGHT / 2 + 8.5f, text);
    }

    private void shortcuts(Canvas c, NavState s, Theme t, int pressed) {
        java.util.List<Shortcut> all = Shortcut.shown();
        for (int i = 0; i <= all.size(); i++) {
            float x = i % COLUMNS * TILE_WIDTH, y = 2 + i / COLUMNS * TILE_HEIGHT;
            Shortcut k = i < all.size() ? all.get(i) : null;
            if (pressed == TILE + i) press(c, x + 4, y + 3, x + TILE_WIDTH - 4, y + TILE_HEIGHT - 3, t);
            int ink = k != null && k.own() && !s.own[k.ordinal()] ? t.second : t.ink;
            icons.draw(c, k != null ? k.icon : Icons.MAPS, x + 33, y + TILE_HEIGHT / 2, 28, ink);
            type(20, Theme.medium, ink, Paint.Align.LEFT);
            c.drawText(k != null ? Lang.t(k.label()) : "Google", x + 56, y + TILE_HEIGHT / 2 + 7, text);
        }
    }

    private void search(Canvas c, NavState s, Theme t, int pressed) {
        int rows = Math.min(ROWS, s.found.size());
        boolean note = note(s);
        icons.draw(c, Icons.BACK, 34, FIELD_HEIGHT / 2, 30, pressed == CLOSE ? t.faint : t.ink);
        if (s.nearby()) { // otherwise the text field is here
            icons.draw(c, s.kind.icon, 84, FIELD_HEIGHT / 2, 28, t.ink);
            type(24, Theme.medium, t.ink, Paint.Align.LEFT);
            c.drawText(Lang.f("%s terdekat", Lang.t(s.kind.label())), 112, FIELD_HEIGHT / 2 + 8.5f, text);
        }
        if (rows > 0 || note) {
            fill.setColor(t.line);
            c.drawRect(20, FIELD_HEIGHT - 1, WIDE - 20, FIELD_HEIGHT, fill);
        }
        if (note) {
            type(20, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(s.trouble != null ? s.trouble : Lang.t(s.busy ? "Mencari…" : "Tidak ditemukan. Coba nama lain."), 24, FIELD_HEIGHT + 44, text);
        }
        for (int i = 0; i < rows; i++) {
            NavState.Place p = s.found.get(i);
            float y = FIELD_HEIGHT + 4 + i * ROW;
            if (pressed == RESULT + i) press(c, 8, y + 2, WIDE - 8, y + ROW - 2, t);
            if (s.nearby()) { // the number is on the map, too
                fill.setColor(t.blue);
                c.drawCircle(38, y + ROW / 2, 15, fill);
                type(17, Theme.medium, 0xffffffff, Paint.Align.CENTER);
                c.drawText(String.valueOf(i + 1), 36, y + ROW / 2 + 6, text);
            } else icons.draw(c, p.known ? Icons.CLOCK : p.away == 0 && s.setting() ? Icons.LOCATE : Icons.MAPS, 36, y + ROW / 2, 28, t.second);
            float end = WIDE - 20;
            if (p.away > 0) {
                type(18, Theme.regular, t.second, Paint.Align.RIGHT);
                String away = Units.metres(p.away);
                c.drawText(away, end, y + ROW / 2 + 6, text);
                end -= text.measureText(away) + 18;
            }
            boolean two = p.detail != null && !p.detail.isEmpty();
            type(22, Theme.medium, t.ink, Paint.Align.LEFT);
            c.drawText(fit(p.name, end - 72), 72, y + (two ? 31 : 44), text);
            if (!two) continue;
            type(18, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(fit(p.detail, end - 72), 72, y + 56, text);
        }
    }

    private void offer(Canvas c, NavState s, Theme t, int pressed) {
        float top = 0;
        type(25, Theme.medium, t.ink, Paint.Align.LEFT);
        c.drawText(fit(s.goal.name, WIDE - 110), 24, top + 44, text);
        if (s.goal.detail != null) {
            type(18, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(fit(s.goal.detail, WIDE - 110), 24, top + 70, text);
        }
        icons.draw(c, Icons.CLOSE, WIDE - 40, top + 40, 28, pressed == CLOSE ? t.faint : t.second);
        if (!s.hasRoute) {
            type(22, Theme.regular, s.trouble != null ? t.amber : t.second, Paint.Align.LEFT);
            c.drawText(s.trouble != null ? s.trouble : Lang.t("Mencari jalan terbaik…"), 24, top + 138, text);
            return;
        }
        type(42, Theme.medium, t.ink, Paint.Align.LEFT);
        text.setLetterSpacing(-.02f);
        c.drawText(Words.seconds(s.seconds), 24, top + 128, text);
        text.setLetterSpacing(0);
        type(19, Theme.regular, t.second, Paint.Align.LEFT);
        String when = Units.metres(s.metres) + ", " + Lang.f("tiba %s", s.arrival) + (s.hasToll ? ", " + Lang.t("lewat tol") : "");
        c.drawText(when, 24, top + 160, text);
        float y = top + OFFER - 74;
        button(c, 16, y, tolls(s) ? 170 : 302, Lang.t("Mulai"), 0xffffffff, pressed == START ? Theme.alpha(t.blue, .8f) : t.blue);
        if (tolls(s)) button(c, 182, y, 302, Lang.t(s.noToll ? "Lewat tol" : "Tanpa tol"), t.ink, pressed == TOLL ? t.faint : t.line);
        button(c, 314, y, WIDE - 16, "Google", t.ink, pressed == OTHER_APP ? t.faint : t.line);
    }

    /** The next turn; under it the one that follows at once, or the list of further turns. */
    private void guide(Canvas c, NavState s, Theme t, float top, int steps, float picture) {
        float room = WIDE - SAYS - SIDE;
        if (s.trouble != null || s.arrived) {
            icons.draw(c, s.arrived ? Icons.MAPS : Icons.LOCATE, ARROW, top + TURN / 2, 50, t.blue);
            type(27, Theme.medium, t.ink, Paint.Align.LEFT);
            c.drawText(fit(s.arrived ? Lang.t("Sampai di tujuan") : s.trouble, room), SAYS, top + 51, text);
            type(21, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(fit(s.goal.name, room), SAYS, top + 82, text);
            return;
        }
        icons.way(c, s.turn, s.exit, ARROW, top + TURN / 2, 66, t.ink, t.faint);
        type(42, Theme.medium, t.ink, Paint.Align.LEFT);
        text.setLetterSpacing(-.02f);
        c.drawText(Units.metres(s.toTurn), SAYS, top + 54, text);
        text.setLetterSpacing(0);
        type(22, Theme.regular, t.ink, Paint.Align.LEFT);
        c.drawText(fit(s.instruction + (s.road.isEmpty() ? "" : ", " + s.road), room), SAYS, top + 86, text);
        if (picture > 0) {
            c.save();
            c.translate((WIDE - JunctionPainter.WIDE) / 2, top + TURN);
            junction.draw(c, s.junction, s.at, far, t);
            c.restore();
            top += picture + BETWEEN;
        }
        boolean then = steps == 0 && fits(s, picture);
        if (picture <= 0 && (then || steps > 0)) {
            fill.setColor(t.line);
            c.drawRect(SIDE, top + TURN - 1, WIDE - SIDE, top + TURN, fill);
        }
        if (then) {
            float mid = top + TURN + FOLLOW / 2 - 1, end = WIDE - SIDE;
            icons.way(c, s.then, s.thenExit, SIDE + 15, mid, 36, t.second, t.faint);
            if (s.then != Route.ARRIVE || s.thenMetres >= 20) {
                type(21, Theme.medium, t.second, Paint.Align.RIGHT);
                String far = Units.metres(s.thenMetres);
                c.drawText(far, end, mid + 7.5f, text);
                end -= text.measureText(far) + 16;
            }
            type(21, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(fit(Lang.f("Lalu %s", s.thenText + (s.thenRoad.isEmpty() ? "" : ", " + s.thenRoad)), end - 66), 66, mid + 7.5f, text);
        }
        for (int i = 0; i < steps; i++) {
            float mid = top + TURN + 4 + i * STEP + STEP / 2;
            icons.way(c, s.nextTurn[i], s.nextExit[i], SIDE + 15, mid, 36, t.ink, t.faint);
            type(20, Theme.regular, t.second, Paint.Align.RIGHT);
            String far = Units.metres(s.nextMetres[i]);
            c.drawText(far, WIDE - SIDE, mid + 7, text);
            room = WIDE - SIDE - text.measureText(far) - 16 - 66;
            type(21, Theme.regular, t.ink, Paint.Align.LEFT);
            c.drawText(fit(s.nextText[i], room), 66, mid + 7, text);
        }
    }

    /** Time and distance left and the arrival; a touch there shows the whole route. Beside it the voice, and the end of it. */
    private void trip(Canvas c, NavState s, Theme t, int pressed) {
        float end = WIDE - 16 - END, room = end - MUTE_WIDE - SIDE;
        if (pressed == WHOLE) press(c, 6, 6, end - MUTE_WIDE, TRIP - 6, t);
        if (pressed == MUTE) press(c, end - MUTE_WIDE + 3, 19, end - 5, TRIP - 19, t);
        type(29, Theme.medium, t.ink, Paint.Align.LEFT);
        c.drawText(fit(Words.seconds(s.seconds), room), SIDE, 47, text);
        type(20, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(fit(Units.metres(s.metres) + (s.arrival.isEmpty() ? "" : ", " + Lang.f("tiba %s", s.arrival)), room), SIDE, 75, text);
        icons.draw(c, s.muted ? Icons.QUIET : Icons.SOUND, end - MUTE_WIDE / 2, TRIP / 2, 31, t.ink);
        r.set(end, 19, end + END, TRIP - 19);
        fill.setColor(pressed == STOP ? t.faint : t.line);
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
        type(22, Theme.medium, t.ink, Paint.Align.CENTER);
        c.drawText(Lang.t("Akhiri"), end + END / 2, TRIP / 2 + 8, text);
    }

    private void button(Canvas c, float l, float y, float right, String label, int ink, int color) {
        r.set(l, y, right, y + 58);
        fill.setColor(color);
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
        type(21, Theme.medium, ink, Paint.Align.CENTER);
        c.drawText(label, (l + right) / 2, y + 37, text);
    }

    void plate(Canvas c, RectF at, Theme t, float alpha) {
        if (glass != null) glass.plate(c, at, t, alpha, pushed, 0, scale, 1);
        else {
            fill.setColor(Theme.alpha(t.card, alpha));
            c.drawRoundRect(at, Theme.ROUND, Theme.ROUND, fill);
        }
        Glass.rim(c, at, t, alpha);
    }

    private void press(Canvas c, float l, float top, float right, float bottom, Theme t) {
        r.set(l, top, right, bottom);
        fill.setColor(t.line);
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
    }

    private String fit(String s, float w) {
        if (text.measureText(s) <= w) return s;
        int n = s.length();
        while (n > 1 && text.measureText(s.substring(0, n) + "…") > w) n--;
        return s.substring(0, n) + "…";
    }

    private void type(float size, android.graphics.Typeface face, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(face);
        text.setColor(color);
        text.setTextAlign(align);
    }
}
