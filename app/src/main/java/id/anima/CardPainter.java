package id.anima;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;


/**
 * Plain cards of one height, which ones is the user's choice (see Deck). Beside the map they are pages in the car's panel, so
 * the driver sees one and swipes to the others; where the car or the map has the whole screen, the first one, usually the
 * music, and some of the others lie side by side. On the way from one shape to the other their content goes out of focus.
 */
final class CardPainter {
    /** The first card is as wide as there is room, the others are SMALL. */
    static final int FIRST = 0;
    static final float HEIGHT = CardArt.HEIGHT, MARGIN = 16, GAP = 12, SMALL = 376, EACH = SMALL + GAP;
    /** What lies below the cards. */
    static final float UNDER = 20;
    /** Where the cards begin, from the upper edge of the car's part, and how many of them stand beside the music; see layout. */
    static float top = 568;
    private static int slots = 1;
    /** What a touch on the music card means; SOURCE + n is the n-th source tile. */
    static final int NOTHING = 0, OPEN = 1, PREVIOUS = 2, TOGGLE = 3, NEXT = 4, SOURCE = 10;

    private static final int ROUND = Theme.ROUND;
    private static final float TEXT = HEIGHT + 20, KEYS = 101, LINE = 4;
    /** How far down the cards go when they are put away, and where the dots below them lie. */
    static final float AWAY = 176;
    static float dots() { return top + HEIGHT + 10; }
    /** Over this height above the screen's lower end the cards melt away when they go down. */
    private static final float SINK = 100;
    private float melts;

    /** The cards stand at the lower end of the screen, whatever its size. Before each picture and each touch. */
    static void layout(CarScene.Frame f) {
        top = f.height - f.inset - UNDER - HEIGHT;
        slots = f.slots();
    }

    /** The largest number that Stage.side can have: then the last card is seen. */
    static int lastSide() { return Math.max(0, Deck.size() - 1 - slots); }

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG),
            line = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF(), box = new RectF();
    private final Rect src = new Rect();
    private final Path path = new Path();
    private final Icons icons;

    private Bitmap cover;
    private Shader coverSquare;
    /** The cover's colours behind the music card, and those of the song before. */
    private Shader colours, coloursBefore;
    private final Matrix stretch = new Matrix();
    private boolean night;
    /** The map behind the cards, or null, and how far they lie on it. */
    Glass glass;
    float onMap;
    private final Paint melt = new Paint();

    private static final long TIME = 420;
    /** The content while the cards change their shape, and for which end of the way it was taken: 0 pages, 1 row. */
    private Blur[] picture = {};
    final CardFace face;
    private int pictureOf = -1;
    /** The music card's last content, and the one that it replaces. */
    private Blur song = new Blur(), songBefore = new Blur();
    private String shown;
    private boolean songDirty = true;
    private long songAt = Long.MIN_VALUE / 2;

    CardPainter(Icons icons) {
        this.icons = icons;
        face = new CardFace(icons);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        melt.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    /** Where the place beside the music card begins, in the showroom, and how wide it is. */
    static float slot(int rowLeft) { return rowLeft + MARGIN - slots * EACH; }
    private static float slotWide() { return slots * EACH - GAP; }

    /** Card i's place. row is Stage.row, page the eased page number, side the eased number of the card beside the music; pages: where the car's panel begins, rowLeft: the music card's place in the row. */
    static void place(int i, float row, float page, float side, int pages, int rowLeft, int width, RectF out) {
        float wide = width - pages - 2 * MARGIN;
        float inRow = i == FIRST ? rowLeft + MARGIN : slot(rowLeft) + (i - 1 - side) * (SMALL + GAP), rowWidth = i == FIRST ? width - rowLeft - 2 * MARGIN : SMALL;
        float pageLeft = pages + MARGIN + (i - page) * (wide + MARGIN);
        float k = Mat.smooth(row);
        float l = Mat.lerp(pageLeft, inRow, k);
        out.set(l, top, l + Mat.lerp(wide, rowWidth, k), top + HEIGHT);
    }

    /** How far they are out of the way of something else, 0 to 1: they go down a little and are gone before they come to the dock. */
    float aside;

    /** Draws the cards; true as long as they have to be drawn again. tuck: how far the user has put the cards away. now: milliseconds. */
    boolean draw(Canvas c, CarState s, Theme t, float row, float page, float side, float tuck, int pages, int rowLeft, int width, long now) {
        float way = Mat.smooth(row), blur = Math.min(1, 1.5f * (float) Math.sin(Math.PI * way));
        int end = way < .5f ? 0 : 1;
        boolean take = way > 0 && way < 1 && pictureOf != end;
        pictureOf = way > 0 && way < 1 ? end : -1;
        String song = silent(s) ? "" : s.title;
        if (!song.equals(shown)) {
            if (shown != null && !this.song.empty()) {
                Blur x = songBefore;
                songBefore = this.song;
                this.song = x;
                songAt = now;
                coloursBefore = colours;
            }
            shown = song;
            songDirty = true;
        }
        float p = Mat.clamp((now - songAt) / (float) TIME, 0, 1), floor = top + HEIGHT + UNDER;
        if (melts != floor) {
            melts = floor;
            melt.setShader(Edges.fade(0, floor, floor - SINK));
        }
        side = Mat.clamp(side, 0, lastSide() + .3f);
        int count = Deck.size(), music = Deck.index(Deck.MUSIC);
        if (picture.length != count) {
            picture = new Blur[count];
            for (int i = 0; i < count; i++) picture[i] = new Blur();
            songDirty = true;
        }
        float there = 1 - Mat.clamp(aside * 1.8f, 0, 1), down = 36 * aside;
        if (there == 0) return p < 1;
        c.save();
        // As pages the cards slide inside the panel only and never over the map.
        c.clipRect(Mat.lerp(pages, 0, Mat.clamp(row * 4, 0, 1)), top - 4, width, top + HEIGHT + 4 + AWAY * tuck + down);
        for (int i = count - 1; i >= 0; i--) {
            place(i, row, page, side, pages, rowLeft, width, box);
            float beyond = Math.max(side - (i - 1), i - 1 - side - (slots - 1)), shown = i == FIRST ? 1 : Mat.clamp(1.25f - Math.max(0, beyond) * 1.25f, 0, 1);
            float a = Mat.lerp(Mat.clamp(1.25f - Math.abs(i - page) * 1.25f, 0, 1), shown, Mat.clamp(row * 2 - 1, 0, 1));
            a *= there;
            box.offset(0, AWAY * tuck + down);
            if (a <= .01f || tuck >= 1 || box.right < 0 || box.left > width) continue;
            float w = box.right - box.left;
            boolean melts = tuck > 0;
            int whole = melts ? c.saveLayerAlpha(box.left, box.top, box.right, box.bottom, Math.round(a * 255)) : c.save();
            if (melts) a = 1;
            // Side by side the cards slide only within the place beside the music.
            if (i != FIRST && row == 1) c.clipRect(slot(rowLeft), top, slot(rowLeft) + slotWide(), top + HEIGHT + down);
            float real = Flip.left(box.left, box.right);
            boolean turned = Flip.on;
            Flip.back(c, box.left, box.right); // each card reads as it always does; undone with all else below
            Flip.on = false;
            c.translate(box.left, box.top);
            if (take && i != music) {
                place(i, end, page, side, pages, rowLeft, width, r);
                float wide = r.right - r.left;
                content(picture[i].take(wide, HEIGHT), i, s, t, wide);
            }
            if (i == music && (cover != s.art || night != t.night)) {
                cover = s.art;
                night = t.night;
                colours = cover == null ? null : new BitmapShader(Glass.cover(cover, night), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                coverSquare = cover == null ? null : new BitmapShader(CardArt.square(cover), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                songDirty = true;
            }
            r.set(0, 0, w, HEIGHT);
            if (glass != null) glass.plate(c, r, t, a, real, box.top, 1, onMap);
            else {
                fill.setColor(Theme.alpha(t.card, a));
                c.drawRoundRect(r, ROUND, ROUND, fill);
            }
            if (i == music && p < 1) colours(c, w, a * (1 - Mat.smooth(p)), coloursBefore);
            if (i == music && !silent(s)) colours(c, w, a * Mat.smooth(p), colours);
            float b = i == music ? 0 : blur, seen = a; // the music card keeps its shape
            if (i == music && p < 1) {
                float gone = 1 - Mat.smooth(Mat.clamp(p / .6f, 0, 1));
                songBefore.draw(c, w, HEIGHT, Mat.clamp(p / .35f, 0, 1), a * gone);
                seen = a * Mat.smooth(Mat.clamp((p - .2f) / .5f, 0, 1));
                b = Math.max(b, 1 - Mat.smooth(Mat.clamp((p - .3f) / .7f, 0, 1)));
            }
            if (i == music && songDirty) {
                songDirty = false;
                content(this.song.take(w, HEIGHT), i, s, t, w);
            }
            Blur soft = i == music ? this.song : picture[i];
            if (b > 0) soft.draw(c, w, HEIGHT, Mat.clamp(b * 2 - 1, 0, 1), seen * Mat.clamp(b * 2, 0, 1));
            float sharp = seen * Mat.clamp(2 - 2 * b, 0, 1);
            if (sharp > .004f) {
                int save = sharp < 1 ? c.saveLayerAlpha(0, 0, w, HEIGHT, Math.round(sharp * 255)) : c.save();
                content(c, i, s, t, w);
                c.restoreToCount(save);
            }
            r.set(0, 0, w, HEIGHT);
            Glass.rim(c, r, t, a); // over the cover too
            if (melts) {
                float later = 84 * (1 - Mat.clamp(tuck * 4, 0, 1)); // a card at rest is whole
                c.translate(-box.left, later - box.top);
                c.drawRect(box.left - 2, box.top - later - 2, box.right + 2, box.bottom - later + 2, melt);
            }
            c.restoreToCount(whole);
            Flip.on = turned;
        }
        c.restore();
        float dots = Mat.clamp(1 - row * 3, 0, 1) * Mat.clamp(Math.max(1 - tuck * 12, (tuck - .7f) / .3f), 0, 1) * there; // not over the passing card
        for (int i = 0; dots > 0 && i < count; i++) {
            // Put away, the dots become one line that brings the cards back.
            float near = Mat.clamp(1 - Math.abs(i - page), 0, 1), x = (pages + width) / 2f + (i - (count - 1) / 2f) * 18 * (1 - tuck), half = Mat.lerp(3 + 5 * near, 30, tuck);
            fill.setColor(Theme.alpha(t.ink, dots * Mat.lerp(Mat.lerp(.18f, .75f, near), i == 1 ? .42f : 0, tuck)));
            r.set(x - half, dots() - 2.5f, x + half, dots() + 2.5f);
            c.drawRoundRect(r, 2.5f, 2.5f, fill);
        }
        dots = lastSide() == 0 ? 0 : Mat.clamp(row * 3 - 2, 0, 1) * there;
        for (int i = 0; dots > 0 && i <= lastSide(); i++) {
            float near = Mat.clamp(1 - Math.abs(i - side), 0, 1), x = slot(rowLeft) + slotWide() / 2 + (i - lastSide() / 2f) * 18, half = 3 + 5 * near;
            fill.setColor(Theme.alpha(t.ink, dots * Mat.lerp(.18f, .75f, near)));
            r.set(x - half, dots() - 2.5f, x + half, dots() + 2.5f);
            c.drawRoundRect(r, 2.5f, 2.5f, fill);
        }
        return p < 1;
    }

    private void colours(Canvas c, float w, float a, Shader of) {
        if (of == null || a <= .004f) return;
        stretch.setScale(w / 242, HEIGHT / 70);
        of.setLocalMatrix(stretch);
        r.set(0, 0, w, HEIGHT);
        fill.setShader(of);
        fill.setColor(Theme.alpha(0xffffffff, a));
        c.drawRoundRect(r, ROUND, ROUND, fill);
        fill.setShader(null);
    }

    /** The theme or the cover has changed. */
    void changed() {
        songDirty = true;
        pictureOf = -1;
    }

    private void content(Canvas c, int i, CarState s, Theme t, float w) {
        String card = Deck.at(i);
        switch (card) {
            case Deck.MUSIC: music(c, s, t, w); break;
            case Deck.WEATHER: weather(c, s, t, w); break;
            case Deck.CAR: health(c, s, t, w); break;
            case Deck.TYRES: tyres(c, s, t, w); break;
            default: face.draw(c, card, s, t, w);
        }
    }

    // ---- music

    private static boolean silent(CarState s) { return s.title == null || s.title.isEmpty(); }

    private void music(Canvas c, CarState s, Theme t, float w) {
        if (silent(s)) {
            sources(c, s, t, w);
            return;
        }
        // Fills the card's left end, so only the outer corners are round.
        float k = ROUND * .45f;
        path.reset();
        path.moveTo(ROUND, 0);
        path.lineTo(HEIGHT, 0);
        path.lineTo(HEIGHT, HEIGHT);
        path.lineTo(ROUND, HEIGHT);
        path.cubicTo(k, HEIGHT, 0, HEIGHT - k, 0, HEIGHT - ROUND);
        path.lineTo(0, ROUND);
        path.cubicTo(0, k, k, 0, ROUND, 0);
        path.close();
        fill.setShader(coverSquare);
        fill.setColor(coverSquare == null ? t.line : 0xffffffff);
        c.drawPath(path, fill);
        fill.setShader(null);
        if (coverSquare == null) icons.draw(c, Icons.NOTE, HEIGHT / 2, HEIGHT / 2, 52, t.second);

        type(23, Theme.medium, t.ink, Paint.Align.LEFT);
        c.drawText(fit(s.title, w - TEXT - 18), TEXT, 40, text);
        type(20, Theme.regular, Theme.alpha(t.ink, .74f), Paint.Align.LEFT);
        c.drawText(fit(s.artist == null ? "" : s.artist, w - TEXT - 18), TEXT, 66, text);
        if (w < HEIGHT + 60) return;
        float mid = middle(w), step = step(w);
        icons.draw(c, Icons.PREVIOUS, mid - step, KEYS, 35, t.ink);
        icons.draw(c, s.playing ? Icons.PAUSE : Icons.PLAY, s.playing ? mid : mid + 1.5f, KEYS, 38, t.ink);
        icons.draw(c, Icons.NEXT, mid + step, KEYS, 35, t.ink);
        if (s.duration <= 0) return;
        float at = Mat.lerp(HEIGHT, w, Mat.clamp(s.position / (float) s.duration, 0, 1));
        r.set(0, 0, w, HEIGHT);
        for (int i = 0; i < 2; i++) { // the card's foot itself, so it follows the round corner
            c.save();
            c.clipRect(HEIGHT, HEIGHT - LINE, i == 0 ? w : at, HEIGHT);
            fill.setColor(i == 0 ? t.line : t.ink);
            c.drawRoundRect(r, ROUND, ROUND, fill);
            c.restore();
        }
    }

    /** The key in the middle, and how far the others stand from it. */
    private static float middle(float w) { return (HEIGHT + w) / 2; }
    private static float step(float w) { return Math.min(98, (w - HEIGHT) / 2 - 38); }

    /** Nothing plays: the music apps side by side. */
    private void sources(Canvas c, CarState s, Theme t, float w) {
        int n = s.sourceName.length;
        if (n == 0) {
            icons.draw(c, Icons.NOTE, 52, HEIGHT / 2, 44, t.second);
            type(24, Theme.medium, t.ink, Paint.Align.LEFT);
            c.drawText(fit(Lang.t("Belum ada musik"), w - 110), 96, 60, text);
            type(20, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(fit(Lang.t("Putar dari aplikasi musik apa saja"), w - 110), 96, 89, text);
        }
        for (int i = 0; i < n; i++) {
            tile(i, n, w);
            String name = s.sourceName[i];
            int icon = name.equals("Bluetooth") ? Icons.BLUETOOTH : name.equals("Radio") ? Icons.RADIO : name.equals("YT Music") ? Icons.PLAY : Icons.NOTE;
            float x = (r.left + r.right) / 2, y = 55;
            type(20, Theme.medium, t.ink, Paint.Align.CENTER);
            c.drawText(fit(name, r.right - r.left - 8), x, 112, text);
            Bitmap own = s.sourceIcon[i];
            if (own != null && icon != Icons.BLUETOOTH && icon != Icons.RADIO) { // the car's own two have none that fits
                src.set(0, 0, own.getWidth(), own.getHeight());
                r.set(x - SIGN / 2, y - SIGN / 3, x + SIGN / 2, y + SIGN / 3);
                c.drawBitmap(own, src, r, image);
            } else icons.draw(c, icon, x, y, 44, t.ink);
        }
    }

    /** The width of an app's sign. */
    private static final float SIGN = 72;

    private void tile(int i, int n, float w) {
        float each = (w - 24) / n, left = 12 + i * each;
        r.set(left, 0, left + each, HEIGHT);
    }

    /** x and y are inside the card. */
    int musicAt(CarState s, float x, float y, float w) {
        if (silent(s)) {
            for (int i = 0; i < s.sourceName.length; i++) {
                tile(i, s.sourceName.length, w);
                if (x >= r.left && x <= r.right) return SOURCE + i;
            }
            return NOTHING;
        }
        if (x < HEIGHT || y < 74) return OPEN;
        float d = x - middle(w);
        return Math.abs(d) < step(w) / 2 ? TOGGLE : d < 0 ? PREVIOUS : NEXT;
    }

    // ---- weather

    /** Now at the left, the next hours beside it. */
    private void weather(Canvas c, CarState s, Theme t, float w) {
        if (Float.isNaN(s.temperature)) {
            type(21, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(Lang.t("Menunggu lokasi untuk cuaca"), 22, HEIGHT / 2 + 7, text);
            return;
        }
        icons.weather(c, s.weather, s.daylight, 42, 47, 46, t);
        type(46, Theme.regular, t.ink, Paint.Align.LEFT);
        text.setLetterSpacing(-.02f);
        c.drawText(Units.heat(s.temperature) + "°", 76, 64, text);
        text.setLetterSpacing(0);
        type(20, Theme.medium, t.ink, Paint.Align.LEFT);
        c.drawText(Lang.t(describe(s.weather)), 22, 98, text);
        type(18, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(Lang.f("Terasa %s°", Units.heat(s.feels)), 22, 122, text);

        int n = w < 420 ? 3 : 4;
        for (int i = 0; i < n; i++) {
            float x = Mat.lerp(w - 38 - (n - 1) * 69, w - 38, i / (n - 1f));
            type(18, Theme.regular, t.second, Paint.Align.CENTER);
            c.drawText(Units.clock(s.hour[i], 0), x, 42, text);
            type(23, Theme.medium, t.ink, Paint.Align.CENTER);
            c.drawText(Units.heat(s.hourTemperature[i]) + "°", x + 3, 80, text);
            if (s.hourRain[i] < 20) continue;
            type(18, Theme.medium, t.blue, Paint.Align.CENTER);
            c.drawText(s.hourRain[i] + "%", x, 113, text);
        }
    }

    // ---- the car

    /** The two rows of numbers at the right of the car's and the tyres' card, and how far below each its name lies. */
    private static final float UPPER = 41, LOWER = 102, NAME = 22;

    /** The tank at the left: how much as a number, how full as an upright gauge. At the right how the car is doing. */
    private void health(Canvas c, CarState s, Theme t, float w) {
        boolean electric = Vehicle.now.electric(), known = !Float.isNaN(electric ? s.battery : s.fuel), slim = w < 420;
        float share = known ? Mat.clamp(electric ? s.battery / 100 : s.fuel / Vehicle.now.tank, 0, 1) : 0, x = 48, top = 23, foot = HEIGHT - 23;
        int low = Reading.low(s), color = low == 2 ? t.red : low == 1 ? t.amber : t.ink;
        if (Reading.dry(s)) { // nobody tells of the tank: the numbers have the card for themselves
            for (int i = 0; i < 4; i++) {
                text.setTextAlign(Paint.Align.LEFT);
                HudPainter.value(c, text, s, t, Reading.row[i], 26 + i / 2 * (w - 38) / 2, i % 2 == 0 ? UPPER : LOWER, 18, NAME, 1);
            }
            return;
        }
        for (int i = 0; i < (known ? 2 : 1); i++) {
            r.set(22, i == 0 ? top : Math.min(foot - 8, Mat.lerp(foot, top, share)), 30, foot);
            fill.setColor(i == 0 ? t.line : color);
            c.drawRoundRect(r, 4, 4, fill);
        }
        type(54, Theme.regular, known ? color : t.second, Paint.Align.LEFT);
        text.setLetterSpacing(-.03f);
        String liters = !known ? "–" : electric ? String.valueOf(Math.round(s.battery)) : Units.volumeOf(s.fuel);
        c.drawText(liters, x - 2, 73, text);
        float end = x + text.measureText(liters) + 4;
        text.setLetterSpacing(0);
        if (known) {
            type(20, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(electric ? "%" : Units.volumeName(true), end, 73, text);
        }
        icons.draw(c, electric ? Icons.BOLT : Icons.FUEL, x + 10, 104, 23, known ? color : t.second);
        type(20, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(!known ? Lang.t("Belum ada") : !electric ? Math.round(share * 100) + "%" : Float.isNaN(s.range) ? Lang.t("Baterai") : Units.range(s.range), x + 28, 111, text);

        float from = slim ? 194 : 236, each = (w - from - 12) / 2;
        for (int i = 0; i < 4; i++) {
            text.setTextAlign(Paint.Align.LEFT);
            HudPainter.value(c, text, s, t, Reading.row[i], from + i / 2 * each, i % 2 == 0 ? UPPER : LOWER, 18, NAME, 1); // the temperatures in one column
        }
    }

    // ---- tyres

    /** The car from above; beside it the pressures, placed as its tyres are. A tyre that needs something says so in place of its name. */
    private void tyres(Canvas c, CarState s, Theme t, float w) {
        boolean slim = w < 420, known = false;
        float x = slim ? 58 : 72, y = HEIGHT / 2, from = slim ? 116 : 152, each = (w - from - 12) / 2;
        c.save();
        c.translate(x, y);
        c.scale(.74f, .74f);
        above(c, t, 0, 0, 1);
        c.restore();
        for (int i = 0; i < 4; i++) {
            known |= s.tyre[i] > 0;
            float side = i % 2 == 0 ? -1 : 1, mid = i < 2 ? y - 31 : y + 31;
            r.set(x + side * 24 - 3, mid - 12, x + side * 24 + 3, mid + 12);
            fill.setColor(tone(s.tyre[i], t, t.second));
            c.drawRoundRect(r, 3, 3, fill);
        }
        if (!known) {
            type(24, Theme.medium, t.ink, Paint.Align.LEFT);
            c.drawText(Lang.t("Tekanan ban"), from, 66, text);
            type(20, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(Lang.t("Terbaca setelah jalan"), from, 95, text);
            return;
        }
        for (int i = 0; i < 4; i++) {
            float at = from + i % 2 * each, foot = i < 2 ? UPPER : LOWER;
            boolean read = s.tyre[i] > 0;
            type(27, Theme.medium, read ? tone(s.tyre[i], t, t.ink) : t.second, Paint.Align.LEFT);
            String psi = read ? Units.pressure(s.tyre[i]) : "–";
            c.drawText(psi, at, foot, text);
            float end = at + text.measureText(psi) + 6;
            type(18, Theme.regular, t.second, Paint.Align.LEFT);
            if (read) c.drawText(Units.pressureName(), end, foot, text);
            text.setColor(tone(s.tyre[i], t, t.second));
            c.drawText(warn(s.tyre[i]) > 0 ? Lang.t(s.tyre[i] < Vehicle.now.tyreLow ? "Kurang angin" : "Terlalu keras") : Lang.t(slim ? i < 2 ? "Depan" : "Belakang" : WHERE[i]), at, foot + NAME, text);
        }
    }

    private static final String[] WHERE = {"Kiri depan", "Kanan depan", "Kiri belakang", "Kanan belakang"};

    private static int tone(int kpa, Theme t, int fine) { return warn(kpa) == 2 ? t.red : warn(kpa) == 1 ? t.amber : fine; }

    /** 0: fine or not known, 1: look after it, 2: dangerous. */
    private static int warn(int kpa) { return kpa <= 0 ? 0 : kpa < Vehicle.now.tyreFlat ? 2 : kpa < Vehicle.now.tyreLow || kpa > Vehicle.now.tyreHigh ? 1 : 0; }

    /** The Trax from above, nose up: body, glass and roof. */
    private void above(Canvas c, Theme t, float x, float y, float a) {
        path.reset();
        for (int side = 1; side >= -1; side -= 2) {
            float k = side;
            if (side > 0) path.moveTo(x, y - 76);
            path.cubicTo(x + 16 * k, y - 76 * k, x + 26 * k, y - 71 * k, x + 28 * k, y - 56 * k);
            path.lineTo(x + 29 * k, y + 54 * k);
            path.cubicTo(x + 28.5f * k, y + 68 * k, x + 22 * k, y + 74 * k, x, y + (side > 0 ? 75 : -76));
        }
        path.close();
        fill.setColor(Theme.alpha(t.ink, a * (t.night ? .20f : .14f)));
        c.drawPath(path, fill);
        line.setStrokeWidth(1.6f);
        line.setColor(Theme.alpha(t.ink, a * .45f));
        c.drawPath(path, line);
        fill.setColor(Theme.alpha(t.ink, a * (t.night ? .34f : .26f)));
        path.reset(); // windscreen
        path.moveTo(x - 23, y - 26); path.cubicTo(x - 12, y - 33, x + 12, y - 33, x + 23, y - 26);
        path.lineTo(x + 18, y - 10); path.cubicTo(x + 9, y - 13, x - 9, y - 13, x - 18, y - 10); path.close();
        path.moveTo(x - 18, y + 50); path.cubicTo(x - 9, y + 52, x + 9, y + 52, x + 18, y + 50); // rear window
        path.lineTo(x + 21, y + 62); path.cubicTo(x + 11, y + 66, x - 11, y + 66, x - 21, y + 62); path.close();
        c.drawPath(path, fill);
    }

    // ---- shared

    static String describe(int code) {
        if (code == 0) return "Cerah";
        if (code == 1) return "Cerah berawan";
        if (code == 2) return "Berawan";
        if (code == 3) return "Mendung";
        if (code == 45 || code == 48) return "Berkabut";
        if (code >= 51 && code <= 57) return "Gerimis";
        if (code == 61 || code == 80) return "Hujan ringan";
        if (code == 63 || code == 81) return "Hujan";
        if (code == 65 || code == 82) return "Hujan lebat";
        if (code >= 95) return "Hujan petir";
        return "Cuaca";
    }

    private String fit(String s, float w) {
        if (text.measureText(s) <= w) return s;
        int n = s.length();
        while (n > 1 && text.measureText(s.substring(0, n) + "…") > w) n--;
        return s.substring(0, n).trim() + "…";
    }

    private void type(float size, android.graphics.Typeface face, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(face);
        text.setColor(color);
        text.setTextAlign(align);
    }
}
