package id.anima;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

/**
 * A small picture of a card's content that can be shown out of focus. The car's Android has no blur of its
 * own, so the picture is taken at a quarter of the size, where softening it costs next to nothing.
 */
final class Blur {
    private static final int LESS = 4;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private Bitmap taken, soft, heavy;
    float width, height;

    /** Draw the content on the canvas that is returned, at its usual size. */
    Canvas take(float w, float h) {
        width = w;
        height = h;
        soft = heavy = null; // made when they are needed
        taken = Bitmap.createBitmap((int) Math.ceil(w / LESS), (int) Math.ceil(h / LESS), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(taken);
        c.scale(1f / LESS, 1f / LESS);
        return c;
    }

    boolean empty() { return taken == null; }

    /** by: 0 almost sharp to 1 only patches of light. The picture is stretched to w x h. */
    void draw(Canvas c, float w, float h, float by, float alpha) {
        if (taken == null || alpha <= .004f) return;
        if (soft == null) {
            soft = soften(taken, 1);
            heavy = soften(soft, 5);
        }
        // Both together at full strength in the middle, so that the card does not become pale there.
        if (by < 1) part(c, soft, w, h, alpha * Mat.clamp(2 - 2 * by, 0, 1));
        if (by > 0) part(c, heavy, w, h, alpha * Mat.clamp(2 * by, 0, 1));
    }

    private void part(Canvas c, Bitmap b, float w, float h, float alpha) {
        src.set(0, 0, b.getWidth(), b.getHeight());
        dst.set(0, 0, w, h);
        paint.setAlpha(Math.round(alpha * 255));
        c.drawBitmap(b, src, dst, paint);
    }

    static Bitmap soften(Bitmap from, int r) {
        int w = from.getWidth(), h = from.getHeight();
        int[] p = new int[w * h], q = new int[w * h];
        from.getPixels(p, 0, w, 0, 0, w, h);
        for (int i = 0; i < p.length; i++) { // colours weighted by their cover, or edges turn dark
            int a = p[i] >>> 24;
            p[i] = a << 24 | (p[i] >> 16 & 255) * a / 255 << 16 | (p[i] >> 8 & 255) * a / 255 << 8 | (p[i] & 255) * a / 255;
        }
        for (int pass = 0; pass < 2; pass++) {
            box(p, q, w, h, r); // turns the picture on its side, so the second time does the other direction
            box(q, p, h, w, r);
        }
        for (int i = 0; i < p.length; i++) {
            int a = p[i] >>> 24;
            if (a == 0) p[i] = 0;
            else p[i] = a << 24 | Math.min(255, (p[i] >> 16 & 255) * 255 / a) << 16 | Math.min(255, (p[i] >> 8 & 255) * 255 / a) << 8 | Math.min(255, (p[i] & 255) * 255 / a);
        }
        return Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888);
    }

    /** The mean of 2r + 1 pixels along each line; outside there is nothing. */
    private static void box(int[] in, int[] out, int w, int h, int r) {
        int n = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int a = 0, d = 0, g = 0, b = 0, line = y * w;
            for (int x = -r; x < w; x++) {
                if (x + r < w) {
                    int v = in[line + x + r];
                    a += v >>> 24; d += v >> 16 & 255; g += v >> 8 & 255; b += v & 255;
                }
                if (x - r - 1 >= 0) {
                    int v = in[line + x - r - 1];
                    a -= v >>> 24; d -= v >> 16 & 255; g -= v >> 8 & 255; b -= v & 255;
                }
                if (x >= 0) out[x * h + y] = a / n << 24 | d / n << 16 | g / n << 8 | b / n;
            }
        }
    }
}
