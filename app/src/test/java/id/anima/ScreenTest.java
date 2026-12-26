package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ScreenTest {
    /** Displays that head units have, and some that they do not. */
    static final int[][] SIZES = {{800, 480}, {1024, 600}, {1280, 480}, {1280, 720}, {1280, 800}, {1920, 720}, {1920, 1080}, {2000, 1200}, {2560, 1600}, {1560, 720}, {2048, 480}, {2560, 720}, {1024, 768}, {1600, 1200},
            {1000, 1000}, {768, 1024}, {600, 1024}, {720, 1280}, {1080, 1920}, {1200, 1920}, {480, 1280}, {1080, 2340}, {1536, 2048}};

    @Test public void everythingFits() {
        for (int[] s : SIZES) for (float size : new float[]{.7f, 1, 1.5f}) {
            Screen x = Screen.of(s[0], s[1], size);
            String at = s[0] + "x" + s[1] + " at " + size;
            assertTrue(at, x.scale > 0);
            assertEquals(at, s[0], x.width * x.scale, x.scale);
            assertEquals(at, s[1], x.height * x.scale, x.scale);
            assertTrue(at + ": " + x.width, x.width >= (x.tall ? Screen.NARROW : 1200));
            assertTrue(at + ": " + x.height, x.height >= Screen.LOWEST - 1);
        }
    }

    @Test public void upright() {
        assertTrue(Screen.of(768, 1024, 1).tall);
        assertTrue(Screen.of(1080, 1920, 1).tall);
        assertFalse(Screen.of(1024, 600, 1).tall);
        assertFalse(Screen.of(1024, 768, 1).tall);
    }

    @Test public void asOnTheFirstCar() {
        Screen s = Screen.of(1024, 600, 1);
        assertEquals(1365, s.width);
        assertEquals(800, s.height);
        assertEquals(.75f, s.scale, .001f);
    }
}
