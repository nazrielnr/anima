package id.anima;

/**
 * How the launcher is laid out on a screen of any size and shape. Everything is drawn in units of the layout; so many pixels make one of
 * them that the same things have room everywhere: 1365 x 800 units on the 1024 x 600 pixels of an ordinary head unit, more to the side on
 * a long one, more in height on a nearly square one. On an upright screen the map stands above the car instead of beside it.
 * No Android classes, so the PC can test it.
 */
final class Screen {
    /** The height of the status bar; more below Android's own one. HomeActivity sets it. */
    static int bar = StatusPainter.HEIGHT;
    /** The least that a screen lying on its side has to have: search, one card and the music side by side; and the cards of a route above them. */
    static final int WIDE = 1365, HIGH = 800, LOWEST = 700;
    /** The same for an upright one, and what it gets if there are enough pixels. */
    static final int NARROW = 900, UPRIGHT = 1100;
    private static final int FEW = 600;
    /** From this height for its width on a screen counts as upright. */
    private static final float TALL = 1.12f;

    /** Pixels for one unit. */
    final float scale;
    /** In units. */
    final int width, height;
    final boolean tall;

    private Screen(float scale, int width, int height, boolean tall) {
        this.scale = scale;
        this.width = width;
        this.height = height;
        this.tall = tall;
    }

    /** wide, high: pixels. size: how large the user wants everything, 1 is usual; no larger than there is room for. */
    static Screen of(int wide, int high, float size) {
        boolean tall = high > wide * TALL;
        float usual = tall ? wide / (float) (wide < FEW ? NARROW : UPRIGHT) : Math.min(high / (float) HIGH, wide / (float) WIDE);
        float s = Math.min(usual * size, largest(wide, high));
        return new Screen(s, Math.round(wide / s), Math.round(high / s), tall);
    }

    private static float largest(int wide, int high) { return high > wide * TALL ? wide / (float) NARROW : Math.min(high / (float) LOWEST, wide / (float) WIDE); }

    /** The largest size that still changes something on this screen. */
    static float most(int wide, int high) { return largest(wide, high) / of(wide, high, 1).scale; }
}
