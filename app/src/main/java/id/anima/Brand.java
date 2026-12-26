package id.anima;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The sign that the opening shows: that of a make, as a shape or as its name in plain letters, or Anima's own one. Where the shapes come from, THIRD_PARTY.md says. */
final class Brand {
    private static final String FILE = "brands.json";
    private static List<Brand> all;

    final String id, name;
    /** In a square of 24 units, or null: then the name stands for it. */
    private final Path shape;

    private Brand(String id, String name, Path shape) {
        this.id = id;
        this.name = name;
        this.shape = shape;
    }

    /** A road that runs to the horizon, and an A. */
    static final Brand ANIMA = new Brand("anima", "Anima", path("M10.1 3h3.8L23 21h-4.3L12 7.2 5.3 21H1zM11.2 11h1.6l.35 3h-2.3zM10.6 16h2.8l.6 5h-4z"));

    static synchronized List<Brand> all(Context c) {
        if (all != null) return all;
        List<Brand> out = new ArrayList<>();
        try (InputStream in = c.getAssets().open(FILE)) {
            JSONArray a = new JSONArray(Garage.text(in));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String p = o.optString("path", "");
                out.add(new Brand(o.getString("id"), o.getString("name"), p.isEmpty() ? null : path(p)));
            }
        } catch (IOException | JSONException | RuntimeException e) {
            Log.w(HomeActivity.TAG, "brands: " + e);
        }
        return all = out;
    }

    /** Where a picture of the user's own lies. */
    static File picture(Context c) { return new File(c.getFilesDir(), "splash.png"); }

    /** What the setting means; "auto": the make in the name of the car's profile. Never null. */
    static Brand of(Context c, String id) {
        if (!id.equals("auto")) {
            for (Brand b : all(c)) if (b.id.equals(id)) return b;
            return ANIMA;
        }
        String car = Vehicle.now.brand.isEmpty() ? Vehicle.now.name : Vehicle.now.brand;
        car = " " + car.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}0-9]+", " ") + " ";
        for (Brand b : all(c)) if (car.contains(" " + b.name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}0-9]+", " ") + " ") || car.contains(" " + b.id + " ")) return b;
        return ANIMA;
    }

    /** Its shape for a box so wide and high, with its middle at 0, 0. */
    Path shape(float w, float h) {
        Path p = new Path();
        if (shape != null) p.set(shape);
        else {
            Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
            t.setTypeface(Theme.medium == null ? Typeface.DEFAULT_BOLD : Theme.medium);
            t.setTextSize(100);
            t.setLetterSpacing(.12f);
            String s = name.toUpperCase(Locale.ROOT);
            t.getTextPath(s, 0, s.length(), 0, 0, p);
        }
        RectF b = new RectF();
        p.computeBounds(b, true);
        float k = Math.min(w / Math.max(1, b.width()), h / Math.max(1, b.height()));
        if (shape == null) k = Math.min(k, h / 175);
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setTranslate(-b.centerX(), -b.centerY());
        m.postScale(k, k);
        p.transform(m);
        return p;
    }

    private Path small;
    private float smallSize;

    void draw(Canvas c, float x, float y, float size, Paint p) {
        if (small == null || smallSize != size) {
            small = shape(size * 1.6f, size);
            smallSize = size;
        }
        c.save();
        c.translate(x, y);
        c.drawPath(small, p);
        c.restore();
    }

    // ---- the letters of an SVG path

    static Path path(String d) {
        Path p = new Path();
        p.setFillType(Path.FillType.WINDING);
        Reader r = new Reader(d);
        char cmd = 0, before = 0;
        float x = 0, y = 0, sx = 0, sy = 0, cx = 0, cy = 0;
        while (r.more()) {
            if (r.letter()) cmd = r.next();
            else if (cmd == 'M') cmd = 'L';
            else if (cmd == 'm') cmd = 'l';
            boolean rel = Character.isLowerCase(cmd);
            float ox = rel ? x : 0, oy = rel ? y : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M':
                    p.moveTo(x = ox + r.number(), y = oy + r.number());
                    sx = x;
                    sy = y;
                    break;
                case 'L': p.lineTo(x = ox + r.number(), y = oy + r.number()); break;
                case 'H': p.lineTo(x = ox + r.number(), y); break;
                case 'V': p.lineTo(x, y = oy + r.number()); break;
                case 'C': case 'S': {
                    boolean smooth = Character.toUpperCase(cmd) == 'S', after = "CcSs".indexOf(before) >= 0;
                    float ax = smooth ? after ? 2 * x - cx : x : ox + r.number(), ay = smooth ? after ? 2 * y - cy : y : oy + r.number();
                    cx = ox + r.number();
                    cy = oy + r.number();
                    p.cubicTo(ax, ay, cx, cy, x = ox + r.number(), y = oy + r.number());
                    break;
                }
                case 'Q': case 'T': {
                    boolean smooth = Character.toUpperCase(cmd) == 'T', after = "QqTt".indexOf(before) >= 0;
                    cx = smooth ? after ? 2 * x - cx : x : ox + r.number();
                    cy = smooth ? after ? 2 * y - cy : y : oy + r.number();
                    p.quadTo(cx, cy, x = ox + r.number(), y = oy + r.number());
                    break;
                }
                case 'A': {
                    float rx = r.number(), ry = r.number(), turn = r.number();
                    boolean large = r.flag(), sweep = r.flag();
                    float tx = ox + r.number(), ty = oy + r.number();
                    arc(p, x, y, rx, ry, turn, large, sweep, tx, ty);
                    x = tx;
                    y = ty;
                    break;
                }
                case 'Z':
                    p.close();
                    x = sx;
                    y = sy;
                    break;
                default: throw new IllegalArgumentException("path: " + cmd);
            }
            before = cmd;
        }
        return p;
    }

    /** From one point to another on an ellipse, as SVG describes it, drawn as Bézier curves. */
    private static void arc(Path p, double x0, double y0, double rx, double ry, double turn, boolean large, boolean sweep, double x1, double y1) {
        if (rx == 0 || ry == 0 || x0 == x1 && y0 == y1) {
            p.lineTo((float) x1, (float) y1);
            return;
        }
        rx = Math.abs(rx);
        ry = Math.abs(ry);
        double phi = Math.toRadians(turn), cos = Math.cos(phi), sin = Math.sin(phi), dx = (x0 - x1) / 2, dy = (y0 - y1) / 2, u = cos * dx + sin * dy, v = -sin * dx + cos * dy;
        double over = u * u / (rx * rx) + v * v / (ry * ry);
        if (over > 1) {
            rx *= Math.sqrt(over);
            ry *= Math.sqrt(over);
        }
        double k = Math.sqrt(Math.max(0, (rx * rx * ry * ry - rx * rx * v * v - ry * ry * u * u) / (rx * rx * v * v + ry * ry * u * u))) * (large == sweep ? -1 : 1);
        double cu = k * rx * v / ry, cv = -k * ry * u / rx, cx = cos * cu - sin * cv + (x0 + x1) / 2, cy = sin * cu + cos * cv + (y0 + y1) / 2;
        double from = Math.atan2((v - cv) / ry, (u - cu) / rx), way = Math.atan2((-v - cv) / ry, (-u - cu) / rx) - from;
        if (sweep && way < 0) way += 2 * Math.PI;
        else if (!sweep && way > 0) way -= 2 * Math.PI;
        int n = (int) Math.ceil(Math.abs(way) / (Math.PI / 2) - 1e-6);
        double step = way / n, t = 4 / 3d * Math.tan(step / 4);
        for (int i = 0; i < n; i++) {
            double a = from + i * step, b = a + step;
            double ax = Math.cos(a) - t * Math.sin(a), ay = Math.sin(a) + t * Math.cos(a), bx = Math.cos(b) + t * Math.sin(b), by = Math.sin(b) - t * Math.cos(b), ex = Math.cos(b), ey = Math.sin(b);
            p.cubicTo((float) (cx + cos * rx * ax - sin * ry * ay), (float) (cy + sin * rx * ax + cos * ry * ay), (float) (cx + cos * rx * bx - sin * ry * by), (float) (cy + sin * rx * bx + cos * ry * by),
                    i == n - 1 ? (float) x1 : (float) (cx + cos * rx * ex - sin * ry * ey), i == n - 1 ? (float) y1 : (float) (cy + sin * rx * ex + cos * ry * ey));
        }
    }

    private static final class Reader {
        private final String s;
        private int at;
        Reader(String s) { this.s = s; }

        boolean more() {
            while (at < s.length() && (s.charAt(at) == ' ' || s.charAt(at) == ',' || s.charAt(at) == '\n')) at++;
            return at < s.length();
        }
        boolean letter() { return Character.isLetter(s.charAt(at)); }
        char next() { return s.charAt(at++); }
        boolean flag() {
            more();
            return s.charAt(at++) == '1';
        }
        float number() {
            more();
            int from = at;
            boolean dot = false;
            if (at < s.length() && (s.charAt(at) == '-' || s.charAt(at) == '+')) at++;
            for (; at < s.length(); at++) {
                char c = s.charAt(at);
                if (c == '.' && !dot) dot = true;
                else if ((c == 'e' || c == 'E') && at + 1 < s.length()) at++;
                else if (!Character.isDigit(c)) break;
            }
            return Float.parseFloat(s.substring(from, at));
        }
    }
}
