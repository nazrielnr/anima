package id.anima;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The picture of the turn ahead: the real junction in perspective with the way through it, over it the road
 * sign with what is really written there, below it the lanes. Road, sign and car come nearer together, by one
 * measure that never stands still while the car moves.
 */
final class JunctionPainter {
    static final float WIDE = 432, WITH_SIGN = 234, PLAIN = 138;
    /** How much higher the picture is on a map over the whole screen, and how far it is on the way there, 0 to 1. NavView moves it. */
    private static final float MORE = 116, MORE_SIGN = 96;
    static float large;
    private static final float ROUND = 8, NEAR = 4, LANE_BAR = 52, UNDER_SIGN = 118, SKY = 8, HAZE = 30;
    /**
     * Parts of the picture's height: the turn below the upper end of the land, and the real horizon above it. The land
     * ends in haze long before the horizon, so the streets fill the picture up to there. STEEP: how much of a length ahead is seen.
     */
    private static final float TURN = .56f, RISE = .4f, RISE_SIGN = .2f, STEEP = .56f;
    /** Pixels per metre at the turn: far away, close to it. */
    private static final float SMALL = 2.7f, LARGE = 4.3f;

    /** Colours: sky above and at the horizon, ground there and in front, road, its edge, marks. */
    private static final int[] NIGHT = {0xff08090b, 0xff1a1d24, 0xff121419, 0xff0c0d10, 0xff2c313a, 0xff747a85, 0xffabb1bc},
            DAY = {0xffa9cbea, 0xffe4eef6, 0xffd3dfd2, 0xffc3d3c2, 0xff7f8a97, 0xfff4f7fa, 0xffffffff};
    private static final int GREEN = 0xff0b7a4b, GREEN_FAR = 0xff2d5a48, WHITE = 0xffffffff;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final Icons icons;
    private Shader sky, ground, haze;
    private boolean shadersNight;
    private float shadersFor = -1;
    /** The camera: metres behind the turn, pixels per metre at a distance of one metre, to the side and below the horizon. */
    private float back, wide, low, horizon;
    /** Where the land ends in the picture, and how far above that the horizon is, as a part of the height. */
    private float top, rise;
    /**
     * The signs as a picture, because letters drawn anew at every size tremble while they grow. In the size of the
     * screen's pixels: from a finer one every edge would stand still for half a pixel and then jump.
     */
    private static final int SIGNS = 160;
    private final Paint pixels = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect whole = new Rect(0, 0, (int) WIDE, SIGNS);
    private Bitmap signs;
    private Route.Step signsFor;
    /** Country.changes when they were painted: another country writes and colours them in its own way. */
    private int signsIn;
    /** Where a place on the road is: x, y, its direction, and its height. */
    private final float[] spot = new float[5];

    JunctionPainter(Icons icons) {
        this.icons = icons;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    static boolean signed(Route.Step s) { return s.sign != null || exit(s) != null; }

    /** What the driver knows an exit by: "Brebes Barat", "409", or null. */
    private static String exit(Route.Step s) {
        if (!s.onto.link || s.from.size != Route.Way.MOTORWAY) return null;
        String name = s.exitName == null ? null : s.exitName.replaceFirst("^(Simpang Susun|Exit|Gerbang Tol) ", "");
        return name != null && s.exitNumber != null ? name + "  " + s.exitNumber : name != null ? name : s.exitNumber;
    }

    static float height(Route.Step s) { return (signed(s) ? WITH_SIGN + MORE_SIGN * large : PLAIN + MORE * large) + (painted(s) ? LANE_BAR + 8 : 0); }

    /** Whether the arrows on the lanes are known and one of them fits the turn. */
    private static boolean painted(Route.Step s) { return s.lanes != null && Signs.right(s.lanes, s.turn) != null; }

    /** With its upper left corner at 0, 0. far: metres to the turn. */
    void draw(Canvas c, Junction j, Route.Step s, float far, Theme t) {
        int[] k = t.night ? NIGHT : DAY;
        float h = height(s), road = h - (painted(s) ? LANE_BAR + 8 : 0);
        top = signed(s) ? UNDER_SIGN : SKY;
        rise = signed(s) ? RISE_SIGN : RISE;
        if (shadersFor != h || shadersNight != t.night) {
            shadersFor = h;
            shadersNight = t.night;
            sky = new LinearGradient(0, 0, 0, top, k[0], k[1], Shader.TileMode.CLAMP);
            ground = new LinearGradient(0, top, 0, road, k[2], k[3], Shader.TileMode.CLAMP);
            haze = new LinearGradient(0, top, 0, top + haze(), k[1], k[1] & 0xffffff, Shader.TileMode.CLAMP);
        }
        // From far away the picture shows more of the road, at the turn little more than the turn: slowly at first, then faster.
        float zoom = 1 - (float) Math.exp(-Math.max(0, far) / (220 * j.scale));
        camera(j, zoom, road - top);

        c.save();
        c.clipRect(0, 0, WIDE, h);
        shade(sky);
        c.drawRect(0, 0, WIDE, top + 1, fill);
        shade(ground);
        c.drawRect(0, top, WIDE, h, fill);
        shade(null);
        c.save();
        c.clipRect(0, top, WIDE, h);
        // First every road a little wider in the colour of its edge, then all the surfaces: so the edges stop at the
        // junction. What is far from the way fades into the ground; the clearer parts lie over the fainter ones.
        boolean bridges = false, on = false;
        for (Junction.Road a : j.roads) bridges |= highest(a) > LOW;
        for (int i = 0; i < j.line.size(); i++) on |= j.line.up[i] > LOW && j.line.at[i] < j.end + 8;
        high = false;
        surfaces(c, j, k, 1);
        for (Junction.Road a : j.roads) marks(c, j, a, k[6], t.night);
        if (bridges) shadows(c, j);
        // A flyover that the way leads over is a part of the road; one that it passes under must not hide it.
        if (bridges && on) flyovers(c, j, k, t.night, 1);
        // The far end goes into the haze, but never the way.
        shade(haze);
        c.drawRect(0, top, WIDE, top + haze(), fill);
        shade(null);
        way(c, j, t, 1);
        if (bridges && !on) { // one sees through it where to go
            flyovers(c, j, k, t.night, .62f);
            way(c, j, t, .7f);
        }
        head(c, j, t);
        car(c, j, far, road, zoom, t);
        c.restore();
        if (signed(s)) signs(c, s, zoom);
        if (painted(s)) lanes(c, s, h, t);
        c.restore();
        corners(c, h, t);
    }

    private void camera(Junction j, float zoom, float high) {
        float metre = Mat.lerp(LARGE, SMALL, zoom) * (1 + .4f * large) / (1 + (j.scale - 1) * .25f);
        horizon = top - rise * high;
        back = behind(high, metre, rise);
        wide = metre * back;
        low = (TURN + rise) * high * back;
    }

    /** How far down the haze reaches: more in the large picture, where otherwise one sees the streets' ends. */
    private float haze() { return HAZE + (rise > RISE_SIGN ? 40 : 12) * large; }

    /** Metres from the camera to the turn. */
    private static float behind(float high, float metre, float rise) { return (TURN + rise) * high / (STEEP * metre); }

    /** Whether a place can be seen shortly before the turn. */
    static boolean seen(Junction j, Route.Step s, float x, float y, float up) {
        float rise = signed(s) ? RISE_SIGN : RISE, high = signed(s) ? WITH_SIGN - UNDER_SIGN : PLAIN - SKY, metre = Mat.lerp(LARGE, SMALL, .15f) / (1 + (j.scale - 1) * .25f), back = behind(high, metre, rise), depth = y + back;
        float down = ((TURN + rise) * high - up * metre) * back / depth - rise * high;
        return depth > 0 && down < .85f * high && down > HAZE / 2 && Math.abs(metre * back * x / depth) < WIDE / 2 - 6;
    }

    private void shade(Shader s) {
        fill.setShader(s);
        fill.setColor(0xffffffff);
    }

    /** Metres in front of the camera. */
    private float depth(float y) { return y + back; }

    private float sx(float x, float y) { return WIDE / 2 + wide * x / depth(y); }
    private float sy(float y) { return sy(y, 0); }
    private float sy(float y, float up) { return horizon + (low - up * wide) / depth(y); }

    /** A band along a road between two distances from the turn, off: its middle beside the road's middle. */
    private void strip(Canvas c, Junction.Road a, float off, float half, float from, float to, int color) {
        fill.setColor(color);
        // A road can leave the picture and come back: every part by itself.
        for (int i = 0; i < a.size(); ) {
            path.reset();
            i = band(a, i, off, half, from, to);
            c.drawPath(path, fill);
        }
    }

    /** From this height on a road is a bridge in the picture. */
    private static final float LOW = .35f;
    /** Which parts of the roads are being drawn: those on the ground, or those above it. flat: on the ground below them. */
    private boolean high, flat;

    private static float highest(Junction.Road a) {
        float h = 0;
        for (float v : a.up) h = Math.max(h, v);
        return h;
    }

    private void surfaces(Canvas c, Junction j, int[] k, float solid) {
        for (int surface = 0; surface < 2; surface++) for (int clear = 1; clear <= Junction.CLEAR; clear++) {
            float more = surface == 0 ? .45f : 0, part = clear / (float) Junction.CLEAR;
            int color = high ? Theme.alpha(k[5 - surface], part * solid) : mix(k[3], k[5 - surface], part);
            for (Junction.Road a : j.roads) surface(c, a, a.width / 2 + more, clear, color);
            discs(c, j, more, color, clear);
        }
    }

    private void shadows(Canvas c, Junction j) {
        high = flat = true;
        for (int clear = 1; clear <= Junction.CLEAR; clear++) for (Junction.Road a : j.roads) surface(c, a, a.width / 2 + .6f, clear, Theme.alpha(0xff000000, .42f * clear / Junction.CLEAR));
        high = flat = false;
    }

    /** What stands above the ground: pillars, the side of the deck, the road on it, and its rail. */
    private void flyovers(Canvas c, Junction j, int[] k, boolean night, float solid) {
        int pillar = night ? 0xff23272f : 0xffa3abb5, side = night ? 0xff1a1d23 : 0xff8b95a1, rail = night ? 0xff5d6470 : 0xffe4e9ee;
        high = true;
        for (Junction.Road a : j.roads) if (highest(a) > LOW) {
            float next = a.at[0] + 6;
            for (int i = 0; i < a.size(); i++) {
                if (a.at[i] < next) continue;
                next = a.at[i] + 17;
                float x = a.xy[2 * i], y = a.xy[2 * i + 1], w = Math.min(1.1f, a.width * .16f);
                if (a.up[i] < Junction.HIGH * .7f || a.clear[i] < 3 || depth(y) < NEAR + 2) continue;
                fill.setColor(Theme.alpha(pillar, solid * a.clear[i] / Junction.CLEAR));
                c.drawRect(sx(x - w, y), sy(y, a.up[i] - 1), sx(x + w, y), sy(y), fill);
            }
            for (int out = -1; out < 2; out += 2) wall(c, a, out * (a.width / 2 + .45f), -1.3f, .1f, side, solid);
        }
        surfaces(c, j, k, solid);
        for (Junction.Road a : j.roads) if (highest(a) > LOW) {
            marks(c, j, a, k[6], night);
            for (int out = -1; out < 2; out += 2) wall(c, a, out * (a.width / 2 + .3f), 0, .95f, rail, solid * .8f);
        }
        high = false;
    }

    /** An upright band along a road that is above the ground, between two heights over its surface. */
    private void wall(Canvas c, Junction.Road a, float off, float from, float to, int color, float solid) {
        for (int i = 0; i < a.size() - 1; i++) {
            if (a.up[i] <= LOW || a.clear[i] == 0) continue;
            int first = i, clear = a.clear[i];
            while (i < a.size() - 1 && a.up[i + 1] > LOW && a.clear[i + 1] == clear) i++;
            int last = Math.min(a.size() - 1, i + 1);
            path.reset();
            boolean any = false;
            for (int way = 0; way < 2; way++) for (int n = first; n <= last; n++) {
                int q = way == 0 ? n : first + last - n;
                float x = a.xy[2 * q] + a.dir[2 * q + 1] * off, y = Math.max(NEAR - back, a.xy[2 * q + 1] - a.dir[2 * q] * off);
                float v = sy(y, Math.max(0, a.up[q] + (way == 0 ? from : to) * Math.min(1, a.up[q] / 1.5f)));
                if (any) path.lineTo(sx(x, y), v);
                else path.moveTo(sx(x, y), v);
                any = true;
            }
            path.close();
            fill.setColor(Theme.alpha(color, solid * clear / Junction.CLEAR));
            c.drawPath(path, fill);
        }
    }

    /** The parts of a road that are drawn just as clearly. They reach a little into each other, so that no seams show. */
    private void surface(Canvas c, Junction.Road a, float half, int clear, int color) {
        for (int i = 0; i < a.size(); i++) {
            if (a.clear[i] != clear || a.up[i] > LOW != high) continue;
            int first = i;
            while (i < a.size() - 1 && a.clear[i + 1] == clear && a.up[i + 1] > LOW == high) i++;
            strip(c, a, 0, half, a.at[Math.max(0, first - 1)], a.at[Math.min(a.size() - 1, i + 1)], color);
        }
    }

    /** Adds the first visible part of such a band from the road's i-th point on to the path; returns where to go on. */
    private int band(Junction.Road a, int start, float off, float half, float from, float to) {
        int first = -1, last = -1;
        for (int i = start; i < a.size() && a.at[i] <= to; i++) {
            if (a.at[i] >= from && depth(a.xy[2 * i + 1]) > NEAR) {
                if (first < 0) first = i;
                last = i;
            } else if (first >= 0) break; // behind the camera
        }
        if (first < 0) return a.size();
        if (last == first) return last + 1;
        for (int side = 1; side >= -1; side -= 2) for (int n = 0; n <= last - first; n++) {
            int i = side > 0 ? first + n : last - n;
            float w = off + side * half, x = a.xy[2 * i] + a.dir[2 * i + 1] * w, y = a.xy[2 * i + 1] - a.dir[2 * i] * w;
            if (depth(y) < NEAR) y = NEAR - back;
            float v = sy(y, flat ? 0 : a.up[i]);
            if (side > 0 && n == 0) path.moveTo(sx(x, y), v);
            else path.lineTo(sx(x, y), v);
        }
        path.close();
        return last + 1;
    }

    private static int mix(int a, int b, float t) {
        int r = 0xff000000;
        for (int s = 0; s < 24; s += 8) r |= Math.round(Mat.lerp(a >> s & 255, b >> s & 255, t)) << s;
        return r;
    }

    /** Round pieces of road where streets meet. */
    private void discs(Canvas c, Junction j, float more, int color, int clear) {
        if (!high && j.nodes.isEmpty() && clear == Junction.CLEAR) disc(c, 0, 0, 0, j.middle + more, color);
        for (float[] n : j.nodes) if (n[4] == clear && n[5] > LOW == high && depth(n[1]) > NEAR + n[2] + 1) disc(c, n[0], n[1], n[5], n[2] + more, color);
    }

    private void disc(Canvas c, float midX, float midY, float up, float radius, int color) {
        path.reset();
        for (int i = 0; i < 24; i++) {
            float x = midX + (float) Math.sin(i * Math.PI / 12) * radius, y = midY + (float) Math.cos(i * Math.PI / 12) * radius;
            if (i == 0) path.moveTo(sx(x, y), sy(y, up));
            else path.lineTo(sx(x, y), sy(y, up));
        }
        path.close();
        fill.setColor(color);
        c.drawPath(path, fill);
    }

    /** The painted lines, left out where the roads meet. */
    private void marks(Canvas c, Junction j, Junction.Road a, int color, boolean night) {
        if (a.lanes < 2 || a.width / a.lanes < 3.2f) return; // small streets have no lines
        float lane = a.width / a.lanes, clear = Math.max(9, a.width / 2 + 5) * (j.scale > 1.3f ? 1.6f : 1);
        path.reset();
        for (int n = 1; n < a.lanes; n++) {
            float off = -a.width / 2 + n * lane;
            boolean middle = !a.oneway && n * 2 == a.lanes;
            for (float at = clear; at < 130 * j.scale; at += 9 * j.scale) for (int way = -1; way <= 1; way += 2) {
                float from = way * at, to = way * (at + (middle ? 9 : 4.5f) * j.scale);
                if (a.at[0] > from + 1 || a.at[a.size() - 1] < from - 1) continue;
                if (hidden(j, a, (from + to) / 2)) continue;
                band(a, 0, off, .11f * j.scale + .06f, Math.min(from, to), Math.max(from, to));
            }
        }
        fill.setColor(Theme.alpha(color, night ? .55f : .85f));
        c.drawPath(path, fill);
    }

    /** Whether other streets meet the road at that distance, or it fades out there: nothing is painted then. */
    private boolean hidden(Junction j, Junction.Road a, float at) {
        int i = 0;
        while (i < a.size() - 1 && a.at[i] < at) i++;
        if (a.clear[i] < Junction.CLEAR * .7f || a.up[i] > LOW != high) return true;
        place(a, at);
        for (float[] n : j.nodes) if (n[3] > 2 && n[5] > LOW == high && Math.hypot(n[0] - spot[0], n[1] - spot[1]) < n[2] + 5) return true;
        return false;
    }

    /** Half as wide as the line, which stays inside a small street. */
    private static float half(Junction j) { return Math.min(1.15f * (j.scale + 1) / 2, Math.max(.95f, j.road.width * .27f)); }

    /** The way through the junction. */
    private void way(Canvas c, Junction j, Theme t, float solid) {
        Junction.Road a = j.line;
        float end = j.end, half = half(j);
        strip(c, a, 0, half + .5f, -1e4f, end, Theme.alpha(t.night ? 0xff1d3f9c : 0xff2f55c4, solid));
        strip(c, a, 0, half, -1e4f, end, Theme.alpha(t.blue, solid));
    }

    /** Its arrow head. */
    private void head(Canvas c, Junction j, Theme t) {
        Junction.Road a = j.line;
        float end = j.end;
        int i = 0;
        while (i < a.size() - 1 && a.at[i] < end) i++;
        float x = a.xy[2 * i], y = a.xy[2 * i + 1], size = 4.2f * j.scale * Mat.lerp(1, half(j) / (1.15f * (j.scale + 1) / 2), .6f);
        float[] d = Junction.along(a, i);
        path.reset();
        float[][] head = {{-.4f, .62f}, {1.1f, 0}, {-.4f, -.62f}};
        for (int n = 0; n < 3; n++) {
            float px = x + (d[0] * head[n][0] + d[1] * head[n][1]) * size, py = y + (d[1] * head[n][0] - d[0] * head[n][1]) * size;
            if (depth(py) < NEAR) return;
            if (n == 0) path.moveTo(sx(px, py), sy(py, a.up[i]));
            else path.lineTo(sx(px, py), sy(py, a.up[i]));
        }
        path.close();
        fill.setColor(t.blue);
        c.drawPath(path, fill);
    }

    private void car(Canvas c, Junction j, float far, float bottom, float zoom, Theme t) {
        Junction.Road a = j.line;
        // The car; it waits at the lower edge until its place is in the picture, and sets off gently from there.
        float edge = edge(a, bottom - 30), soft = 7 * j.scale, ahead = (-far - edge) / soft;
        place(a, Math.min(0, ahead > 20 ? -far : edge + soft * (float) Math.log1p(Math.exp(ahead))));
        if (depth(spot[1]) < NEAR) return;
        float cx = sx(spot[0], spot[1]), cy = sy(spot[1], spot[4]), grow = Mat.lerp(1.12f, .88f, zoom), q = 13;
        fill.setColor(WHITE);
        c.save();
        c.translate(cx, cy);
        c.scale(grow, grow);
        c.drawCircle(0, 0, q + 3, fill);
        fill.setColor(t.blue);
        c.drawCircle(0, 0, q, fill);
        c.rotate((float) Math.toDegrees(Math.atan2(spot[2], spot[3])));
        path.reset();
        path.moveTo(0, -8); path.lineTo(6.5f, 7); path.lineTo(0, 3.5f); path.lineTo(-6.5f, 7);
        path.close();
        fill.setColor(WHITE);
        c.drawPath(path, fill);
        c.restore();
    }

    /** Metres from the turn, before it, at which the road reaches this height in the picture. */
    private float edge(Junction.Road a, float limit) {
        int i = a.size() - 1;
        while (i > 0 && (a.at[i] > 0 || depth(a.xy[2 * i + 1]) > NEAR && sy(a.xy[2 * i + 1]) < limit)) i--;
        if (i == a.size() - 1) return a.at[i];
        float y = low / (limit - horizon) - back, from = a.xy[2 * i + 1], to = a.xy[2 * i + 3];
        return Mat.lerp(a.at[i], a.at[i + 1], Math.abs(to - from) < 1e-3f ? 0 : Mat.clamp((y - from) / (to - from), 0, 1));
    }

    /** Fills in spot for that many metres from the turn, also between two points of the road. */
    private void place(Junction.Road a, float at) {
        int i = 0;
        while (i < a.size() - 2 && a.at[i + 1] < at) i++;
        float part = a.at[i + 1] - a.at[i], k = part <= 0 ? 0 : Mat.clamp((at - a.at[i]) / part, 0, 1);
        spot[4] = Mat.lerp(a.up[i], a.up[i + 1], k);
        for (int n = 0; n < 2; n++) {
            spot[n] = Mat.lerp(a.xy[2 * i + n], a.xy[2 * i + 2 + n], k);
            spot[2 + n] = Mat.lerp(a.dir[2 * i + n], a.dir[2 * i + 2 + n], k);
        }
    }

    // ---- signs

    private static final float GAP = 8, OWN = 262, ALONE = 404;

    private static boolean two(Route.Step s) { return s.sign != null && s.otherSign != null; }

    /** Left edge of the sign for this turn, which stands on the side of the turn. */
    private static float signLeft(Route.Step s) { return !two(s) ? (WIDE - ALONE) / 2 : left(s.turn) ? GAP : WIDE - GAP - OWN; }

    /** They grow out of the point where the road ends, as a sign over the road does. */
    private void signs(Canvas c, Route.Step s, float zoom) {
        if (signsFor != s || signsIn != Country.changes) {
            signsFor = s;
            signsIn = Country.changes;
            signs = Bitmap.createBitmap(whole.right, whole.bottom, Bitmap.Config.ARGB_8888);
            signs(new Canvas(signs), s);
        }
        float k = Mat.lerp(1, .84f, zoom), x = WIDE / 2 * (1 - k), y = top * (1 - k);
        r.set(x, y, x + WIDE * k, y + SIGNS * k);
        c.drawBitmap(signs, whole, r, pixels);
    }

    private void signs(Canvas c, Route.Step s) {
        float x = signLeft(s);
        sign(c, s.sign, exit(s), s.turn, x, 10, two(s) ? OWN : ALONE, true, true);
        if (two(s)) sign(c, s.otherSign, null, Route.STRAIGHT, left(s.turn) ? x + OWN + GAP : GAP, 10, WIDE - OWN - 3 * GAP, false, false);
    }

    static boolean left(int turn) { return turn == Route.LEFT || turn == Route.SLIGHT_LEFT || turn == Route.SHARP_LEFT || turn == Route.KEEP_LEFT; }

    private void sign(Canvas c, Route.Sign s, String exit, int turn, float x, float y, float w, boolean own, boolean bright) {
        int rows = s == null ? 0 : Math.min(3, s.places.length);
        float row = own ? 29 : 23, tab = exit != null ? 30 : 0, h = Math.max(own ? 74 : 60, 20 + rows * row);
        int ground = own ? Country.now.exit : Country.now.ahead, color = bright ? ground : mix(ground, 0xff10151a, .42f);
        if (s == null) { // only the exit's name is known
            h = 62;
            tab = 0;
        }
        if (tab > 0) {
            type(17, Theme.medium, WHITE, Paint.Align.LEFT);
            String label = fit(called(exit), w - 60);
            float tw = text.measureText(label) + 28, tx = left(turn) ? x + 10 : x + w - 10 - tw;
            r.set(tx, y, tx + tw, y + tab + 8);
            c.drawRoundRect(r, 6, 6, paint(WHITE));
            r.set(tx + 2, y + 2, tx + tw - 2, y + tab + 8);
            c.drawRoundRect(r, 5, 5, paint(color));
            c.drawText(label, tx + 14, y + 22, text);
        }
        y += tab;
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, 9, 9, paint(bright ? WHITE : 0xffb9c7c0));
        r.set(x + 2.5f, y + 2.5f, x + w - 2.5f, y + h - 2.5f);
        c.drawRoundRect(r, 7, 7, paint(color));
        boolean left = left(turn);
        float arrow = own ? 58 : 34, from = left || turn == Route.STRAIGHT ? x + arrow + 14 : x + 18, to = left || turn == Route.STRAIGHT ? x + w - 14 : x + w - arrow - 14;
        int ink = bright ? WHITE : 0xffd7e0db;
        if (s == null && exit == null) { // the arrow says it all
            icons.way(c, turn == Route.KEEP_LEFT ? Route.SLIGHT_LEFT : turn == Route.KEEP_RIGHT ? Route.SLIGHT_RIGHT : turn, 0, x + w / 2, y + h / 2, arrow, ink, 0x66ffffff);
            return;
        }
        icons.way(c, turn == Route.KEEP_LEFT ? Route.SLIGHT_LEFT : turn == Route.KEEP_RIGHT ? Route.SLIGHT_RIGHT : turn, 0, left || turn == Route.STRAIGHT ? x + arrow / 2 + 6 : x + w - arrow / 2 - 6, y + h / 2, arrow, ink, 0x66ffffff);
        if (s == null) {
            type(25, Theme.medium, ink, Paint.Align.LEFT);
            c.drawText(fit(called(exit), to - from), from, y + h / 2 + 9, text);
            return;
        }
        float base = y + h / 2 - rows * row / 2 + row * .76f, end = to;
        for (int i = 0; own && i < Math.min(2, s.roads.length) && rows > 0; i++) end = badge(c, s.roads[i], end, base) - 8;
        for (int i = 0; i < rows; i++) {
            type(own ? 24 : 18, own ? Theme.medium : Theme.regular, ink, Paint.Align.LEFT);
            float room = (i == 0 ? end : to) - from, wide = text.measureText(s.places[i]);
            if (wide > room) text.setTextSize((own ? 24 : 18) * Math.max(.8f, room / wide));
            c.drawText(fit(s.places[i], room), from, base + i * row, text);
        }
    }

    /** An exit with the country's word for it, as on its signs; where they have none, without. */
    private static String called(String exit) { return (Country.now.word + " " + exit).trim(); }

    /** A road number in its frame, ending at x; returns where it begins. */
    private float badge(Canvas c, String road, float x, float base) {
        type(17, Theme.medium, WHITE, Paint.Align.CENTER);
        float w = Math.max(28, text.measureText(road) + 14);
        r.set(x - w, base - 19, x, base + 5);
        c.drawRoundRect(r, 5, 5, paint(WHITE));
        r.set(x - w + 1.8f, base - 17.2f, x - 1.8f, base + 3.2f);
        c.drawRoundRect(r, 4, 4, paint(Country.now.exit));
        c.drawText(road, x - w / 2, base - .8f, text);
        return x - w;
    }

    // ---- lanes

    /** The arrows painted on the lanes; the ones for this turn are bright. */
    private void lanes(Canvas c, Route.Step s, float h, Theme t) {
        boolean[] ok = Signs.right(s.lanes, s.turn);
        String[] lane = s.lanes.split("\\|", -1);
        float one = Math.min(52, (WIDE - 40) / lane.length), w = one * lane.length + 12, x = (WIDE - w) / 2, y = h - LANE_BAR - 4;
        c.drawRect(0, h - LANE_BAR - 8, WIDE, h, paint(0xff111318));
        for (int i = 0; i < lane.length; i++) {
            float mid = x + 6 + (i + .5f) * one;
            if (ok[i]) {
                r.set(mid - one / 2 + 2, y + 6, mid + one / 2 - 2, y + LANE_BAR - 6);
                c.drawRoundRect(r, 8, 8, paint(t.blue));
            }
            if (i > 0) c.drawRect(mid - one / 2 - .5f, y + 16, mid - one / 2 + .5f, y + LANE_BAR - 16, paint(0x40ffffff));
            for (String way : lane[i].split(";", -1)) arrow(c, way, mid, y + LANE_BAR / 2, ok[i] ? WHITE : 0x73ffffff);
        }
    }

    /** One direction of one lane; several lie over each other on the same stem. */
    private void arrow(Canvas c, String way, float x, float y, int color) {
        boolean left = way.endsWith("left");
        float a = way.startsWith("slight") || way.startsWith("merge") ? 40 : way.startsWith("sharp") ? 130 : way.equals("reverse") ? 180 : left || way.endsWith("right") ? 90 : 0;
        float side = left ? -1 : 1, round = Country.now.left ? 1 : -1, dx = side * (float) Math.sin(Math.toRadians(a)), dy = -(float) Math.cos(Math.toRadians(a));
        float tx, ty;
        line.setColor(color);
        line.setStrokeWidth(3.2f);
        path.reset();
        path.moveTo(x, y + 14);
        if (a == 0) {
            tx = x;
            ty = y - 12;
            path.lineTo(tx, ty);
        } else if (a == 180) {
            tx = x + 9 * round;
            ty = y + 4;
            path.cubicTo(x, y - 16, tx, y - 16, tx, ty);
            dx = 0;
            dy = 1;
        } else {
            tx = x + dx * 11;
            ty = y - 1 + dy * 11;
            path.lineTo(x, y + 4);
            path.cubicTo(x, y - 1, x, y - 1, tx, ty);
        }
        c.drawPath(path, line);
        path.reset();
        path.moveTo(tx + dx * 6, ty + dy * 6);
        path.lineTo(tx - dy * 5.5f - dx * 2, ty + dx * 5.5f - dy * 2);
        path.lineTo(tx + dy * 5.5f - dx * 2, ty - dx * 5.5f - dy * 2);
        path.close();
        c.drawPath(path, paint(color));
    }

    // ----

    /** Android cannot clip to round corners smoothly, so the card's own colour is drawn over them. */
    private void corners(Canvas c, float h, Theme t) {
        fill.setColor(t.card | 0xff000000);
        float k = ROUND * .448f;
        for (int i = 0; i < 4; i++) {
            float x = i % 2 == 0 ? 0 : WIDE, y = i < 2 ? 0 : h, a = i % 2 == 0 ? 1 : -1, b = i < 2 ? 1 : -1;
            path.reset();
            path.moveTo(x - a, y - b);
            path.lineTo(x + a * ROUND, y - b);
            path.lineTo(x + a * ROUND, y);
            path.cubicTo(x + a * k, y, x, y + b * k, x, y + b * ROUND);
            path.lineTo(x - a, y + b * ROUND);
            path.close();
            c.drawPath(path, fill);
        }
    }

    private Paint paint(int color) {
        fill.setColor(color);
        return fill;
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
