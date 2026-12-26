package id.anima;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/**
 * The surfaces of what stands beside the road, painted by the app itself: leaves, palm fronds, roof tiles, plaster, bark
 * and windows on one picture, grass on another. So a few large triangles look like many small things, which is the
 * cheap way on the head unit's small graphics chip (Mali-G31). No Android classes.
 */
final class RoadsideArt {
    static final int SIZE = 512, LAWN = 256;
    /** Places on the picture: left, top, right, bottom in pixels, without the rim into which the neighbours bleed when it is seen small. */
    static final int[] LEAF = {0, 0, 256, 256}, LONG = {256, 0, 512, 256}, FROND = {0, 256, 256, 384}, ROOF = {256, 256, 384, 384}, WALL = {384, 256, 512, 384},
            BARK = {0, 384, 64, 512}, WINDOW = {64, 384, 128, 448}, DOOR = {64, 448, 128, 512}, SHUTTER = {128, 384, 256, 512}, PLAIN = {256, 384, 320, 448};

    private final int size;
    private final float[] rgb;
    private final float[] alpha;
    private final Random random = new Random(5);
    /** Where may be painted; wrap: what leaves the picture comes in again at the other side. */
    private int[] in;
    private boolean wrap;

    private RoadsideArt(int size) {
        this.size = size;
        rgb = new float[size * size * 3];
        alpha = new float[size * size];
    }

    /** RGBA, SIZE x SIZE. */
    static ByteBuffer things() {
        RoadsideArt a = new RoadsideArt(SIZE);
        a.leaves();
        a.longLeaves();
        a.frond();
        a.roof();
        a.wall();
        a.bark();
        a.window();
        a.door();
        a.shutter();
        a.area(PLAIN, .82f, .82f, .82f);
        return a.bytes();
    }

    /** RGBA, LAWN x LAWN, goes on without a seam at every side. */
    static ByteBuffer lawn() {
        RoadsideArt a = new RoadsideArt(LAWN);
        a.in = new int[]{0, 0, LAWN, LAWN};
        a.wrap = true;
        a.area(a.in, .34f, .36f, .30f);
        for (int i = 0; i < 5200; i++) {
            float l = .36f + .5f * a.random.nextFloat() * i / 5200, dry = a.random.nextInt(9) == 0 ? .22f : 0;
            a.leaf(a.random.nextFloat() * LAWN, a.random.nextFloat() * LAWN, a.random.nextFloat() * 6.28f, 7 + 9 * a.random.nextFloat(), 1.1f + .6f * a.random.nextFloat(), l + dry, l + dry * .6f, l * .82f, 0);
        }
        return a.bytes();
    }

    private ByteBuffer bytes() {
        ByteBuffer b = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < size * size; i++) {
            for (int c = 0; c < 3; c++) b.put((byte) Math.round(255 * Mat.clamp(rgb[3 * i + c], 0, 1)));
            b.put((byte) Math.round(255 * Mat.clamp(alpha[i], 0, 1)));
        }
        b.rewind();
        return b;
    }

    // ---- brushes

    private void mix(int x, int y, float r, float g, float b, float k) {
        int i = (y * size + x) * 3;
        rgb[i] += (r - rgb[i]) * k;
        rgb[i + 1] += (g - rgb[i + 1]) * k;
        rgb[i + 2] += (b - rgb[i + 2]) * k;
    }

    private void area(int[] a, float r, float g, float b) {
        for (int y = a[1]; y < a[3]; y++) for (int x = a[0]; x < a[2]; x++) {
            mix(x, y, r, g, b, 1);
            alpha[y * size + x] = 1;
        }
    }

    private void rect(float x0, float y0, float x1, float y1, float r, float g, float b, float k) {
        for (int y = Math.max(0, (int) y0); y < Math.min(size, y1); y++) for (int x = Math.max(0, (int) x0); x < Math.min(size, x1); x++) mix(x, y, r, g, b, k);
    }

    /** A leaf from its stem at x, y on, pointed at both ends, one half in the light. cover: how much of what is behind it, 0 leaves the picture open there. */
    private void leaf(float x, float y, float turn, float length, float half, float r, float g, float b, float cover) {
        float c = (float) Math.cos(turn), s = (float) Math.sin(turn), ex = x + c * length, ey = y + s * length;
        int x0 = (int) Math.floor(Math.min(x, ex) - half - 1), x1 = (int) Math.ceil(Math.max(x, ex) + half + 1), y0 = (int) Math.floor(Math.min(y, ey) - half - 1), y1 = (int) Math.ceil(Math.max(y, ey) + half + 1);
        for (int py = y0; py <= y1; py++) for (int px = x0; px <= x1; px++) {
            float dx = px + .5f - x, dy = py + .5f - y, along = (dx * c + dy * s) / length, off = dy * c - dx * s;
            if (along <= 0 || along >= 1) continue;
            float w = half * 2.05f * (float) Math.sqrt(along) * (1 - along) * (1 + along * .55f), k = Mat.clamp(w - Math.abs(off) + .5f, 0, 1);
            if (k <= 0) continue;
            int qx = px, qy = py;
            if (wrap) {
                qx = Math.floorMod(px, size);
                qy = Math.floorMod(py, size);
            } else if (px < in[0] || py < in[1] || px >= in[2] || py >= in[3]) continue;
            float light = (off * c > 0 ? 1.07f : .90f) * (.86f + .2f * along);
            if (half > 3 && Math.abs(off) < .9f) light *= 1.13f; // its middle vein
            mix(qx, qy, r * light, g * light, b * light, k);
            int i = qy * size + qx;
            alpha[i] = Math.max(alpha[i], k * cover);
        }
    }

    /** Smooth spots of about so many pixels, -1 to 1, without a seam after n of them. */
    private static float spots(float x, float y, int n, int seed) {
        int i = (int) Math.floor(x), j = (int) Math.floor(y);
        float f = x - i, g = y - j;
        f = f * f * (3 - 2 * f);
        g = g * g * (3 - 2 * g);
        return Mat.lerp(Mat.lerp(hash(i, j, n, seed), hash(i + 1, j, n, seed), f), Mat.lerp(hash(i, j + 1, n, seed), hash(i + 1, j + 1, n, seed), f), g);
    }

    private static float hash(int x, int y, int n, int seed) {
        int h = Math.floorMod(x, n) * 374761393 + Math.floorMod(y, n) * 668265263 + seed * 1274126177;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xffff) / 32767.5f - 1;
    }

    // ---- what grows

    /** Behind the leaves the colour goes on where the picture is open, so that no light rim shows around them from afar. */
    private void leaves() {
        in = LEAF;
        for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) mix(x, y, .34f, .38f, .28f, 1);
        for (int i = 0; i < 500; i++) one(i / 500f * .3f, 130, 40, 0);
        for (int i = 0; i < 250; i++) one(.12f + .88f * i / 250, 104 - 20f * i / 250, 38, 1);
    }

    private void one(float light, float reach, float length, float cover) {
        double a = random.nextFloat() * 2 * Math.PI;
        float d = (float) Math.sqrt(random.nextFloat()) * reach, l = .40f + .42f * light + .14f * random.nextFloat(), warm = .04f * random.nextFloat() + .04f * light;
        // They lie every way in the middle and point outwards at the rim; x, y is the middle of the leaf.
        float turn = (float) a + (random.nextFloat() - .5f) * (d < 45 ? 6.28f : 2.4f), long_ = length * .4f;
        float x = 128 + (float) Math.cos(a) * d - (float) Math.cos(turn) * long_, y = 128 + (float) Math.sin(a) * d - (float) Math.sin(turn) * long_;
        leaf(x, y, turn, length * (.62f + .5f * random.nextFloat()), 6.2f + 2.6f * random.nextFloat(), l + warm, l + warm * .8f, l * .80f, cover);
    }

    /** Hanging, as on the slender trees along Indonesian streets. */
    private void longLeaves() {
        in = LONG;
        for (int y = 0; y < 256; y++) for (int x = 256; x < 512; x++) mix(x, y, .32f, .37f, .27f, 1);
        for (int i = 0; i < 520; i++) {
            float k = Math.max(0, i - 260) / 260f, l = .36f + .40f * k + .16f * random.nextFloat(), u = random.nextFloat() - .5f, v = random.nextFloat();
            boolean behind = i < 260;
            float wide = behind ? 256 : 176 * (.45f + .55f * (float) Math.sin(Math.PI * (.12f + .8f * v)));
            leaf(384 + u * wide, 6 + v * (behind ? 240 : 168), 1.57f - u * 1.5f + (random.nextFloat() - .5f) * .7f, 46 + 28 * random.nextFloat(), 4.4f + 2 * random.nextFloat(), l + .05f, l + .04f, l * .74f, behind ? 0 : 1);
        }
    }

    /** From its stem at the left to its tip at the right. */
    private void frond() {
        in = FROND;
        for (int y = 256; y < 384; y++) for (int x = 0; x < 256; x++) mix(x, y, .36f, .40f, .28f, 1);
        for (int i = 0; i < 108; i++) {
            float t = i / 108f, long_ = 74 * (float) Math.pow(Math.sin(Math.PI * (.10f + .84f * t)), .6), l = .48f + .28f * random.nextFloat() + .12f * t;
            for (int side = -1; side < 2; side += 2) leaf(6 + t * 226, 320, side * (1.12f - .55f * t + .16f * (random.nextFloat() - .5f)), long_ * (.86f + .2f * random.nextFloat()), 3.1f, l + .04f, l + .03f, l * .70f, 1);
        }
        for (int x = 2; x < 240; x++) for (int y = 318; y < 322; y++) {
            mix(x, y, .80f, .80f, .56f, .8f);
            alpha[y * size + x] = 1;
        }
    }

    // ---- what is built

    private void roof() {
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
            int row = y * 10 / 128;
            float in = y * 10 / 128f - row, u = x * 12 / 128f, col = u - (int) u, bow = (float) Math.sin(Math.PI * col); // tiles are round across, each lies over the one below
            float l = (.44f + .34f * bow) * (1 - .55f * (float) Math.exp(-in * 7)) * (.9f + .1f * in) + .07f * hash((int) u, row, 12, 3) + .05f * spots(x / 16f, y / 16f, 8, 7);
            int px = ROOF[0] + x, py = ROOF[1] + y;
            mix(px, py, l * 1.06f, l, l * .96f, 1);
            alpha[py * size + px] = 1;
        }
    }

    private void wall() {
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
            float l = .80f + .035f * spots(x / 32f, y / 32f, 4, 1) + .025f * spots(x / 8f, y / 8f, 16, 2) + .02f * hash(x, y, 128, 4);
            l -= .10f * (float) Math.exp(-y / 9f) * (1 + spots(x / 5f, 0, 26, 9)) + .16f * (float) Math.exp(-(127 - y) / 12f); // rain from above, dirt from below
            int px = WALL[0] + x, py = WALL[1] + y;
            mix(px, py, l, l * .99f, l * .97f, 1);
            alpha[py * size + px] = 1;
        }
    }

    private void bark() {
        for (int y = 0; y < 128; y++) for (int x = 0; x < 64; x++) {
            float l = .58f + .20f * spots(x / 4f, y / 20f, 16, 5) + .10f * spots(x / 2f, y / 7f, 32, 6) + .05f * hash(x, y, 128, 8);
            int py = BARK[1] + y;
            mix(x, py, l, l * .95f, l * .88f, 1);
            alpha[py * size + x] = 1;
        }
    }

    /** White frame, glass that mirrors the sky above and is dark below, a curtain at each side. */
    private void window() {
        area(WINDOW, .90f, .90f, .89f);
        for (int half = 0; half < 2; half++) {
            int x0 = WINDOW[0] + 6 + half * 27, x1 = x0 + 25;
            for (int y = WINDOW[1] + 6; y < WINDOW[3] - 7; y++) for (int x = x0; x < x1; x++) {
                float t = (y - WINDOW[1]) / 64f, l = Mat.lerp(.46f, .20f, t) + ((x - x0 + (y - WINDOW[1]) * .6f) % 38 < 9 ? .07f : 0);
                mix(x, y, l * .88f, l * .97f, l * 1.10f, 1);
                int edge = half == 0 ? x - x0 : x1 - 1 - x;
                if (edge < 9) mix(x, y, .62f, .59f, .54f, .55f + .2f * (float) Math.sin(edge * 1.6f));
            }
        }
        rect(WINDOW[0], WINDOW[3] - 5, WINDOW[2], WINDOW[3], .70f, .70f, .69f, 1);
    }

    private void door() {
        area(DOOR, .50f, .36f, .25f);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) mix(DOOR[0] + x, DOOR[1] + y, .34f, .23f, .15f, .35f + .3f * spots(x / 3f, y / 16f, 64, 12));
        for (int i = 0; i < 4; i++) {
            float x = DOOR[0] + 8 + i % 2 * 26, y = DOOR[1] + 6 + i / 2 * 28;
            rect(x, y, x + 22, y + 24, .24f, .16f, .10f, .7f);
            rect(x + 2, y + 2, x + 21, y + 23, .52f, .37f, .25f, .8f);
        }
        rect(DOOR[0], DOOR[1], DOOR[0] + 4, DOOR[3], .86f, .85f, .82f, 1);
        rect(DOOR[2] - 4, DOOR[1], DOOR[2], DOOR[3], .86f, .85f, .82f, 1);
        rect(DOOR[0], DOOR[1], DOOR[2], DOOR[1] + 4, .86f, .85f, .82f, 1);
    }

    /** The folding steel door of a shop. */
    private void shutter() {
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
            float l = .66f + .13f * (float) Math.sin(y * 2 * Math.PI / 6.4) + .04f * spots(x / 16f, y / 32f, 8, 14) - .10f * (float) Math.exp(-(127 - y) / 9f);
            int px = SHUTTER[0] + x, py = SHUTTER[1] + y;
            mix(px, py, l * .97f, l * .99f, l * 1.02f, 1);
            alpha[py * size + px] = 1;
        }
    }
}
