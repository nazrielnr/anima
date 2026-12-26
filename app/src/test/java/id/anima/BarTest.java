package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/** The status bar while views come and go: nothing lies over anything else, and everything goes straight to its place. */
public class BarTest {
    private static final float NOTHING = 71, K = 1 - (float) Math.exp(-11 / 60f);

    private float row;

    private Bar bar(float width) {
        Bar b = new Bar();
        b.width = width;
        b.clock = 130;
        b.date = 160;
        b.weather = 110;
        b.links = 160;
        b.last = width - 190;
        b.line = width * .45f;
        b.calm = true;
        b.row = row = NOTHING;
        b.step(1);
        return b;
    }

    private void open(Bar b, int goal, int tabs) {
        b.parted = goal > 0;
        b.full = goal > 1;
        b.calm = tabs == 0;
        b.row = NOTHING + (goal > 0 && tabs > 0 ? 94 : 0) + (tabs == 0 ? 0 : 68 * (tabs + 1));
    }

    private void apart(Bar b) {
        float end = b.row() + row, group = b.group(end), car = b.car(end);
        assertTrue("the date under the row", b.clock <= b.row() + .01f);
        assertTrue(end + " runs into " + group, group >= end - .01f);
        assertTrue(car >= b.groupEnd(end) + Bar.AIR * b.net - .01f);
    }

    @Test public void oneWay() {
        for (float width : new float[]{1280, 1422, 1920, 2844}) for (int goal = 1; goal <= 2; goal++) for (int tabs = 0; tabs < 3; tabs++) {
            Bar b = bar(width);
            assertEquals(1, b.dated, 0);
            for (int to : new int[]{goal, 0}) {
                open(b, to, to == 0 ? 0 : tabs);
                float r = b.row(), g = b.group(0), d = b.dated;
                int rowWay = 0, groupWay = 0;
                for (int i = 0; i < 200; i++) {
                    b.step(K);
                    row += (b.row - row) * K;
                    apart(b);
                    if (Math.abs(b.row() - r) > .3f) {
                        assertTrue("the row turns round", rowWay == 0 || rowWay == (b.row() > r ? 1 : -1));
                        rowWay = b.row() > r ? 1 : -1;
                    }
                    if (Math.abs(b.group(0) - g) > .3f) {
                        assertTrue("weather and connections turn round", groupWay == 0 || groupWay == (b.group(0) > g ? 1 : -1));
                        groupWay = b.group(0) > g ? 1 : -1;
                    }
                    assertTrue("a jump", Math.abs(b.row() - r) < 60 && Math.abs(b.group(0) - g) < width * .2f);
                    r = b.row();
                    g = b.group(0);
                }
            }
            assertEquals("the date is back", 1, b.dated, 0);
        }
    }

    /** While the edge is pulled they go along with it, and end before it. */
    @Test public void withTheEdge() {
        Bar b = bar(1422);
        open(b, 1, 1);
        for (int i = 0; i < 200; i++) b.step(1);
        row = b.row;
        for (float line = 640; line < 940; line += 7) {
            b.line = line;
            b.step(K);
            apart(b);
        }
        assertEquals(b.line - Bar.MARGIN, b.groupEnd(b.row() + row), 2);
    }

    /** An upright screen with many views, lamps and the lever: something has to go, and it comes back. */
    @Test public void tooNarrow() {
        Bar b = bar(1080);
        for (int tabs = 0; tabs < 7; tabs++) {
            open(b, 1, tabs);
            b.last = 1080 - 190 - 92;
            for (int i = 0; i < 200; i++) {
                b.step(K);
                row += (b.row - row) * K;
            }
            float end = b.row() + row;
            assertTrue("the weather goes first, the connections last", b.sky <= b.tank && b.tank <= b.net);
            if (b.net == 1) assertTrue(tabs + ": the fuel lies under the lamps", b.car(end) + Bar.FUEL * b.tank <= b.last - Bar.AIR + .1f);
        }
        assertEquals(0, b.sky, 0);
        open(b, 0, 0);
        b.last = 1080 - 190;
        for (int i = 0; i < 200; i++) b.step(K);
        assertEquals(1, b.sky, 0);
        assertEquals(1, b.net, 0);
    }

    @Test public void storm() {
        Random r = new Random(8);
        for (int seed = 0; seed < 400; seed++) {
            Bar b = bar(1280 + r.nextInt(1600));
            for (int n = 0; n < 12; n++) {
                open(b, r.nextInt(3), r.nextInt(4));
                b.line = b.width * (.34f + r.nextFloat() * .3f);
                for (int i = r.nextInt(40); i > 0; i--) {
                    b.step(K);
                    row += (b.row - row) * K;
                    apart(b);
                }
            }
            for (int i = 0; i < 200 && b.step(K); i++) assertTrue(i < 199);
        }
    }
}
