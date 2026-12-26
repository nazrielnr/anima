package id.anima;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;

import java.util.Collections;
import java.util.List;

/**
 * What the launcher draws for the apps it shows beside the car: the frame around them, and in the status bar the row
 * with the map and the open apps. There, too, stand the next turn and the speed when an app hides them.
 */
final class GuestPainter {
    static final class Tab {
        /** The one in front; an app may open another one in its window. */
        String packageName;
        Bitmap icon;
        /** Its number in Panes. */
        final int window;

        Tab(String packageName, Bitmap icon, int window) {
            this.packageName = packageName;
            this.icon = icon;
            this.window = window;
        }
    }

    /** What a touch in the row means; TAB + n is the n-th app. */
    static final int NONE = -1, BACK = 0, MAP = 1, CLOSE = 2, SPLIT = 3, TAB = 10;
    /** So many apps at once: the row has no room for more, nor has the memory. */
    static final int MOST = Panes.ROOM + 1;
    /** The frame around an app and its round corners, in pixels of the screen. Towards another view it is so wide that the line on which the border is pulled has room there. */
    static final int FRAME = 6, AFTER = 10, BEFORE = 4, ROUND = 8;
    private static final float WIDE = 68, NARROW = 50, SIGN = 60, ICON = 54, HIGH = 36, PILL = 50, SPACE = 22;
    private static final float MIDDLE = .364f;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    private final Icons icons;
    private Bitmap map;
    /** The places of the row as they were drawn last: what stands there and where it begins and ends. */
    private final int[] what = new int[24];
    private final float[] edge = new float[25];
    private int places;

    List<Tab> tabs = Collections.emptyList();
    Panes panes = new Panes();
    /** Whether they are to be seen beside the car, or it is to have the screen for itself; and how far that is so. */
    boolean opens;
    private float open;
    int pressed = NONE;
    /** How far apps hide the map, and how far they cover the whole screen, see Stage. */
    float inside, over;
    NavState nav;

    /** An app in the row, also one that is just leaving it; all from 0 to 1. */
    private static final class Place {
        final Tab tab;
        /** How far it is there, whether the cross stands beside it, and whether it is among those that are seen. */
        float seen, cross, lit;
        Place(Tab tab) { this.tab = tab; }
    }
    private final List<Place> row = new java.util.ArrayList<>();
    /** The same for the arrow back and the map, for more than one view, and for the speed; hidden: inside, eased. */
    private float back, home, homeLit, many, going;
    float hidden;

    /** Everything goes the part k of its way; see StatusPainter. */
    boolean step(float k, boolean driving) {
        boolean moving = false, apps = panes.apps();
        for (Tab t : tabs) {
            boolean there = false;
            for (Place p : row) there |= p.tab == t;
            if (!there) row.add(new Place(t));
        }
        for (int i = row.size() - 1; i >= 0; i--) {
            Place p = row.get(i);
            boolean there = tabs.contains(p.tab), lit = there && panes.has(p.tab.window);
            moving |= p.seen != (p.seen = StatusPainter.near(p.seen, there ? 1 : 0, k));
            moving |= p.cross != (p.cross = StatusPainter.near(p.cross, there && apps && opens && p.tab.window == panes.active ? 1 : 0, k));
            moving |= p.lit != (p.lit = StatusPainter.near(p.lit, lit ? 1 : 0, k));
            if (!there && p.seen == 0) row.remove(i);
        }
        moving |= back != (back = StatusPainter.near(back, apps && opens ? 1 : 0, k));
        moving |= open != (open = StatusPainter.near(open, opens ? 1 : 0, k));
        moving |= home != (home = StatusPainter.near(home, tabs.isEmpty() ? 0 : 1, k));
        moving |= homeLit != (homeLit = StatusPainter.near(homeLit, panes.map() ? 1 : 0, k));
        moving |= many != (many = StatusPainter.near(many, panes.count > 1 ? 1 : 0, k));
        moving |= going != (going = StatusPainter.near(going, driving ? 1 : 0, k));
        return moving | hidden != (hidden = StatusPainter.near(hidden, inside, k));
    }

    GuestPainter(Icons icons) { this.icons = icons; }

    /** The ground on which the apps lie. */
    static int ground(boolean night) { return night ? Edges.NIGHT_BAR : Edges.DAY_BAR; }

    /** Fills what lies outside the round corners of a. */
    static void corners(Canvas c, RectF a, Path path, Paint paint) {
        for (int i = 0; i < 4; i++) {
            float x = i % 2 == 0 ? a.left : a.right, y = i < 2 ? a.top : a.bottom, h = i % 2 == 0 ? ROUND : -ROUND, v = i < 2 ? ROUND : -ROUND, k = .448f;
            path.reset();
            path.moveTo(x - h / ROUND, y - v / ROUND);
            path.lineTo(x + h, y - v / ROUND);
            path.lineTo(x + h, y);
            path.cubicTo(x + h * k, y, x, y + v * k, x, y + v);
            path.lineTo(x - h / ROUND, y + v);
            path.close();
            c.drawPath(path, paint);
        }
    }

    /** Where the row ends. */
    float end() { return edge[places]; }

    int at(float x) {
        for (int i = 0; i < places; i++) if (x >= edge[i] && x < edge[i + 1]) return what[i];
        return NONE;
    }

    private void put(int w, float width) {
        what[places++] = w;
        edge[places] = edge[places - 1] + width;
    }

    /** How wide the row is when all has come to rest. */
    float wide() {
        boolean apps = panes.apps() && opens;
        float w = SIGN - 10 + (apps ? NARROW : 0) + (tabs.isEmpty() ? 0 : WIDE * (tabs.size() + 1));
        for (Tab t : tabs) if (apps && t.window == panes.active) w += NARROW - 6;
        return w;
    }

    /** Draws the row from x on around the height y; returns where it ends. Without apps it is only the sign that opens one beside the map. */
    float row(Canvas c, Theme t, float x, float y) {
        places = 0;
        edge[0] = x - 10;
        put(back > .5f ? BACK : NONE, NARROW * back);
        icon(c, Icons.BACK, 32, t.ink, back, 0, y, t);
        put(home > .5f ? MAP : NONE, WIDE * home);
        plate(c, t, edge[1], edge[2], y, .10f * homeLit * home * open);
        if (map == null && home > 0) {
            map = AppIcon.map();
            map.setHasMipMap(true);
        }
        if (home > 0) picture(c, t, map, home, y);
        for (int i = 0; i < row.size() && places < what.length - 2; i++) {
            Place p = row.get(i);
            int n = tabs.indexOf(p.tab);
            float cross = p.cross * p.seen, l = edge[places];
            put(n >= 0 ? TAB + n : NONE, WIDE * p.seen);
            put(n >= 0 && cross > .5f ? CLOSE : NONE, (NARROW - 6) * cross);
            plate(c, t, l, edge[places], y, Mat.lerp(.10f, .16f, p.cross * many) * p.lit * p.seen * open);
            icon(c, Icons.CLOSE, 24, t.second, cross, -4, y, t);
            places--;
            if (p.tab.icon != null) picture(c, t, p.tab.icon, p.seen, y);
            places++;
        }
        put(SPLIT, SIGN);
        icon(c, Icons.SPLIT, 32, t.ink, 1, 0, y, t);
        return edge[places];
    }

    /** A sign in the last place, there so far. */
    private void icon(Canvas c, int icon, float size, int color, float a, float off, float y, Theme t) {
        if (a <= .01f) return;
        touched(c, t, y);
        icons.draw(c, icon, (edge[places - 1] + edge[places]) / 2 + off * a, y, size * Mat.lerp(.6f, 1, a), Theme.alpha(color, a * a));
    }

    private void picture(Canvas c, Theme t, Bitmap b, float a, float y) {
        if (a <= .01f || icons.outlines()) return;
        touched(c, t, y);
        float mid = (edge[places - 1] + edge[places]) / 2, k = Mat.lerp(.6f, 1, a) / 2;
        src.set(0, 0, b.getWidth(), b.getHeight());
        r.set(mid - ICON * k, y - HIGH * k, mid + ICON * k, y + HIGH * k);
        image.setAlpha(Math.round(255 * a * a));
        int save = Flip.back(c, r.left, r.right);
        c.drawBitmap(b, src, r, image);
        c.restoreToCount(save);
    }

    private void touched(Canvas c, Theme t, float y) {
        if (pressed != NONE && what[places - 1] == pressed) plate(c, t, edge[places - 1], edge[places], y, .10f);
    }

    private void plate(Canvas c, Theme t, float l, float r, float y, float a) {
        if (a <= .002f || r - l < 6 || icons.outlines()) return;
        this.r.set(l + 2, y - PILL / 2, r - 2, y + PILL / 2);
        fill.setColor(Theme.alpha(t.ink, t.night ? a * 1.4f : a));
        c.drawRoundRect(this.r, Theme.INNER, Theme.INNER, fill);
    }

    /** Speed and next turn behind the row while an app covers the whole screen; returns where they end. */
    float drive(Canvas c, CarState s, Theme t, float x, float y) {
        if (over <= .01f) return x;
        if (going > .01f) {
            float a = over * going, from = x;
            String v = Float.isNaN(s.kmh) ? "–" : String.valueOf(Math.round(Units.speed(s.kmh)));
            type(32, Theme.medium, Theme.alpha(t.ink, a));
            Flip.text(c, v, x, y + 32 * MIDDLE, text);
            x += text.measureText(v) + 6;
            type(19, Theme.regular, Theme.alpha(t.second, a));
            Flip.text(c, Units.speedName(), x, y + 32 * MIDDLE, text);
            x = Mat.lerp(from, x + text.measureText(Units.speedName()) + SPACE, a);
        }
        return turn(c, t, x, y, over * hidden);
    }

    /** The next turn; a: how clearly. */
    float turn(Canvas c, Theme t, float x, float y, float a) {
        if (a <= .01f || nav == null || nav.mode != NavState.DRIVING || nav.arrived) return x;
        icons.way(c, nav.turn, nav.exit, x + 18, y, 42, Theme.alpha(t.ink, a), Theme.alpha(t.faint, a));
        float from = x;
        x += 42;
        type(26, Theme.medium, Theme.alpha(t.ink, a));
        String far = Units.metres(nav.toTurn);
        Flip.text(c, far, x, y + 26 * MIDDLE, text);
        return Mat.lerp(from, x + text.measureText(far) + SPACE, a);
    }

    private void type(float size, android.graphics.Typeface face, int color) {
        text.setTextSize(size);
        text.setTypeface(face);
        icons.ink(text, size, color);
    }
}
