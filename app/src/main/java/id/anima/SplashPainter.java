package id.anima;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * The opening: the sign of the car's make grows out of its middle, light runs over it while the launcher gets ready,
 * and all of it goes over into the launcher.
 */
final class SplashPainter {
    /** Draws the status bar, which is there from the first picture and stays when the opening goes. */
    interface Bar { void bar(Canvas c); }

    /** Seconds until all of it stands, and for the way over to the launcher. */
    static final float WHOLE = 1.35f, LEAVE = .5f;
    private static final float ALL_WIDE = 330, ALL_HIGH = 150;
    /** Half the width of the light that runs over the badge, its lean, and how long it takes from one time to the next. */
    private static final float BEAM = 70, LEAN = 46, AGAIN = 1.7f;

    private final Paint ground = new Paint(), ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path badge = new Path();
    private android.graphics.Bitmap picture;
    private Shader sky, glow, metal;
    private float madeW, madeH;
    private boolean madeNight;

    SplashPainter() {
        ground.setDither(true);
        ink.setDither(true);
    }

    /** What is seen: the sign of a make, or a picture of the user's own. */
    void sign(Brand b, android.graphics.Bitmap own) {
        badge.set(b.shape(ALL_WIDE, ALL_HIGH));
        badge.offset(ALL_WIDE / 2, ALL_HIGH / 2);
        picture = own;
    }

    /** t: seconds since the beginning. out: 0 to 1, the way over to the launcher. */
    void draw(Canvas c, float w, float h, boolean night, float t, float out, Bar bar) {
        float stay = 1 - Edges.ease(Mat.clamp((out - .3f) / .7f, 0, 1)), sign = 1 - Edges.ease(Mat.clamp(out / .5f, 0, 1));
        if (stay == 1) {
            ground(c, w, h, night, 1);
            bar.bar(c);
        } else {
            c.save();
            c.clipRect(0, Screen.bar, w, h);
            ground(c, w, h, night, stay);
            c.restore();
            // Ground and writing of the bar go as one, over the same writing of the launcher: so it stands still.
            c.saveLayerAlpha(0, 0, w, Screen.bar, Math.round(255 * stay));
            c.clipRect(0, 0, w, Screen.bar);
            ground(c, w, h, night, 1);
            bar.bar(c);
            c.restore();
        }
        if (sign <= 0) return;
        if (metal == null) metal = new LinearGradient(0, 0, 0, ALL_HIGH, new int[]{night ? 0xffffffff : 0xff465160, night ? 0xffe3e8f0 : 0xff2c343f, night ? 0xffb9c2cf : 0xff1b2129},
                new float[]{0, .5f, 1}, Shader.TileMode.CLAMP);

        int light = night ? 0x8fb4ff : 0x3e6ae1;
        float beam = (t - .95f) / AGAIN, at = beam < 0 ? -1 : (beam - (float) Math.floor(beam)) / .62f; // then a rest until the next
        float x = Mat.lerp(-BEAM - LEAN, ALL_WIDE + BEAM, Edges.ease(Mat.clamp(at, 0, 1)));
        Shader ray = at < 0 || at > 1 ? null : new LinearGradient(x - BEAM, 0, x + BEAM, LEAN,
                new int[]{night ? light : 0xffffff, (night ? 0xb0 : 0x78) << 24 | (night ? light : 0xffffff), night ? light : 0xffffff}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP);
        float size = 1 + .05f * Edges.ease(out);
        c.save();
        c.translate(w / 2, h * .46f);
        c.scale(size, size);
        c.translate(-ALL_WIDE / 2, -ALL_HIGH / 2);
        float in = Mat.clamp((t - .1f) / .8f, 0, 1), on = Edges.ease(in) * sign, half = ALL_WIDE / 2 * Edges.ease(Mat.clamp(in * 1.25f, 0, 1));
        if (on > 0 && picture != null) {
            float k = Math.min(w * .6f / picture.getWidth(), h * .5f / picture.getHeight()), pw = picture.getWidth() * k / 2, ph = picture.getHeight() * k / 2;
            ink.setAlpha(Math.round(255 * on));
            ink.setFilterBitmap(true);
            c.drawBitmap(picture, null, new android.graphics.RectF(ALL_WIDE / 2 - pw, ALL_HIGH / 2 - ph, ALL_WIDE / 2 + pw, ALL_HIGH / 2 + ph), ink);
        } else if (on > 0) {
            c.clipRect(ALL_WIDE / 2 - half, 0, ALL_WIDE / 2 + half, ALL_HIGH);
            ink.setShader(metal);
            ink.setAlpha(Math.round(255 * on));
            c.drawPath(badge, ink);
            ink.setShader(null);
            float lit = (1 - Mat.smooth(in)) * on; // comes up in the light and then takes its own colour
            if (lit > .004f) {
                ink.setColor(Math.round(255 * lit) << 24 | light);
                c.drawPath(badge, ink);
            }
            if (ray != null) {
                ink.setShader(ray);
                ink.setAlpha(Math.round(255 * on));
                c.drawPath(badge, ink);
                ink.setShader(null);
            }
        }
        c.restore();
    }

    private void ground(Canvas c, float w, float h, boolean night, float a) {
        int bar = night ? Edges.NIGHT_BAR : Edges.DAY_BAR;
        if (sky == null || w != madeW || h != madeH || night != madeNight) {
            madeW = w; madeH = h; madeNight = night;
            metal = null;
            // The same three colours as res/drawable/opening.xml, which the car shows before the first picture.
            sky = new LinearGradient(0, 0, 0, h, new int[]{night ? 0xff0a0b0e : 0xffe2e4e6, night ? 0xff0b0c10 : 0xffe7e9ea, bar}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP);
            int g = night ? 0x2a3140 : 0xffffff;
            int[] colors = new int[12];
            float[] at = new float[colors.length];
            for (int i = 0; i < at.length; i++) {
                at[i] = i / (at.length - 1f);
                colors[i] = Math.round((night ? 0x5c : 0xb0) * (1 - Edges.ease(at[i]))) << 24 | g;
            }
            glow = new RadialGradient(w / 2, h * .46f, h * .53f, colors, at, Shader.TileMode.CLAMP);
        }
        int alpha = Math.round(255 * a);
        ground.setAlpha(alpha);
        ground.setShader(sky);
        c.drawRect(0, 0, w, h, ground);
        ground.setShader(glow);
        c.drawRect(0, 0, w, h, ground);
        ground.setShader(null);
    }
}
