package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.List;

/**
 * What a side panel is made of: headings, rows, switches, choices and sliders, one below the other. A page is drawn from the top to the
 * bottom each time, and each thing says at once what a touch on it does; so a page is nothing but a list of calls, see SettingsView.
 * Rows, switches, choices, sliders and values that follow each other with nothing between them lie on one card.
 */
final class Sheet {
    interface Pick { void at(int i); }
    interface Level { void at(float part, boolean let); }
    interface Say { void to(boolean on); }

    /** Something that can be touched. */
    static final class Hit {
        final RectF at = new RectF();
        String id;
        Runnable tap, hold;
        Level slide;
    }

    static final float ROW = 72, TEXT = 21, SMALL = 17.5f;
    /** The corners of cards and of what lies on them, and how far a card reaches beyond what stands in it. */
    static final float ROUND = 14, INNER = 10, OUT = 20;
    private static final float BETWEEN = 18;

    final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Icons icons = new Icons();
    private final SignExample examples = new SignExample();
    final List<Hit> hits = new ArrayList<>();
    private final RectF r = new RectF();
    private final Path path = new Path();
    private final float[] corners = new float[8];
    /** Where the card that is being filled ends, and its sides; NaN: none is open. */
    private float end = Float.NaN, cardLeft, cardRight;
    Canvas c;
    Theme t;
    /** Between which edges things stand, and where the next one begins. */
    float left, right, y;
    /** The part of the panel that is seen, in the same measure: what lies outside cannot be touched. */
    float top, bottom;
    /** Where the canvas has its zero in the panel. */
    float dx, dy;
    /** What the finger lies on. */
    String pressed;
    /** The choice whose list is open, or null. */
    String open;
    /** That list as it was named while the page was drawn, and the row it hangs on, in the measure of the panel. */
    private String[] menuAll;
    private int menuNow;
    private Pick menuPick;
    private float menuTop, menuFoot, menuRight;
    /** So much of the line between two rows of a card is left out at its beginning. */
    private float inset;

    Sheet() {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    void begin(Canvas c, Theme t) {
        this.c = c;
        this.t = t;
        hits.clear();
        end = Float.NaN;
        menuAll = null;
    }

    /** From here on things lie between l and r, and are seen between top and bottom of the panel; scroll: how far they are pushed up. */
    void area(float l, float r, float top, float bottom, float scroll) {
        left = l;
        right = r;
        this.top = top;
        this.bottom = bottom;
        dy = top - scroll;
        dx = 0;
        y = 0;
        end = Float.NaN;
    }

    /** The ground of a page, a card on it, and what is set into a card. */
    static int ground(boolean night) { return night ? 0xff0e1014 : 0xfff0f1f3; }
    static int card(boolean night) { return night ? 0xff181b21 : 0xffffffff; }
    static int well(boolean night) { return night ? 0xff252932 : 0xffe8eaed; }
    /** The list at the side, and what is chosen in it. */
    static int side(boolean night) { return night ? 0xff0a0b0e : 0xffe6e8ea; }
    static int chosen(boolean night) { return night ? 0xff20242c : 0xffffffff; }
    /** What lies above a card: the one of a few that is chosen, and a list that is open. */
    static int over(boolean night) { return night ? 0xff20242c : 0xffffffff; }
    private static int picked(boolean night) { return night ? 0xff3f4551 : 0xffffffff; }

    /** A stretch of a card from y on, so high. One after the other they make one card, with a line between them. */
    private void card(float high) {
        boolean more = y == end;
        if (!more) close();
        cardLeft = left - OUT;
        cardRight = right + OUT;
        for (int i = 0; i < 4; i++) corners[i] = more ? 0 : ROUND;
        r.set(cardLeft, more ? y - 1 : y, cardRight, y + high); // over the one above, or a thread of the ground shows between them
        path.reset();
        path.addRoundRect(r, corners, Path.Direction.CW);
        fill.setColor(card(t.night));
        c.drawPath(path, fill);
        if (more && high >= 50) {
            fill.setColor(t.line);
            c.drawRect(left + inset, y, right, y + 1, fill);
        }
        end = y + high;
    }

    /** Rounds the lower corners of the card, if one is open: only now it is known where it ends. */
    void close() {
        if (Float.isNaN(end)) return;
        fill.setColor(ground(t.night));
        path.reset();
        path.moveTo(cardLeft - 1, end + 1);
        path.lineTo(cardLeft + ROUND, end + 1);
        r.set(cardLeft, end - 2 * ROUND, cardLeft + 2 * ROUND, end);
        path.arcTo(r, 90, 90);
        path.lineTo(cardLeft - 1, end - ROUND);
        path.close();
        path.moveTo(cardRight + 1, end + 1);
        path.lineTo(cardRight + 1, end - ROUND);
        r.set(cardRight - 2 * ROUND, end - 2 * ROUND, cardRight, end);
        path.arcTo(r, 0, 90);
        path.lineTo(cardRight - ROUND, end + 1);
        path.close();
        c.drawPath(path, fill);
        end = Float.NaN;
    }

    Hit hit(String id, float l, float t, float r, float b, Runnable tap) {
        Hit h = new Hit();
        h.id = id;
        h.tap = tap;
        h.at.set(l + dx, Math.max(top, t + dy), r + dx, Math.min(bottom, b + dy));
        if (h.at.top < h.at.bottom) hits.add(h);
        return h;
    }

    /** The last one that was drawn there lies above the others. */
    Hit at(float x, float y) {
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).at.contains(x, y)) return hits.get(i);
        return null;
    }

    boolean on(String id) { return id.equals(pressed); }
    boolean seen(float y, float high) { return y + dy < bottom && y + high + dy > top; }

    void type(float size, Typeface face, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(face);
        text.setColor(color);
        text.setTextAlign(align);
    }

    void box(float l, float t, float r, float b, float round, int color) {
        this.r.set(l, t, r, b);
        fill.setColor(color);
        c.drawRoundRect(this.r, round, round, fill);
    }

    /** Between tiles that stand side by side. */
    static final float GAP = 10;
    /** So many tiles of at least this width stand side by side, as far out as the cards. */
    int columns(float least) { return Math.max(2, (int) ((right - left + 2 * OUT + GAP) / (least + GAP))); }

    /** The left edge of the i-th of them, and how wide each is. */
    float tile(int i, int columns) { return left - OUT + i % columns * (tileWide(columns) + GAP); }
    float tileWide(int columns) { return (right - left + 2 * OUT + GAP) / columns - GAP; }

    /** The ground of a stretch of a card under the finger. */
    private void press(float t, float b) { box(left - OUT + 5, t + 5, right + OUT - 5, b - 5, INNER, this.t.line); }

    String fit(String s, float w) {
        if (s == null) return "";
        if (text.measureText(s) <= w) return s;
        int n = s.length();
        while (n > 1 && text.measureText(s.substring(0, n) + "…") > w) n--;
        return s.substring(0, n).trim() + "…";
    }

    /** Below a card at least as much as sets it apart from the next one. */
    void gap(float h) { y += y == end ? Math.max(BETWEEN, h) : h; }

    void title(String s) {
        type(shrink(s, 30, 22, Theme.medium, right - left), Theme.medium, t.ink, Paint.Align.LEFT);
        text.setLetterSpacing(-.01f);
        c.drawText(fit(s, right - left), left, y + 34, text);
        text.setLetterSpacing(0);
        y += 62;
    }

    void heading(String s) {
        y += 26;
        type(17.5f, Theme.medium, t.second, Paint.Align.LEFT);
        c.drawText(fit(s, right - left), left, y + 18, text);
        y += 34;
    }

    /** As many lines as it needs. */
    void note(String s) {
        if (y == end) y += 12; // away from the card above
        y += paragraph(s, left, y, right - left, SMALL, t.second) + 20;
    }

    private String pages = "";
    private float pagesWide;
    private final java.util.List<String> rows = new java.util.ArrayList<>();

    /** A text of many pages: put into rows only once, and only those that are seen are drawn. */
    void pages(String s) {
        float w = right - left, each = SMALL * 1.42f;
        type(SMALL, Theme.regular, t.second, Paint.Align.LEFT);
        if (w != pagesWide || !s.equals(pages)) {
            pages = s;
            pagesWide = w;
            rows.clear();
            for (String part : s.split("\n", -1)) {
                int at = 0;
                do {
                    int fits = at + text.breakText(part, at, part.length(), true, w, null), gap = fits < part.length() ? part.lastIndexOf(' ', fits) : -1;
                    if (gap > at) fits = gap;
                    fits = Math.min(part.length(), Math.max(at + 1, fits));
                    rows.add(part.substring(at, fits));
                    at = fits < part.length() && part.charAt(fits) == ' ' ? fits + 1 : fits;
                } while (at < part.length());
            }
        }
        android.graphics.Rect seen = c.getClipBounds();
        for (int i = Math.max(0, (int) ((seen.top - y) / each) - 1); i < rows.size() && y + i * each < seen.bottom; i++) c.drawText(rows.get(i), left, y + (i + 1) * each - SMALL * .3f, text);
        y += rows.size() * each + 14;
    }

    float paragraph(String s, float x, float y, float w, float size, int color) { return paragraph(s, x, y, w, size, color, true); }

    /** draw false: only how high it becomes. */
    private float paragraph(String s, float x, float y, float w, float size, int color, boolean draw) {
        type(size, Theme.regular, color, Paint.Align.LEFT);
        float high = 0;
        for (String part : s.split("\n", -1)) {
            String row = "";
            for (String word : part.split(" ")) {
                String more = row.isEmpty() ? word : row + " " + word;
                if (!row.isEmpty() && text.measureText(more) > w) {
                    high += size * 1.42f;
                    if (draw) c.drawText(row, x, y + high - size * .3f, text);
                    row = word;
                } else row = more;
                while (row.length() > 1 && text.measureText(row) > w) { // one word that is too long, such as the path of a folder
                    int fits = Math.max(1, text.breakText(row, true, w, null));
                    high += size * 1.42f;
                    if (draw) c.drawText(row, 0, fits, x, y + high - size * .3f, text);
                    row = row.substring(fits);
                }
            }
            high += size * 1.42f;
            if (draw) c.drawText(row, x, y + high - size * .3f, text);
        }
        return high;
    }

    /** One line that leads somewhere or does something: a sign, its name, what it says now. icon -1: none; tap null: only to be read. */
    Hit row(String id, int icon, String name, String says, Runnable tap) { return row(id, icon, name, null, says, tap, t.ink); }

    /** So much at the right end of a row belongs to its caller; plain: without the arrow of one that leads somewhere. */
    float keep;
    boolean plain;
    /** The row being drawn has a list behind it: two small arrows in place of the one that leads on. */
    private boolean lists;

    /** A name that is too long takes a second line, and what it says then stands below it. */
    Hit row(String id, int icon, String name, String below, String says, Runnable tap, int color) {
        float x = left + (icon >= 0 ? 46 : 0), end = right - (tap != null && !plain ? 26 : 0) - keep, room = end - x, told = 0;
        if (says != null && says.isEmpty()) says = null;
        type(TEXT, Theme.regular, color, Paint.Align.LEFT);
        float wide = text.measureText(name);
        if (says != null) {
            type(TEXT - 1, Theme.regular, t.second, Paint.Align.LEFT);
            told = text.measureText(says) + 20;
            if (wide + told > room && below == null) {
                below = says;
                says = null;
                told = 0;
            }
            told = Math.min(told, Math.max(room * .5f, room - wide)); // cut off only if the name needs the room
        }
        type(TEXT, Theme.regular, color, Paint.Align.LEFT);
        List<String> names = lines(name, room - told, 2);
        type(SMALL - 1, Theme.regular, t.second, Paint.Align.LEFT);
        List<String> more = below == null ? new ArrayList<>() : lines(below, room - told, 3);
        float high = Math.max(ROW, 32 + names.size() * NAME + more.size() * BELOW), mid = y + high / 2;
        Hit h = null;
        inset = x - left;
        card(high);
        inset = 0;
        if (tap != null) {
            if (on(id)) press(y, y + high);
            h = hit(id, left - OUT, y, right + OUT, y + high, tap);
        }
        if (seen(y, high)) {
            if (icon >= 0) icons.draw(c, icon, left + 14, mid, 27, color == t.ink ? t.second : color);
            if (lists) arrows(right - 7, mid);
            else if (tap != null && !plain) chevron(right - 6, mid);
            if (says != null) {
                type(TEXT - 1, Theme.regular, t.second, Paint.Align.RIGHT);
                c.drawText(fit(says, told - 20), end, mid + 7, text);
            }
            float at = mid - (names.size() * NAME + more.size() * BELOW) / 2;
            type(TEXT, Theme.regular, color, Paint.Align.LEFT);
            for (String n : names) c.drawText(n, x, (at += NAME) - 6.5f, text);
            type(SMALL - 1, Theme.regular, t.second, Paint.Align.LEFT);
            for (String m : more) c.drawText(m, x, (at += BELOW) - 5, text);
        }
        y += high;
        return h;
    }

    /** How high a line is in a name, and in what stands below it. */
    private static final float NAME = 27, BELOW = 22;

    /** Broken between words into so many lines at most, in the type that is set. */
    private List<String> lines(String s, float w, int most) {
        List<String> all = new ArrayList<>();
        String rest = s.trim();
        while (all.size() < most - 1 && text.measureText(rest) > w) {
            int cut = -1;
            for (int i = rest.indexOf(' '); i > 0 && text.measureText(rest, 0, i) <= w; i = rest.indexOf(' ', i + 1)) cut = i;
            if (cut < 0) break;
            all.add(rest.substring(0, cut).replaceFirst("\\s*·$", ""));
            rest = rest.substring(cut + 1).trim();
        }
        all.add(fit(rest, w));
        return all;
    }

    /** The size in which s fits, down to the least one. */
    private float shrink(String s, float size, float least, Typeface face, float w) {
        type(size, face, 0, Paint.Align.LEFT);
        return Math.max(least, Math.min(size, size * w / Math.max(1, text.measureText(s))));
    }

    private void chevron(float x, float mid) {
        line.setColor(t.faint);
        line.setStrokeWidth(2);
        path.reset();
        path.moveTo(x - 5, mid - 7);
        path.lineTo(x + 2, mid);
        path.lineTo(x - 5, mid + 7);
        c.drawPath(path, line);
    }

    /** A switch, with a sentence below its name if there is something to say. */
    void toggle(String id, String name, String below, boolean on, Say say) { toggle(id, name, below, -1, on, say); }

    /** example: which picture of SignExample stands below the sentence and shows what is meant, or -1 for none. */
    void toggle(String id, String name, String below, int example, boolean on, Say say) {
        float w = right - left - 82, start = y;
        type(TEXT, Theme.regular, t.ink, Paint.Align.LEFT);
        List<String> names = lines(name, w, 2);
        float head = below == null ? (ROW - NAME) / 2 : 17, under = head + names.size() * NAME;
        float high = below == null ? under + (ROW - NAME) / 2 : under + paragraph(below, left, 0, w, SMALL - .5f, t.second, false) + 19;
        float words = high, k = Math.min(1, (right - left - 24) / SignExample.WIDE), framed = SignExample.HIGH * k + 40;
        if (example >= 0) high += framed + 6;
        card(high);
        if (on(id)) press(y, y + high);
        type(TEXT, Theme.regular, t.ink, Paint.Align.LEFT);
        float at = y + head;
        for (String n : names) c.drawText(n, left, (at += NAME) - 6.5f, text);
        if (below != null) paragraph(below, left, start + under, w, SMALL - .5f, t.second);
        knob(right - 58, start + (below == null ? words / 2 : 32), on);
        if (example >= 0 && seen(start, high)) {
            float frame = start + words - 4;
            box(left, frame, right, frame + framed, INNER, well(t.night));
            type(SMALL - 2, Theme.medium, t.second, Paint.Align.LEFT);
            c.drawText(Lang.t("Contoh"), left + 12, frame + 22, text);
            c.save();
            c.translate((left + right - SignExample.WIDE * k) / 2, frame + 32);
            c.scale(k, k);
            examples.draw(c, example);
            c.restore();
        }
        hit(id, left - OUT, start, right + OUT, start + high, () -> say.to(!on));
        y = start + high;
    }

    /** Up and down: a list opens from here. */
    private void arrows(float x, float mid) {
        line.setColor(t.faint);
        line.setStrokeWidth(2);
        path.reset();
        path.moveTo(x - 5, mid - 4);
        path.lineTo(x, mid - 9);
        path.lineTo(x + 5, mid - 4);
        path.moveTo(x - 5, mid + 4);
        path.lineTo(x, mid + 9);
        path.lineTo(x + 5, mid + 4);
        c.drawPath(path, line);
    }

    private void knob(float x, float mid, boolean on) {
        box(x, mid - 16, x + 58, mid + 16, 16, on ? t.blue : Theme.alpha(t.ink, .2f));
        fill.setColor(0xffffffff);
        c.drawCircle(on ? x + 42 : x + 16, mid, 12.5f, fill);
    }

    /** One of a few: side by side if they fit, else a row that says which one, with the list of them behind it. chosen -1: none of them. */
    void choice(String id, String name, String[] all, int chosen, Pick pick) {
        float room = right - left - 8, widest = 0, sum = 0;
        float[] wide = new float[all.length];
        type(19, Theme.medium, t.ink, Paint.Align.CENTER);
        for (int i = 0; i < all.length; i++) {
            sum += wide[i] = text.measureText(all[i]) + 28;
            widest = Math.max(widest, wide[i]);
        }
        if (sum <= room) { // all of one width, or if that is too much each as wide as its word asks
            for (int i = 0; i < all.length; i++) wide[i] = widest * all.length <= room ? room / all.length : wide[i] + (room - sum) / all.length;
            segments(id, name, all, wide, chosen, pick);
            return;
        }
        String says = chosen >= 0 && chosen < all.length ? all[chosen] : "";
        float start = y;
        lists = true;
        row(id, -1, name != null ? name : says, null, name != null ? says : null, () -> open = id.equals(open) ? null : id, t.ink);
        lists = false;
        if (!id.equals(open)) return;
        menuAll = all;
        menuNow = chosen;
        menuPick = pick;
        menuTop = start + dy;
        menuFoot = y + dy;
        menuRight = right + OUT + dx;
    }

    private void segments(String id, String name, String[] all, float[] wide, int chosen, Pick pick) {
        final float high = 54;
        float head = name != null ? 56 : 16, whole = head + high + 20, start = y;
        card(whole);
        if (name != null) {
            type(TEXT, Theme.regular, t.ink, Paint.Align.LEFT);
            c.drawText(fit(name, right - left), left, y + 38, text);
        }
        y += head;
        box(left, y, right, y + high, INNER + 3, well(t.night));
        float r = left + 4;
        for (int i = 0; i < all.length; i++) {
            float l = r;
            r += wide[i];
            String key = id + i;
            if (i == chosen) box(l, y + 4, r, y + high - 4, INNER, picked(t.night));
            else if (on(key)) box(l, y + 4, r, y + high - 4, INNER, t.line);
            type(19, Theme.medium, i == chosen ? t.ink : t.second, Paint.Align.CENTER);
            c.drawText(fit(all[i], wide[i] - 10), (l + r) / 2, y + high / 2 + 7, text);
            int n = i;
            hit(key, l, y, r, y + high, () -> pick.at(n));
        }
        y = start + whole;
    }

    /** The list of the choice that is open, over all else of a panel so wide and high; after the page has been drawn. */
    void menu(float w, float h) {
        if (menuAll == null) {
            open = null;
            return;
        }
        String[] all = menuAll;
        Pick pick = menuPick;
        type(20, Theme.regular, t.ink, Paint.Align.LEFT);
        float widest = 0;
        for (String s : all) widest = Math.max(widest, text.measureText(s));
        float wide = Math.min(w - 24, Math.max(280, widest + 96)), row = Math.min(60, (h - 24) / all.length), high = all.length * row;
        float x = Mat.clamp(menuRight - wide, 12, w - wide - 12), at = menuFoot - 4;
        if (at + high > h - 12) at = menuTop - high + 4;
        at = Mat.clamp(at, 12, h - high - 12);
        hit("away", 0, 0, w, h, () -> open = null);
        fill.setShadowLayer(30, 0, 10, 0x70000000);
        box(x, at, x + wide, at + high, ROUND, over(t.night));
        fill.clearShadowLayer();
        hit("menu", x, at, x + wide, at + high, null);
        for (int i = 0; i < all.length; i++) {
            float top = at + i * row, mid = top + row / 2;
            if (on("opt" + i)) box(x + 5, top + 5, x + wide - 5, top + row - 5, INNER, t.line);
            if (i > 0) box(x + 52, top, x + wide - 18, top + 1, 0, t.line);
            if (i == menuNow) tick(x + 27, mid);
            type(20, Theme.regular, t.ink, Paint.Align.LEFT);
            c.drawText(fit(all[i], wide - 68), x + 52, mid + 7, text);
            int n = i;
            hit("opt" + i, x, top, x + wide, top + row, () -> {
                open = null;
                pick.at(n);
            });
        }
    }

    /** How much of something, from 0 to 1. */
    void slider(String id, String name, String says, float part, Level level) {
        final float high = 108;
        card(high);
        type(TEXT, Theme.regular, t.ink, Paint.Align.LEFT);
        c.drawText(name, left, y + 38, text);
        type(TEXT - 1, Theme.regular, t.second, Paint.Align.RIGHT);
        c.drawText(says, right, y + 38, text);
        float l = left + 13, r = right - 13, mid = y + 74, x = Mat.lerp(l, r, Mat.clamp(part, 0, 1));
        box(l - 13, mid - 3, r + 13, mid + 3, 3, Theme.alpha(t.ink, .16f));
        box(l - 13, mid - 3, x, mid + 3, 3, t.blue);
        fill.setColor(0xffffffff);
        fill.setShadowLayer(4, 0, 1, 0x50000000);
        c.drawCircle(x, mid, on(id) ? 15 : 13, fill);
        fill.clearShadowLayer();
        hit(id, left - 12, y + 48, right + 12, y + 100, null).slide = (px, let) -> level.at(Mat.clamp((px - l) / (r - l), 0, 1), let);
        y += high;
    }

    /** Colours to choose from; the first may be 0: its own one. */
    void swatches(String id, String name, int[] all, int chosen, int own, Pick pick) {
        float each = 62;
        int columns = Math.max(1, (int) ((right - left + 8) / each));
        float high = 56 + (all.length + columns - 1) / columns * each + 14;
        card(high);
        type(TEXT, Theme.regular, t.ink, Paint.Align.LEFT);
        c.drawText(name, left, y + 38, text);
        for (int i = 0; i < all.length; i++) {
            float x = left + 22 + i % columns * each, mid = y + 56 + 28 + i / columns * each;
            fill.setColor(all[i] == 0 ? own | 0xff000000 : all[i] | 0xff000000);
            c.drawCircle(x, mid, 21, fill);
            line.setStrokeWidth(1.2f);
            line.setColor(t.rim);
            c.drawCircle(x, mid, 21, line);
            if (i == chosen) {
                line.setStrokeWidth(2.6f);
                line.setColor(t.ink);
                c.drawCircle(x, mid, 26, line);
            }
            int n = i;
            hit(id + i, x - each / 2, mid - each / 2, x + each / 2, mid + each / 2, () -> pick.at(n));
        }
        y += high;
    }

    /** Something to do, side by side. main: the first one is what one usually wants. */
    void buttons(String id, String[] all, boolean main, Pick pick) {
        close();
        y += 14;
        float from = left - OUT, to = right + OUT, high = 58;
        float w = (to - from - 12 * (all.length - 1)) / all.length;
        boolean below = false; // one that does not fit beside the others stands below them
        for (String s : all) below |= shrink(s, 19, 17, Theme.medium, w - 20) == 17;
        if (below) w = to - from;
        for (int i = 0; i < all.length; i++) {
            if (below && i > 0) y += high + 10;
            float l = below ? from : from + i * (w + 12);
            boolean first = main && i == 0;
            box(l, y, l + w, y + high, ROUND, first ? t.blue : t.night ? well(true) : 0xffffffff);
            if (on(id + i)) box(l, y, l + w, y + high, ROUND, 0x30000000);
            type(shrink(all[i], 19, 17, Theme.medium, w - 20), Theme.medium, first ? 0xffffffff : t.ink, Paint.Align.CENTER);
            c.drawText(fit(all[i], w - 16), l + w / 2, y + 36, text);
            int n = i;
            hit(id + i, l, y, l + w, y + high, () -> pick.at(n));
        }
        y += high + 20;
    }

    /** Two columns, as in a list of values. */
    void value(String name, String says, int color) {
        type(18, Theme.medium, color, Paint.Align.LEFT);
        float told = text.measureText(says);
        type(18, Theme.regular, t.second, Paint.Align.LEFT);
        boolean two = text.measureText(name) + 16 + told > right - left;
        float high = two ? 74 : 48;
        card(high);
        if (seen(y, high)) {
            type(18, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(fit(name, right - left), left, y + 30, text);
            type(18, Theme.medium, color, two ? Paint.Align.LEFT : Paint.Align.RIGHT);
            c.drawText(fit(says, right - left), two ? left : right, y + (two ? 56 : 30), text);
        }
        y += high;
    }

    /** Names that are only to be read, two side by side on one card. */
    void pairs(List<String> all) {
        float each = 40, high = (all.size() + 1) / 2 * each + 24, half = (right - left) / 2;
        card(high);
        if (seen(y, high)) {
            type(19, Theme.regular, t.second, Paint.Align.LEFT);
            for (int i = 0; i < all.size(); i++) c.drawText(fit(all.get(i), half - 12), left + i % 2 * half, y + 12 + i / 2 * each + 27, text);
        }
        y += high;
    }

    void bar(float part, int color) {
        card(30);
        box(left, y + 8, right, y + 16, 4, well(t.night));
        if (part > 0) box(left, y + 8, left + Math.max(8, (right - left) * Mat.clamp(part, 0, 1)), y + 16, 4, color);
        y += 30;
    }

    /** The mark of the one of a list that is chosen. */
    void tick(float x, float mid) {
        line.setColor(t.blue);
        line.setStrokeWidth(3);
        path.reset();
        path.moveTo(x - 9, mid);
        path.lineTo(x - 3, mid + 6);
        path.lineTo(x + 9, mid - 7);
        c.drawPath(path, line);
    }

    /** Where the chosen entry of that list lies, and how high each is. */
    float chosenAt;
    static final float ENTRY = 60;

    /** An entry of the list at the side: its sign and, with room for it, its name. */
    void entry(String id, int icon, String name, boolean chosen, boolean wide, Runnable tap) {
        float high = ENTRY, mid = y + high / 2;
        if (chosen) chosenAt = y;
        if (chosen || on(id)) box(left, y + 2, right, y + high - 2, INNER + 2, chosen ? chosen(t.night) : t.line);
        icons.draw(c, icon, wide ? left + 30 : (left + right) / 2, mid, 27, chosen ? t.ink : t.second);
        if (wide) {
            type(19.5f, chosen ? Theme.medium : Theme.regular, chosen ? t.ink : t.second, Paint.Align.LEFT);
            c.drawText(fit(name, right - left - 70), left + 58, mid + 7, text);
        }
        hit(id, left, y, right, y + high, tap);
        y += high;
    }
}
