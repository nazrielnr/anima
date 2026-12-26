package id.anima;

import android.graphics.Typeface;

/** Colours and type: white by day, near black by night, plain surfaces, small corners. Colour is reserved for meaning: green lamp on, red warning, blue action. */
final class Theme {
    /** Pixels of the screen for one unit of the layout, see Screen; HomeActivity sets it. */
    static float scale = .75f;
    /** The colour of what can be done, chosen by the user; 0: the usual blue. */
    static int accent;
    static Typeface regular = Typeface.DEFAULT, medium = Typeface.DEFAULT;

    /** The corners of cards and buttons on them. */
    static final int ROUND = 11, INNER = 8;

    /** outline: around what stands over the road. */
    int ink, second, faint, outline, card, line, rim, green, red, blue, amber;
    boolean night;

    static Theme day() {
        Theme t = new Theme();
        t.ink = 0xff171a20; t.second = 0xff5c5e62; t.faint = 0xff94989d; t.outline = 0xffffffff;
        t.card = 0xffffffff; t.line = 0x1c171a20; t.rim = 0x21171a20;
        t.green = 0xff12873f; t.red = 0xffd92d20; t.blue = accent != 0 ? accent : 0xff3e6ae1; t.amber = 0xffb26200;
        return t;
    }

    static Theme dark() {
        Theme t = new Theme();
        t.night = true;
        t.ink = 0xfff5f6f8; t.second = 0xff9ba0aa; t.faint = 0xff6c717b; t.outline = Edges.NIGHT_BAR;
        t.card = 0xff14161b; t.line = 0x1affffff; t.rim = 0x20ffffff;
        t.green = 0xff33c768; t.red = 0xffff5348; t.blue = accent != 0 ? accent : 0xff4c7dff; t.amber = 0xffffb627;
        return t;
    }

    static int alpha(int color, float a) {
        return Math.round((color >>> 24) * Mat.clamp(a, 0, 1)) << 24 | color & 0xffffff;
    }
}
