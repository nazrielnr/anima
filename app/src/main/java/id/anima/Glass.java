package id.anima;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Cards of frosted glass: the map shows through them out of focus. Android can blur by itself only from version 12 on, and
 * well enough only from 13 on, see Lens. Before that, and on slow units, this works on small pictures of the map instead: MapPane takes one some times a second, frost() softens it beside the
 * main thread, and stretched over the screen it is perfectly smooth. Runs on every Android from 9 on.
 */
final class Glass {
    /** The picture is this many times smaller than the map, and after the first step twice that. */
    static final int LESS = 4;
    /** How much of a card is its own colour, and how much stronger the map's colours are behind it. */
    static final float TINT = .52f, VIVID = 1.8f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private Bitmap picture;
    private Shader shader;
    /** What newer versions of Android can do instead of that picture, or null. */
    Haze haze;
    /** The map's size and place on the screen, in units of the layout, counted from the lower edge of the status bar. */
    private float left, top, wide, high;
    /** How far the map lies behind the cards, 0 to 1. */
    float there;

    /** To be said by every view before it draws its first card. */
    void begin(Object view) { if (haze != null) haze.begin(view); }

    void show(Bitmap b) {
        picture = b;
        shader = b == null ? null : new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    }

    void place(float left, float top, float wide, float high) {
        this.left = left;
        this.top = top;
        this.wide = wide;
        this.high = high;
    }

    /** A card; x, y: where the canvas has its zero, and scale how large it draws. on: how far the map lies behind this one. */
    void plate(Canvas c, RectF at, Theme t, float alpha, float x, float y, float scale, float on) {
        on *= there;
        if (on <= 0 || shader == null && haze == null) {
            flat(c, at, t, alpha);
            return;
        }
        int save = Flip.back(c, at.left, at.right);
        x = Flip.on ? Flip.width - x - (at.left + at.right) * scale : x; // the map itself is never turned over
        lens(c, at, t, alpha, x, y, scale, on);
        c.restoreToCount(save);
    }

    private void lens(Canvas c, RectF at, Theme t, float alpha, float x, float y, float scale, float on) {
        if (haze != null && c.isHardwareAccelerated()) {
            if (on < 1) flat(c, at, t, alpha * (1 - on));
            haze.plate(c, at, t.night, alpha * on, (x + at.left * scale - left) / wide, (y + at.top * scale - top) / high, (at.right - at.left) * scale / wide, (at.bottom - at.top) * scale / high);
            return;
        }
        if (shader == null) {
            flat(c, at, t, alpha);
            return;
        }
        matrix.setScale(wide / picture.getWidth() / scale, high / picture.getHeight() / scale);
        matrix.postTranslate((left - x) / scale, (top - y) / scale);
        shader.setLocalMatrix(matrix);
        paint.setShader(shader);
        paint.setColor(Theme.alpha(0xffffffff, alpha));
        c.drawRoundRect(at, Theme.ROUND, Theme.ROUND, paint);
        paint.setShader(null);
        if (on < 1) flat(c, at, t, alpha * (1 - on));
    }

    /** Along the foot of the screen the map goes out of focus, more the further down, where the graphics chip can do that. at: in units of the layout, counted from the lower edge of the status bar as the map's own place is. */
    void melt(Canvas c, RectF at, boolean night, float alpha) {
        if (haze != null && c.isHardwareAccelerated()) haze.melt(c, at, night, alpha, (at.left - left) / wide, (at.top - top) / high, at.width() / wide, at.height() / high);
    }

    private static final Paint LINE = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF INSIDE = new RectF();
    /** The border of a card: one pixel, inside its edge, so that it stays as crisp on the map as on the plain floor. */
    static void rim(Canvas c, RectF at, Theme t, float alpha) {
        float half = .5f / Theme.scale;
        LINE.setStyle(Paint.Style.STROKE);
        LINE.setStrokeWidth(2 * half);
        LINE.setColor(Theme.alpha(t.rim, alpha));
        INSIDE.set(at.left + half, at.top + half, at.right - half, at.bottom - half);
        c.drawRoundRect(INSIDE, Theme.ROUND - half, Theme.ROUND - half, LINE);
    }

    private void flat(Canvas c, RectF at, Theme t, float alpha) {
        paint.setColor(Theme.alpha(t.card, alpha));
        c.drawRoundRect(at, Theme.ROUND, Theme.ROUND, paint);
    }

    /** From a small picture of the map to what is seen through the cards. Any thread. */
    static Bitmap frost(Bitmap of, boolean night) {
        int w = of.getWidth(), h = of.getHeight(), nw = w / 2, nh = h / 2;
        int[] p = new int[w * h], q = new int[nw * nh];
        of.getPixels(p, 0, w, 0, 0, w, h);
        for (int y = 0; y < nh; y++) for (int x = 0; x < nw; x++) {
            int a = p[2 * y * w + 2 * x], b = p[2 * y * w + 2 * x + 1], c = p[(2 * y + 1) * w + 2 * x], d = p[(2 * y + 1) * w + 2 * x + 1];
            q[y * nw + x] = (a >> 2 & 0x3f3f3f) + (b >> 2 & 0x3f3f3f) + (c >> 2 & 0x3f3f3f) + (d >> 2 & 0x3f3f3f);
        }
        soften(q, nw, nh, 3, 3);
        int land = night ? 0x0c0d10 : 0xe4e6e8, tint = night ? 0x1c1f26 : 0xffffff;
        for (int i = 0; i < q.length; i++) {
            int out = 0xff;
            for (int k = 16; k >= 0; k -= 8) {
                float base = land >> k & 255, v = base + ((q[i] >> k & 255) - base) * VIVID;
                out = out << 8 | Math.round(Mat.clamp(v + ((tint >> k & 255) - v) * TINT, 0, 255));
            }
            q[i] = out;
        }
        return Bitmap.createBitmap(q, nw, nh, Bitmap.Config.ARGB_8888);
    }

    /** The same for a song's cover behind its card: its colours only, dark or light enough for the text on them. */
    static Bitmap cover(Bitmap cover, boolean night) {
        int w = 96, h = 28, nw = 242, nh = 70, tint = night ? 0x14161b : 0xffffff;
        int[] p = new int[w * h], out = new int[nw * nh];
        Bitmap.createScaledBitmap(cover, w, h, true).getPixels(p, 0, w, 0, 0, w, h);
        soften(p, w, h, 7, 3);
        for (int i = 0; i < p.length; i++) {
            float r = p[i] >> 16 & 255, g = p[i] >> 8 & 255, b = p[i] & 255, l = .3f * r + .59f * g + .11f * b;
            float to = night ? Math.min(l, 56) : Math.max(l, 214), vivid = 1.35f * (night ? to / Math.max(l, 1) : (255 - to) / Math.max(255 - l, 1));
            p[i] = tone(to + (r - l) * vivid, tint >> 16 & 255) << 16 | tone(to + (g - l) * vivid, tint >> 8 & 255) << 8 | tone(to + (b - l) * vivid, tint & 255);
        }
        java.util.Random random = new java.util.Random(3);
        for (int y = 0; y < nh; y++) for (int x = 0; x < nw; x++) {
            float u = x * (w - 1f) / (nw - 1), v = y * (h - 1f) / (nh - 1), noise = random.nextFloat(); // hides the steps of a slow passage
            int i = Math.min((int) u, w - 2), j = Math.min((int) v, h - 2), at = j * w + i, c = 0xff;
            u -= i;
            v -= j;
            for (int k = 16; k >= 0; k -= 8) c = c << 8 | Math.min(255, (int) (Mat.lerp(Mat.lerp(p[at] >> k & 255, p[at + 1] >> k & 255, u), Mat.lerp(p[at + w] >> k & 255, p[at + w + 1] >> k & 255, u), v) + noise));
            out[y * nw + x] = c;
        }
        return Bitmap.createBitmap(out, nw, nh, Bitmap.Config.ARGB_8888);
    }

    private static int tone(float v, int tint) { return Math.round(Mat.clamp(v + (tint - v) * .30f, 0, 255)); }

    /** Three times the mean of the neighbours is as good as a true Gaussian blur, and costs the same for any reach. */
    private static void soften(int[] p, int w, int h, int reach, int times) {
        int[] q = new int[p.length];
        for (int i = 0; i < times; i++) {
            mean(p, q, w, h, reach); // turns the picture on its side, so the second time does the other direction
            mean(q, p, h, w, reach);
        }
    }

    private static void mean(int[] in, int[] out, int w, int h, int reach) {
        int n = 2 * reach + 1;
        for (int y = 0; y < h; y++) {
            int line = y * w, r = 0, g = 0, b = 0;
            for (int x = -reach; x <= reach; x++) {
                int v = in[line + Math.max(0, Math.min(w - 1, x))];
                r += v >> 16 & 255; g += v >> 8 & 255; b += v & 255;
            }
            for (int x = 0; x < w; x++) {
                out[x * h + y] = (r + reach) / n << 16 | (g + reach) / n << 8 | (b + reach) / n;
                int v = in[line + Math.min(w - 1, x + reach + 1)], u = in[line + Math.max(0, x - reach)];
                r += (v >> 16 & 255) - (u >> 16 & 255); g += (v >> 8 & 255) - (u >> 8 & 255); b += (v & 255) - (u & 255);
            }
        }
    }
}
