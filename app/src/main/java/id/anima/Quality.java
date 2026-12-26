package id.anima;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How much the graphics chip has to do, as in a game: four levels, and one that finds out by itself which of them this head unit can keep up.
 * What is seen stays the same picture on all of them; it only gets simpler. No Android classes, so the PC can test it.
 */
final class Quality {
    static final int SAVER = 0, LOW = 1, MEDIUM = 2, HIGH = 3, AUTO = -1;
    static final String[] NAMES = {"saver", "low", "medium", "high"};

    /** What counts now. Written on the UI thread, read by all. */
    static volatile Quality now = new Quality(HIGH);

    final int level;
    /** The 3D picture has at most so many pixels and is stretched to the size of the screen; samples for smooth edges; pictures a second on the road. */
    int pixels, samples, fps;
    /** And at most this part of its width and height. */
    float share = 1;
    /** The floor mirrors the parked car; every n-th row of dots on the hills; how much stands beside the road: 0 nothing, 1 some, 2 all; the road's shape comes from the map; the cards are frosted glass, and where Android can, made by the graphics chip in every picture, see Lens. */
    boolean mirror, road, glass, lens;
    int dots, beside;
    /** Pictures a second of the map, in peace and while it is moved; and how often at least the glass follows it, ms. */
    int mapCalm, mapFast, glassMs;

    Quality(int level) {
        this.level = level;
        boolean saver = level <= SAVER, low = level <= LOW, high = level >= HIGH;
        pixels = saver ? 380_000 : low ? 620_000 : high ? 2_600_000 : 1_150_000;
        samples = saver ? 0 : low ? 2 : 4;
        fps = saver ? 20 : low ? 30 : 60;
        mirror = !saver;
        dots = low ? 2 : 1;
        beside = saver ? 0 : low ? 1 : 2;
        road = !saver;
        glass = !saver;
        lens = !low;
        mapCalm = saver ? 12 : low ? 20 : 30;
        mapFast = saver ? 25 : low ? 40 : 60;
        glassMs = low ? 200 : 80;
    }

    static int level(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return i;
        return AUTO;
    }

    /** By how much the 3D picture is smaller than its place on the screen. */
    float scale(int width, int height) {
        float all = (float) width * height;
        return Math.min(share, all <= pixels ? 1 : (float) Math.sqrt(pixels / all));
    }

    // ---- which level suits a chip that has not been measured yet

    /** Families of graphics chips in head units and how much they do, roughly: 1 is a Mali-G31 MP2. */
    private static final Object[][] CHIPS = {
            {"mali-4[05]0", .2f}, {"mali-t(6|72)", .6f}, {"mali-t(82|83)", .8f}, {"mali-t76", 2f}, {"mali-t8[68]", 2.8f},
            {"mali-g31", 1f}, {"mali-g5[12]", 2.4f}, {"mali-g57", 3.5f}, {"mali-g68", 7f}, {"mali-g(7[1-9]|6[1-9]|[3-9]\\d\\d)", 14f}, {"immortalis", 30f}, {"xclipse", 20f},
            {"adreno.*\\b[34]\\d\\d\\b", 1.2f}, {"adreno.*\\b50\\d\\b", 1.6f}, {"adreno.*\\b5[1-3]\\d\\b", 5f}, {"adreno.*\\b5[4-9]\\d\\b", 10f},
            {"adreno.*\\b61[0-5]\\b", 5f}, {"adreno.*\\b6(1[6-9]|2\\d)\\b", 8f}, {"adreno.*\\b6[3-9]\\d\\b", 18f}, {"adreno.*\\b[78]\\d\\d\\b", 25f},
            {"(powervr|img).*(ge8|8322|ge63)", 1f}, {"powervr.*(g6|gx6)", 1.5f}, {"powervr.*gm9", 6f}, {"powervr.*sgx", .2f}, {"vivante|gc\\d{3,4}", 1f}, {"tegra", 6f}, {"intel|geforce|radeon|nvidia|amd|angle", 12f}};

    /** How much this chip does, or a careful guess. renderer: what OpenGL calls it. */
    static float power(String renderer) {
        String r = renderer == null ? "" : renderer.toLowerCase(Locale.ROOT);
        for (Object[] c : CHIPS) {
            Matcher m = Pattern.compile((String) c[0]).matcher(r);
            if (m.find()) return (Float) c[1];
        }
        return 1.6f;
    }

    /** megabytes: of memory; cores: of the processor. */
    static int guess(String renderer, int width, int height, int cores, int megabytes) {
        float each = power(renderer) / Math.max(.3f, width * height / 1e6f); // for each million pixels of the screen
        int level = each >= 4.5f ? HIGH : each >= 1.3f ? MEDIUM : each >= .35f ? LOW : SAVER;
        if (megabytes > 0 && megabytes < 1400 || cores > 0 && cores < 4) level = Math.min(level, LOW);
        else if (megabytes > 0 && megabytes < 2200) level = Math.min(level, MEDIUM);
        return level;
    }
}
