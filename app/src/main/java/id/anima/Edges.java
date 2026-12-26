package id.anima;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;

/** Soft edges: shades that begin and end without a line. */
final class Edges {
    /** The floor under the car, by day and by night. */
    static final int DAY_BAR = 0xffecedee, NIGHT_BAR = 0xff08090b;

    /** Close enough together that the bends between them cannot be seen. */
    private static final float[] STOPS = new float[13];
    static { for (int i = 0; i < STOPS.length; i++) STOPS[i] = i / (STOPS.length - 1f); }
    private static final float SHADE = 112;

    private final Paint paint = new Paint();
    private Shader above;
    private int aboveOf;

    Edges() { paint.setDither(true); }

    static float channel(int color, int i) { return (color >> 16 - 8 * i & 255) / 255f; }

    /** Over the map: calm behind the clock and icons at the top. */
    void draw(Canvas c, float w, float drive, boolean night) {
        int top = 0;
        for (int i = 0; i < 3; i++) top |= Math.round(255 * CarScene.top(i, night ? 1 : 0, Mat.clamp(drive, 0, 1))) << 16 - 8 * i;
        if (above == null || top != aboveOf) {
            aboveOf = top;
            above = fade(top, .86f, SHADE, 0);
        }
        paint.setShader(above);
        c.drawRect(0, 0, w, SHADE, paint);
    }

    private Shader below;
    private int belowOf;
    private float belowHigh;

    /** At the foot, behind the bar there: what lies under it sinks into the dark, or into the light by day. */
    void foot(Canvas c, float w, float high, boolean night) {
        int color = night ? NIGHT_BAR : DAY_BAR;
        if (below == null || color != belowOf || high != belowHigh) {
            belowOf = color;
            belowHigh = high;
            below = fade(color & 0xffffff, .90f, 0, high * .92f);
        }
        paint.setShader(below);
        c.drawRect(0, 0, w, high, paint);
    }

    /** Softer at both ends than Mat.smooth: it begins and ends without a bend. */
    static float ease(float t) { return t * t * t * (t * (t * 6 - 15) + 10); }

    static Shader fade(int color, float y0, float y1) { return fade(color & 0xffffff, 1, y0, y1); }

    /** From nothing at y0 to the colour at y1, soft at both ends so no edge shows. */
    private static Shader fade(int rgb, float strength, float y0, float y1) {
        int[] colors = new int[STOPS.length];
        for (int i = 0; i < colors.length; i++) colors[i] = Math.round(255 * strength * ease(STOPS[i])) << 24 | rgb;
        return new LinearGradient(0, y0, 0, y1, colors, STOPS, Shader.TileMode.CLAMP);
    }
}
