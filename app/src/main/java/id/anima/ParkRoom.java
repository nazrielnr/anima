package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.ViewOutlineProvider;

import java.util.ArrayList;
import java.util.List;

/**
 * Parking: the car from above with what its sensors feel at each side, the road around it from the cameras that have been laid on it, and one camera with lines
 * for the way the wheels are turned. The car is the one that is always there: Stage brings the view of it up over its roof, and this view lies over it. The one
 * camera takes all the rest of the screen, or a card above the car if the user likes to keep the map. Whatever the car does not have is left out: with sensors
 * only the map stays beside it, with a reverse camera only its picture fills the screen.
 */
@SuppressLint("ViewConstructor")
final class ParkRoom extends Room {
    /** By itself the one that is needed; and all from above, large. */
    private static final int AUTO = -1, ABOVE = EyeMath.COUNT;
    private static final String[] TAB = {"Depan", "Belakang", "Kiri", "Kanan", "360°"};
    /** A picture stands in its place as an app does: so far from its borders, and round at the corners. */
    private static final float FRAME = 5, ROUND = 9;
    /** So much longer than its own shape the place of a picture may be before it is no longer filled. */
    private static final float SPARE = 1.2f;
    /** So high is the row of buttons at the foot. */
    private static final float TABS = 76;
    /** How much of the lens' bend is taken out: with all of it the sides would be drawn out too far. */
    private static final float FLAT = .6f;
    private static final float[] MARK = {.5f, 1f, 2f, 3f};

    private final EyeView large, above;
    private final Stage stage;
    private final Runnable done;
    private final CarScene.Frame f;
    private final float[] q = new float[2];
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float[][] cm = new float[Park.SIDES][Park.EACH];
    private int chosen = AUTO, seen = EyeMath.REAR;
    private boolean wasReverse;
    /** Which camera is being laid on the road, or -1; and its values until the finger lets go. */
    private int laying = -1;
    /** Where the picture of the one camera has its place, as an app would; it fills that as far as its shape allows. */
    private float al, at, ar, ab;
    /** Where that picture is, and where the car's part, both on the screen; empty where there is none. */
    private float pl, pt, pr, pb, tl, tt, tr, tb;
    private float metre = 50, cx, cy, length = 4.26f, width = 1.82f;
    /** It is wanted; by the user, or by itself: then because of the reverse gear, or only because something is near. */
    boolean open;
    private boolean asked, backs;
    /** The one camera whose picture is large, also while it goes. */
    private int single = EyeMath.REAR;
    /** The one camera is to lie on a card above the car. */
    private boolean small;

    /** done: the user has seen enough. */
    ParkRoom(Context c, Theme theme, Host host, Stage stage, Runnable done) {
        super(c, theme, host);
        this.stage = stage;
        this.done = done;
        f = stage.frame;
        addView(above = new EyeView(c, EyeFeed.ABOVE), new LayoutParams(1, 1));
        addView(large = new EyeView(c, EyeMath.REAR), new LayoutParams(1, 1));
        above.setVisibility(GONE);
        large.setVisibility(GONE);
        large.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), (small ? 14 : ROUND) * Theme.scale); }
        });
        large.setClipToOutline(true);
        for (float[] a : cm) java.util.Arrays.fill(a, Float.NaN);
        given = theme;
    }

    /** byUser: not because of the reverse gear or something near. */
    void open(boolean byUser) {
        if (!open) {
            chosen = AUTO;
            backs = false;
            pulled = -1;
        }
        open = true;
        asked |= byUser;
        look();
    }

    void close() {
        open = asked = false;
        laying = -1;
        look();
    }

    /** What the user has made of the edge, or -1: Stage.BESIDE or ALL. */
    private int pulled = -1;

    /** The user has let the edge go: to is where. */
    void sized(int to) {
        if (!open) return;
        if (stage.film == Stage.NO_FILM) {
            if (seen == ABOVE && to != Stage.HOME) chosen = AUTO; // the one camera again
            else if (seen != ABOVE && to != Stage.BOTH) done.run();
        } else if (to != Stage.HOME) pulled = to == Stage.MAP ? Stage.ALL : Stage.BESIDE;
        else if (Eyes.laid() > 0) chosen = ABOVE;
        else done.run();
        if (open) look();
    }

    /** The one camera lies on the card above the car. */
    boolean carded() { return open && small; }

    /** Tells the stage what has to be seen, whenever something about the car or the settings has changed. */
    void look() {
        if (!open) {
            stage.film = Stage.NO_FILM;
            stage.fixed = false;
            if (stage.look == Stage.ABOVE) stage.look(Stage.PLAIN, false);
            return;
        }
        CarState s = host.state();
        backs |= s.reverse;
        int eye = seen = eye(s);
        if (eye >= 0 && eye != ABOVE) single = eye;
        boolean around = Eyes.laid() > 0 || Park.known(s) || laying >= 0, pictures = asked || backs || laying >= 0, all = eye == ABOVE, one = pictures && eye >= 0 && !all;
        small = one && laying < 0 && Prefs.text(getContext(), Prefs.PARK_VIEW, "full").equals("card");
        stage.film = !one || small ? Stage.NO_FILM : laying >= 0 ? Stage.BESIDE : pulled >= 0 ? pulled : around ? Stage.BESIDE : Stage.ALL;
        stage.fixed = laying >= 0;
        if (small) TurnCard.coarse(stage, getContext(), eye, 1);
        if (around || !small) stage.look(Stage.ABOVE, all);
        else if (stage.look != Stage.PLAIN) stage.look(Stage.PLAIN, false);
        stage.foot = all ? 74 : 0;
        invalidate();
    }

    /** What is seen of it goes with the stage. */
    void step(boolean moves) {
        boolean there = open || stage.filmed > 0 || f.above > 0;
        if ((getVisibility() == VISIBLE) != there) setVisibility(there ? VISIBLE : GONE);
        if (there && moves) invalidate();
    }

    /** Pictures of cameras are looked at on a dark ground, also by day. */
    private final Theme dark = Theme.dark();
    private Theme given;

    @Override void setTheme(Theme t) {
        given = t;
        super.setTheme(t);
    }

    /** Lays the four points of this camera on the road; -1: done. */
    void lay(int eye) {
        laying = eye;
        chosen = AUTO;
        look();
        host.wake();
    }

    @Override boolean back() {
        if (laying < 0) return false;
        lay(-1);
        return true;
    }

    /** The one that is large now. */
    private int eye(CarState s) {
        if (laying >= 0) return laying;
        Eyes.Eye[] all = Eyes.now;
        if (s.reverse != wasReverse) chosen = AUTO; // another way, another view
        wasReverse = s.reverse;
        if (chosen == ABOVE && Eyes.laid() > 0) return ABOVE;
        if (chosen >= 0 && chosen < all.length && all[chosen] != null) return chosen;
        int[] order = s.reverse ? new int[]{EyeMath.REAR, EyeMath.FRONT} : s.leftLit && !s.rightLit ? new int[]{EyeMath.LEFT, EyeMath.FRONT, EyeMath.REAR} : s.rightLit && !s.leftLit ? new int[]{EyeMath.RIGHT, EyeMath.FRONT, EyeMath.REAR}
                : s.lever == CarState.AHEAD ? new int[]{EyeMath.FRONT, EyeMath.REAR} : new int[]{EyeMath.REAR, EyeMath.FRONT};
        for (int i : order) if (all[i] != null) return i;
        for (int i = 0; i < all.length; i++) if (all[i] != null) return i;
        return -1;
    }

    /** A finger on the pictures or on the car from above is for this view; the map beside it stays as it is. */
    @Override boolean takes(float x, float y) {
        if (!open) return false;
        return laying >= 0 || onSpot(x, y) || stage.film != Stage.NO_FILM && x >= al && x < ar && y >= at && y < ab || stage.look == Stage.ABOVE && x >= tl && x < tr && y >= tt && y < tb;
    }

    // ---- the picture

    @Override protected void paint(Canvas c, float w, float h) {
        if (f.width == 0) return;
        theme = stage.dimmed > .5f ? dark : given;
        length = CarCamera.length();
        width = CarCamera.breadth();
        Eyes.fit(length, width);
        if (laying >= 0) stage.foot = w < 620 ? 196 : w < 860 ? 173 : 150;
        boolean film = stage.filmed > 0 && !small, card = small && stage.peeks > 0, picture = film || card, tall = f.tall;
        float foot = laying >= 0 ? h - stage.foot : h, end = tall ? f.deep : f.left + f.slip;
        if (card) {
            pl = stage.card[0];
            pt = stage.card[1];
            pr = pl + stage.card[2];
            pb = pt + stage.card[3];
        } else if (film && tall) {
            float room = Math.max(end, stage.line());
            pl = FRAME;
            pr = w - FRAME;
            pb = f.bar + end - FRAME;
            pt = pb - room + 2 * FRAME;
        } else if (film) {
            pr = end - FRAME;
            pl = pr - f.room + 2 * FRAME;
            pt = f.bar;
            pb = foot - FRAME;
        } else pl = pt = pr = pb = 0;
        if (f.flip) {
            float l = pl;
            pl = w - pr;
            pr = w - l;
        }
        float from = tall ? 0 : f.left;
        tl = f.flip ? 0 : from;
        tr = f.flip ? w - from : w;
        tt = f.inset;
        tb = foot;
        if (film) { // the ground on which it stands hides the map
            fill.setColor(Theme.alpha(GuestPainter.ground(true), Mat.smooth(stage.filmed)));
            if (tall) c.drawRect(0, 0, w, f.bar + end, fill);
            else c.drawRect(f.flip ? w - end : 0, 0, f.flip ? w : end, h, fill);
        }
        al = pl;
        at = pt;
        ar = pr;
        ab = pb;
        if (film) { // only so much of it is cut off; for the rest there is ground beside it
            float shape = EyeFeed.get(getContext()).measure(single)[0], wide = pr - pl, high = pb - pt, x = (wide - Math.min(wide, high * shape * SPARE)) / 2, y = high - Math.min(high, wide * SPARE / shape);
            pl += x;
            pr -= x;
            float below = y < TABS || laying >= 0 ? y / 2 : TABS + (y - TABS) / 2; // the row of buttons lies in the picture or below it, never on its edge
            pt += y - below;
            pb -= below;
        }
        set(large, picture, 0, pt, pr - pl, pb); // it slides without being laid out anew
        large.setTranslationX(pl * Theme.scale);
        if (picture) {
            float in = card ? 1 : Mat.smooth(stage.filmed);
            large.setAlpha(in);
            large.setTranslationY(card ? -(1 - Mat.smooth(stage.peeks)) * (pb - pt + 16) * Theme.scale : 0);
            if (rounded != small) {
                rounded = small;
                large.invalidateOutline();
            }
            large.look(single);
            large.part(0, 1, laying >= 0 ? 0 : FLAT);
            if (!EyeFeed.get(getContext()).live(single)) {
                fill.setColor(Theme.alpha(0xff0b0d10, in));
                if (card) {
                    r.set(pl, pt, pr, pb);
                    r.offset(0, large.getTranslationY() / Theme.scale);
                    c.drawRoundRect(r, 14, 14, fill);
                } else {
                    r.set(pl, pt, pr, pb);
                    c.drawRoundRect(r, ROUND, ROUND, fill);
                }
                type(19, false, Theme.alpha(0xffa7adb8, in), Paint.Align.CENTER);
                String why = EyeFeed.get(getContext()).trouble;
                c.drawText(fit(Lang.t(why == null ? "Menunggu gambar kamera…" : why), pr - pl - 40), (pl + pr) / 2, (pt + pb) / 2 + 6, text);
            }
        }
        if (laying >= 0) {
            fill.setColor(GuestPainter.ground(true));
            c.drawRect(0, foot, w, h, fill);
        }
        metre = f.metre;
        cx = f.flip ? w - f.midX : f.midX;
        cy = f.inset + f.midY;
        boolean road = Eyes.laid() > 0 && f.above > .1f; // opened before it is seen
        set(above, road, 0, 0, w, h);
        if (road) {
            float k = Theme.scale;
            above.setAlpha(there());
            above.lay(cx * k, cy * k, metre * k, length, width);
            seenAt.set(Math.round(tl * k), f.tall ? Math.round(tt * k) : 0, Math.round(tr * k), Math.round(tb * k));
            above.setClipBounds(seenAt);
        }
    }

    private final android.graphics.Rect seenAt = new android.graphics.Rect();
    private boolean rounded;

    /** The car has come to stand so that what lies around it fits. */
    private float there() { return Mat.smooth(stage.around); }

    private void set(EyeView v, boolean on, float l, float t, float r, float b) {
        int to = on ? VISIBLE : GONE;
        if (v.getVisibility() != to) post(() -> v.setVisibility(to));
        if (on) put(v, l, t, r, b);
    }

    @Override protected void over(Canvas c, float w, float h) {
        if (f.width == 0) return;
        CarState s = host.state();
        boolean picture = pr > pl && large.getVisibility() == VISIBLE;
        if (picture && !small) {
            int layer = stage.filmed < 1 ? c.saveLayerAlpha(null, Math.round(255 * Mat.smooth(stage.filmed))) : c.save();
            film(c, s);
            if (laying < 0 && seen != ABOVE) tabs(c, w, h);
            c.restoreToCount(layer);
        } else if (picture) {
            c.save();
            c.clipRect(0, f.tall ? f.bar + f.deep : f.bar, w, h);
            c.translate(0, large.getTranslationY() / Theme.scale);
            film(c, s);
            c.restore();
        }
        float a = there();
        if (a > 0 && f.above > 0) {
            int layer = a < 1 ? c.saveLayerAlpha(null, Math.round(255 * a)) : c.save();
            feel(c, s);
            if (laying >= 0) corners(c);
            else if (seen == ABOVE) tabs(c, w, h);
            else if (!Eyes.any() && !Park.known(s)) nothing(c);
            c.restoreToCount(layer);
        }
        if (open && laying < 0 && stage.film == Stage.NO_FILM && seen != ABOVE) { // nothing else here to close it with
            float x = f.flip ? tr - 62 : tl + 18, y = tt + 14;
            button(c, x, y, x + 44, y + 44, Icons.CLOSE, null, false, done);
        }
        if (laying >= 0) layer(c, w, h);
    }

    /** What is written into the picture of the one camera. */
    private void film(Canvas c, CarState s) {
        if (laying >= 0) {
            handles(c);
            return;
        }
        if (single <= EyeMath.REAR) way(c, s);
        type(18, true, 0xffffffff, Paint.Align.LEFT);
        text.setShadowLayer(4, 0, 1, 0xc0000000);
        c.drawText(Lang.t(Eyes.NAME[single]), pl + 20, pt + 34, text);
        text.clearShadowLayer();
    }

    /** All cameras side by side, and the way out. */
    private void tabs(Canvas c, float w, float h) {
        List<Integer> all = new ArrayList<>();
        for (int i : new int[]{EyeMath.REAR, EyeMath.FRONT, EyeMath.LEFT, EyeMath.RIGHT}) if (Eyes.now[i] != null) all.add(i);
        if (Eyes.laid() > 0) all.add(ABOVE);
        String[] word = new String[all.size()];
        for (int i = 0; i < word.length; i++) word[i] = Lang.t(TAB[all.get(i)]);
        float from = seen == ABOVE ? 0 : al, to = seen == ABOVE ? w : ar, foot = seen == ABOVE ? h : ab - pb < TABS ? pb : pb + TABS;
        float room = word.length < 2 ? 0 : Math.min(to - from - 2 * PAD - 54, word.length * 116), left = (from + to - room - 54) / 2;
        if (room > 0) choice(c, left, foot - 62, left + room, foot - 18, word, all.indexOf(seen), i -> {
            chosen = all.get(i);
            look();
            host.wake();
        });
        button(c, left + room + 8, foot - 62, left + room + 54, foot - 18, Icons.CLOSE, null, false, done);
    }

    private void nothing(Canvas c) {
        type(19, false, theme.second, Paint.Align.CENTER);
        float mid = (tl + tr) / 2, half = Math.min(230, (tr - tl) / 2 - PAD);
        c.drawText(fit(Lang.t("Belum ada kamera atau sensor parkir"), tr - tl - 2 * PAD), mid, tb - 96, text);
        button(c, mid - half, tb - 76, mid - 6, tb - 22, Icons.CAMERA, Lang.t("Atur kamera"), false, () -> host.settings(SettingsView.CAMERA));
        button(c, mid + 6, tb - 76, mid + half, tb - 22, Icons.WAVE, Lang.t("Petakan sensor"), false, () -> host.settings(SettingsView.SENSORS));
    }

    // ---- what the sensors feel

    /** A place around the car: side as in Park, u from 0 to 1 along it in Park's order, away metres from the bumper. Out: metres, right and ahead. */
    private void around(int side, float u, float away, float[] out) {
        boolean end = side < Park.LEFT;
        float broad = end ? width / 2 : length / 2, deep = end ? length / 2 : width / 2, round = .5f, straight = 2 * (broad - round), turn = round * (float) Math.PI / 4, all = straight + 2 * turn, d = u * all;
        float x, y, nx, ny; // x along the side, y away from the car
        if (d < turn || d > all - turn) {
            double a = d < turn ? Math.PI / 4 * (1 - d / turn) : -Math.PI / 4 * (1 - (all - d) / turn);
            nx = (float) -Math.sin(a);
            ny = (float) Math.cos(a);
            x = (a > 0 ? -1 : 1) * (broad - round) + nx * round;
            y = deep - round + ny * round;
        } else {
            nx = 0;
            ny = 1;
            x = -broad + round + d - turn;
            y = deep;
        }
        x += nx * away;
        y += ny * away;
        out[0] = side == Park.LEFT ? -y : side == Park.RIGHT ? y : x;
        out[1] = side == Park.FRONT ? y : side == Park.REAR ? -y : -x;
    }

    private void feel(Canvas c, CarState s) {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        float wide = Math.max(4, metre * .11f);
        for (int side = 0; side < Park.SIDES; side++) {
            float least = Float.NaN;
            int which = 0;
            for (int i = 0; i < Park.EACH; i++) {
                float v = Park.at(s, side, i);
                if (Float.isNaN(v)) {
                    cm[side][i] = Float.NaN;
                    continue;
                }
                v = Math.min(v, Park.FAR);
                float was = cm[side][i];
                cm[side][i] = Float.isNaN(was) || Math.abs(was - v) < 1 ? v : was + (v - was) * .3f;
                if (cm[side][i] != v) postInvalidateOnAnimation();
                int level = Park.level(v);
                float away = .16f + cm[side][i] / 100;
                path.reset();
                for (int k = 0; k <= 10; k++) {
                    around(side, (i + .06f + .88f * k / 10) / Park.EACH, away, q);
                    float x = cx + q[0] * metre, y = cy - q[1] * metre;
                    if (k == 0) path.moveTo(x, y);
                    else path.lineTo(x, y);
                }
                line.setStrokeWidth(level == 0 ? wide * .6f : wide);
                line.setColor(level == 0 ? Theme.alpha(theme.ink, .22f) : level == 1 ? theme.second : level == 2 ? theme.amber : theme.red);
                c.drawPath(path, line);
                if (level > 0 && !(least <= v)) {
                    least = v;
                    which = i;
                }
            }
            if (Float.isNaN(least) || laying >= 0) continue;
            around(side, (which + .5f) / Park.EACH, .16f + Park.FAR / 100 + (side < Park.LEFT ? 26 : 40) / metre, q); // outside of all of them
            String word = Park.level(least) == 3 ? Lang.t("STOP") : Math.round(Units.miles ? least / 2.54f : least) + (Units.miles ? " in" : " cm");
            type(20, true, Park.level(least) == 3 ? theme.red : Park.level(least) == 2 ? theme.amber : theme.ink, Paint.Align.CENTER);
            float half = text.measureText(word) / 2 + 9, x = Mat.clamp(cx + q[0] * metre, tl + half + 4, tr - half - 4), y = Mat.clamp(cy - q[1] * metre, tt + 20, tb - 18);
            r.set(x - half, y - 16, x + half, y + 16);
            fill.setColor(theme.night ? 0xd0101217 : 0xe6ffffff);
            c.drawRoundRect(r, 7, 7, fill);
            c.drawText(word, x, y + 7, text);
        }
        line.setStrokeCap(Paint.Cap.BUTT);
    }

    // ---- the way of the wheels in the picture of one camera

    private boolean on(float x, float y, float[] h, Eyes.Eye e, float aspect, float want, float flat) {
        if (!EyeMath.see(h, x, y, aspect, e.bend, q) || !EyeMath.shown(q[0], q[1], aspect, e.bend, flat, want, q)) return false;
        q[0] = Mat.lerp(pl, pr, q[0]);
        q[1] = Mat.lerp(pt, pb, q[1]);
        return true;
    }

    private void way(Canvas c, CarState s) {
        Eyes.Eye e = Eyes.now[single];
        if (e == null || !EyeFeed.get(getContext()).live(single)) return;
        boolean rear = single == EyeMath.REAR;
        if (rear != s.reverse && s.lever != CarState.UNKNOWN) return; // it does not go there
        float aspect = EyeFeed.get(getContext()).aspects[single], want = (pr - pl) / (pb - pt);
        float[] spots = e.spots != null ? e.spots : EyeMath.usual(single, length, width, aspect, e.bend), h = EyeMath.road(single, spots, aspect, e.bend, length, width), g = new float[2];
        if (h == null) return;
        c.save();
        c.clipRect(pl, pt, pr, pb);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(4);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setShadowLayer(3, 0, 0, 0x90000000);
        for (int part = 0; part < MARK.length; part++) {
            float from = part == 0 ? .25f : MARK[part - 1], to = MARK[part];
            line.setColor(part == 0 ? theme.red : part == 1 ? theme.amber : 0xffeef1f5);
            for (int side = -1; side <= 1; side += 2) {
                path.reset();
                boolean begun = false;
                for (int k = 0; k <= 8; k++) {
                    EyeMath.path(rear, side, Mat.lerp(from, to, k / 8f), s.steering, length, width, g);
                    if (!on(g[0], g[1], h, e, aspect, want, FLAT)) continue;
                    if (begun) path.lineTo(q[0], q[1]);
                    else path.moveTo(q[0], q[1]);
                    begun = true;
                }
                c.drawPath(path, line);
            }
            path.reset(); // and across at each mark
            boolean begun = false;
            for (int k = 0; k <= 8; k++) {
                EyeMath.path(rear, k / 4f - 1, to, s.steering, length, width, g);
                if (!on(g[0], g[1], h, e, aspect, want, FLAT)) continue;
                if (begun) path.lineTo(q[0], q[1]);
                else path.moveTo(q[0], q[1]);
                begun = true;
            }
            c.drawPath(path, line);
        }
        line.clearShadowLayer();
        c.restore();
    }

    // ---- laying a camera on the road

    private float[] spots(Eyes.Eye e) { return e.spots != null ? e.spots : EyeMath.usual(laying, length, width, EyeFeed.get(getContext()).aspects[laying], e.bend); }

    private void change(Eyes.Eye to, boolean keep) {
        Eyes.Eye[] all = Eyes.now.clone();
        all[laying] = to;
        Eyes.now = all;
        if (keep) host.eyes(all);
        invalidate();
    }

    private void handles(Canvas c) {
        Eyes.Eye e = Eyes.now[laying];
        if (e == null) return;
        float aspect = EyeFeed.get(getContext()).aspects[laying], want = (pr - pl) / (pb - pt);
        float[] p = spots(e), x = new float[4], y = new float[4];
        for (int i = 0; i < 4; i++) {
            EyeMath.shown(p[2 * i], p[2 * i + 1], aspect, e.bend, 0, want, q);
            x[i] = Mat.lerp(pl, pr, q[0]);
            y[i] = Mat.lerp(pt, pb, q[1]);
        }
        boolean right = EyeMath.road(laying, p, aspect, e.bend, length, width) != null;
        c.save();
        c.clipRect(pl, pt, pr, pb);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.5f);
        line.setColor(right ? theme.blue : theme.red);
        for (int i = 0; i < 4; i++) c.drawLine(x[i], y[i], x[(i + 1) % 4], y[(i + 1) % 4], line);
        c.restore();
        for (int i = 0; i < 4; i++) {
            int n = i;
            float hx = Mat.clamp(x[i], pl + 20, pr - 20), hy = Mat.clamp(y[i], pt + 20, pb - 20);
            boolean held = pull(hx - 34, hy - 34, hx + 34, hy + 34, (fx, fy, let) -> {
                Eyes.Eye now = Eyes.now[laying < 0 ? 0 : laying];
                if (laying < 0 || now == null) return;
                float[] to = spots(now).clone();
                EyeMath.take((Mat.clamp(fx, pl, pr) - pl) / (pr - pl), (Mat.clamp(fy, pt, pb) - pt) / (pb - pt), aspect, now.bend, 0, want, q);
                to[2 * n] = q[0];
                to[2 * n + 1] = q[1];
                change(now.spots(to), let);
            });
            fill.setColor(held ? theme.blue : 0xf2ffffff);
            c.drawCircle(hx, hy, held ? 20 : 17, fill);
            type(18, true, held ? 0xffffffff : 0xff14171c, Paint.Align.CENTER);
            c.drawText("ABCD".substring(i, i + 1), hx, hy + 6.5f, text);
        }
    }

    private void corners(Canvas c) {
        float[] g = EyeMath.corners(laying, length, width);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2);
        line.setColor(theme.blue);
        for (int i = 0; i < 4; i++) {
            int k = (i + 1) % 4;
            c.drawLine(cx + g[2 * i] * metre, cy - g[2 * i + 1] * metre, cx + g[2 * k] * metre, cy - g[2 * k + 1] * metre, line);
        }
        for (int i = 0; i < 4; i++) {
            float x = cx + g[2 * i] * metre, y = cy - g[2 * i + 1] * metre;
            fill.setColor(theme.blue);
            c.drawCircle(x, y, 13, fill);
            type(15, true, 0xffffffff, Paint.Align.CENTER);
            c.drawText("ABCD".substring(i, i + 1), x, y + 5.5f, text);
        }
    }

    /** What the user has to do, in as many lines as it takes. */
    private List<String> told(String all, float wide) {
        List<String> lines = new ArrayList<>();
        type(17, false, theme.second, Paint.Align.LEFT);
        String now = "";
        for (String word : all.split(" ")) {
            String more = now.isEmpty() ? word : now + " " + word;
            if (!now.isEmpty() && text.measureText(more) > wide) {
                lines.add(now);
                now = word;
            } else now = more;
        }
        lines.add(now);
        return lines;
    }

    private void layer(Canvas c, float w, float h) {
        Eyes.Eye e = Eyes.now[laying];
        if (e == null) return;
        type(17, false, theme.second, Paint.Align.LEFT);
        boolean side = laying >= EyeMath.LEFT;
        String size = side ? "3 x 2 m" : "2,5 x 2 m";
        List<String> told = told(Lang.f("Taruh empat benda di tanah: persegi %s, 40 cm dari mobil. Geser A sampai D ke benda itu.", size), w - 2 * PAD);
        for (int i = 0; i < told.size(); i++) c.drawText(told.get(i), PAD, h - 122 - 23 * (told.size() - 1 - i), text);
        float half = w * .5f;
        c.drawText(Lang.t("Lengkung lensa"), PAD, h - 88, text);
        slider(c, PAD, half - 10, h - 56, e.bend, (part, let) -> {
            Eyes.Eye now = Eyes.now[laying < 0 ? 0 : laying];
            if (laying >= 0 && now != null) change(now.bend(part), let);
        });
        float each = (w - PAD - half - 20) / 2;
        button(c, half + 10, h - 84, half + 10 + each, h - 28, -1, Lang.t("Ulang"), false, () -> {
            Eyes.Eye now = Eyes.now[laying];
            if (now != null) change(now.bend(Eyes.BEND).spots(null), true);
        });
        button(c, half + 20 + each, h - 84, w - PAD, h - 28, -1, Lang.t("Selesai"), true, () -> {
            Eyes.Eye now = Eyes.now[laying];
            if (now != null && now.spots == null) change(now.spots(spots(now)), true);
            done.run();
        });
    }
}
