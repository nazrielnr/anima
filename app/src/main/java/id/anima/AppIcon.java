package id.anima;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/** Gives the signs of all apps one shape: a rounded rectangle, half as wide again as it is high. */
final class AppIcon {
    static final int WIDE = 144, HIGH = 96;
    private static final int ROUND = 14;
    /** How much of its square an old sign must fill to be a plate of its own, which only has to grow in width. */
    private static final float PLATE = .86f;
    /** The most that the colour along a side may change from one row to the next but a few: otherwise there is a drawing. */
    private static final int ROUGH = 46;
    private static final int DARK = 0xff1d2027, OWN = 0xff2e333e;
    /** This part of a sign's width is its rim. */
    private static final int RIM = 32;
    private static final int CALM = 9;

    private AppIcon() { }

    /** Cuts the corners of a picture of this size. */
    static Bitmap round(Bitmap b) {
        Bitmap out = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        new Canvas(out).drawRoundRect(new RectF(0, 0, WIDE, HIGH), ROUND, ROUND, p);
        return out;
    }

    /** From a sign of any shape on a square. */
    static Bitmap wide(Bitmap square) {
        int n = square.getWidth(), high = square.getHeight();
        int[] px = new int[n * high];
        square.getPixels(px, 0, n, 0, 0, n, high);
        int l = n, t = high, r = -1, b = -1, solid = 0;
        long red = 0, green = 0, blue = 0;
        for (int y = 0; y < high; y++) for (int x = 0; x < n; x++) {
            int c = px[y * n + x];
            if (c >>> 24 < 160) continue;
            l = Math.min(l, x); r = Math.max(r, x); t = Math.min(t, y); b = Math.max(b, y);
            solid++;
            red += c >> 16 & 255; green += c >> 8 & 255; blue += c & 255;
        }
        int[] out = new int[WIDE * HIGH];
        if (solid == 0) {
            java.util.Arrays.fill(out, DARK);
            return round(Bitmap.createBitmap(out, WIDE, HIGH, Bitmap.Config.ARGB_8888));
        }
        int w = r - l + 1, h = b - t + 1, mean = 0xff000000 | (int) (red / solid) << 16 | (int) (green / solid) << 8 | (int) (blue / solid);
        float shape = w / (float) h;
        boolean plate = solid > PLATE * w * h && shape > .85f && shape < 1.18f;
        int[] left = new int[HIGH], right = new int[HIGH];
        if (plate) plate = side(px, n, l, r, t, h, 1, left) && side(px, n, l, r, t, h, -1, right);
        // Beside the plate each side goes on in its colour; behind it, seen at its round corners, one passes into the other.
        if (plate) for (int y = 0; y < HIGH; y++) for (int x = 0; x < WIDE; x++) out[y * WIDE + x] = between(left[y], right[y], Mat.clamp((x - (WIDE - HIGH) / 2f) / HIGH, 0, 1));
        else java.util.Arrays.fill(out, ground(mean));
        Bitmap all = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(all);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(Bitmap.createBitmap(out, WIDE, HIGH, Bitmap.Config.ARGB_8888), new Rect(0, 0, WIDE, HIGH), new RectF(0, 0, WIDE, HIGH), p);
        float to = plate ? HIGH + 2 : Math.min(HIGH * .7f, WIDE * .74f / shape), across = to * shape;
        c.drawBitmap(plate ? Bitmap.createBitmap(inner(px, n, high), n, high, Bitmap.Config.ARGB_8888) : square, new Rect(l, t, r + 1, b + 1), new RectF((WIDE - across) / 2, (HIGH - to) / 2, (WIDE + across) / 2, (HIGH + to) / 2), p);
        return round(all);
    }

    /** A plate without its rim, which may be darker or cast a shadow: what lies under it has the same colours. */
    private static int[] inner(int[] px, int n, int high) {
        int[] out = px.clone();
        int rim = Math.max(1, n / RIM);
        for (int y = 0; y < high; y++) for (int x = 0; x < n; x++) {
            boolean in = true;
            for (int dy = -rim; in && dy <= rim; dy += rim) for (int dx = -rim; in && dx <= rim; dx += rim) {
                int u = x + dx, v = y + dy;
                in = u >= 0 && v >= 0 && u < n && v < high && px[v * n + u] >>> 24 >= 250;
            }
            if (!in) out[y * n + x] = 0;
        }
        return out;
    }

    /** The colours along one side of a plate, a little inside of it. False if there is more than a soft passage. */
    private static boolean side(int[] px, int n, int l, int r, int t, int h, int step, int[] out) {
        int[] raw = new int[HIGH];
        int in = n / RIM + 2;
        for (int y = 0; y < HIGH; y++) {
            int row = (t + Math.min(h - 1, y * h / HIGH)) * n, x = step > 0 ? l : r;
            while (x > l - 1 && x < r + 1 && px[row + x] >>> 24 < 250) x += step;
            x += step * in;
            raw[y] = x >= l && x <= r && px[row + x] >>> 24 > 200 ? px[row + x] | 0xff000000 : 0;
        }
        for (int y = 1; y < HIGH; y++) if (raw[y] == 0) raw[y] = raw[y - 1];
        for (int y = HIGH - 2; y >= 0; y--) if (raw[y] == 0) raw[y] = raw[y + 1];
        if (raw[0] == 0) return false;
        int[] calm = new int[HIGH], near = new int[2 * CALM + 1]; // without what only touches the side: the middle one of the rows around
        for (int y = 0; y < HIGH; y++) for (int k = 0; k < 24; k += 8) {
            for (int i = -CALM; i <= CALM; i++) near[i + CALM] = raw[Math.max(0, Math.min(HIGH - 1, y + i))] >> k & 255;
            java.util.Arrays.sort(near);
            calm[y] |= near[CALM] << k;
        }
        for (int y = 0; y < HIGH; y++) {
            int from = Math.max(0, y - 5), to = Math.min(HIGH - 1, y + 5);
            out[y] = 0xff000000;
            for (int k = 0; k < 24; k += 8) {
                int soft = 0, rough = 0;
                for (int i = from; i <= to; i++) {
                    soft += calm[i] >> k & 255;
                    rough += raw[i] >> k & 255;
                }
                out[y] |= soft / (to - from + 1) << k;
                if (y >= 8 && y < HIGH - 8 && Math.abs((raw[y] >> k & 255) - rough / (to - from + 1)) > ROUGH) return false;
            }
        }
        return true;
    }

    private static int between(int a, int b, float at) {
        int out = 0xff000000;
        for (int i = 0; i < 24; i += 8) out |= Math.round(Mat.lerp(a >> i & 255, b >> i & 255, at)) << i;
        return out;
    }

    /** What a free sign of this colour lies on: a breath of the same, or something dark for a white one. */
    private static int ground(int mean) {
        int r = mean >> 16 & 255, g = mean >> 8 & 255, b = mean & 255, most = Math.max(r, Math.max(g, b)), least = Math.min(r, Math.min(g, b));
        if (least > 176 && most - least < 40) return DARK;
        return between(0xff000000 | mean, 0xffffffff, .86f);
    }

    /** The launcher's own map. */
    static Bitmap map() { return own(Icons.MAPS); }

    /** The dashcam, which the launcher shows itself. */
    static Bitmap camera() { return own(Icons.CAMERA); }

    /** What belongs to the launcher itself: a white sign, and the same quiet ground for all of them, so that no colour asks for a glance. */
    static Bitmap own(int icon) {
        Bitmap b = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(OWN);
        c.drawRect(0, 0, WIDE, HIGH, p);
        new Icons().draw(c, icon, WIDE / 2f, HIGH / 2f, 66, 0xffffffff);
        return round(b);
    }
}
