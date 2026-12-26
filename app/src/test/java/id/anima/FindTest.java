package id.anima;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Finding signals nobody has described, as in the launcher's own mapping. tools/tests does the same with tools/rules.py. */
public class FindTest {
    private final Random r = new Random(5);

    /** A box that says a counter, a door bit, the speed and the gear, with a head, a length and a checksum. */
    private byte[] message(int door, int kmh, int gear) {
        byte[] b = {0x2e, 0x21, 5, (byte) (0x80 | door << 3), (byte) (kmh * 10 >> 8), (byte) (kmh * 10), (byte) gear, (byte) r.nextInt(256), 0};
        int sum = 0;
        for (int i = 1; i < 8; i++) sum += b[i];
        b[8] = (byte) (sum ^ 0xff);
        return b;
    }

    private void say(Finder f, int door, int kmh, int gear) {
        for (int i = 0; i < 25; i++) {
            byte[] b = message(door, kmh, gear);
            f.bytes("box", -1, b, b.length);
        }
    }

    private static float read(JSONObject rule, byte[] b) throws Exception { return new Rule(new JSONObject(rule.toString())).read(b, b.length); }

    @Test public void flag() throws Exception {
        Finder f = new Finder("door_fl", Finder.FLAG);
        for (int i = 0; i < 4; i++) {
            f.begin(i % 2, "");
            say(f, i % 2, 0, 1);
            f.rest();
            say(f, r.nextInt(2), 0, 1); // the hand on its way
        }
        List<Finder.Found> all = f.find();
        assertFalse(all.isEmpty());
        assertEquals(1, read(all.get(0).rule, message(1, 40, 3)), 0);
        assertEquals(0, read(all.get(0).rule, message(0, 40, 3)), 0);
    }

    @Test public void lever() throws Exception {
        Finder f = new Finder("gear", Finder.PLACE);
        int[] places = {CarState.PARK, CarState.REVERSE, CarState.NEUTRAL, CarState.DRIVE};
        for (int round = 0; round < 2; round++) for (int i = 0; i < 4; i++) {
            f.begin(places[i], "PRND".substring(i, i + 1));
            say(f, 0, 0, 1 << i);
            f.rest();
        }
        JSONObject best = f.find().get(0).rule;
        for (int i = 0; i < 4; i++) assertEquals(places[i], read(best, message(1, 0, 1 << i)), 0);
    }

    @Test public void number() throws Exception {
        Finder f = new Finder("speed", Finder.NUMBER);
        for (int kmh : new int[]{0, 20, 45, 80}) {
            f.begin(kmh, "");
            say(f, 0, kmh, 4);
            f.rest();
        }
        assertEquals(63, read(f.find().get(0).rule, message(0, 63, 4)), 1);
    }

    @Test public void nothingThere() {
        Finder f = new Finder("door_fl", Finder.FLAG);
        for (int i = 0; i < 4; i++) {
            f.begin(i % 2, "");
            say(f, 0, 0, 1);
        }
        assertTrue("noise is not offered", f.find().isEmpty());
    }

    @Test public void framing() throws Exception {
        List<byte[]> all = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            byte[] b = {0x2e, (byte) (0x20 + i % 3), (byte) (3 + i % 3), 0, 0, 0, 0, 0, 0};
            b = java.util.Arrays.copyOf(b, 4 + b[2]);
            for (int k = 3; k < b.length - 1; k++) b[k] = (byte) r.nextInt(256);
            int sum = 0;
            for (int k = 1; k < b.length - 1; k++) sum += b[k];
            b[b.length - 1] = (byte) (sum ^ 0xff);
            all.add(b);
        }
        JSONObject o = Framing.guess(all);
        assertEquals("2E", o.getString("head"));
        assertEquals("sum-inverted", o.getString("check"));
        Framing f = new Framing(o);
        for (byte[] b : all) assertEquals(b.length - 1, f.whole(b));
        all.get(0)[3]++;
        assertEquals("a disturbed one", 0, f.whole(all.get(0)));
    }

    @Test public void hexadecimal() {
        assertArrayEquals(new byte[]{0x2e, (byte) 0xff, 0}, Framing.hex("2E ff:00"));
        assertNull(Framing.hex("2E f"));
        assertNull(Framing.hex("speed"));
        assertEquals("2E FF", Framing.hex(new byte[]{0x2e, (byte) 0xff}, 2));
    }
}
