package id.anima;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Random;

public class ProfileTest {
    private static final File FOLDER = new File("src/main/assets/profiles");

    private static String text(String id) throws IOException { return new String(Files.readAllBytes(new File(FOLDER, id + ".json").toPath()), StandardCharsets.UTF_8); }
    static Profile load(String id) throws IOException { return Profile.read(text(id), ProfileTest::text); }

    @After public void usual() { Vehicle.now = new Vehicle(); }

    /** Every profile that comes with the launcher can be read, and is called like its file. */
    @Test public void all() throws IOException {
        File[] files = FOLDER.listFiles();
        assertNotNull(files);
        assertTrue(files.length >= 5);
        for (File f : files) {
            String id = f.getName().replace(".json", "");
            Profile p = load(id);
            assertEquals(id, p.id);
            assertFalse(p.name.isEmpty());
        }
    }

    private static byte[] raise(int type, int... data) {
        byte[] b = new byte[data.length + 4];
        b[0] = 0x2E;
        b[1] = (byte) type;
        b[2] = (byte) data.length;
        int sum = b[1] + b[2];
        for (int i = 0; i < data.length; i++) sum += b[3 + i] = (byte) data[i];
        b[b.length - 1] = (byte) ~sum;
        return b;
    }

    private static final int[][] KINDS = {{0x7D, 2, 0x01}, {0x7D, 3, 0x03}, {0x7D, 2, 0x05}, {0x7D, 3, 0x08}, {0x7D, 3, 0x0A}, {0x4A, 10, 0x01}, {0x4A, 11, 0x04}, {0x14, 2, -1}, {0x24, 2, -1}, {0x33, 8, -1}, {0x03, 6, -1}, {0x55, 4, -1}};

    /** What the Trax's profile makes of any message is what the reader made of it that was proven at the car. */
    @Test public void traxAsProven() throws IOException {
        Profile p = load("chevrolet-trax");
        Vehicle.now = p.vehicle;
        CarState now = new CarState(), then = new CarState();
        Fusion f = new Fusion(now, p.sources);
        ReferenceFrames r = new ReferenceFrames();
        assertEquals("box", p.sources.get(0).id);
        Random random = new Random(7);
        for (int k = 0; k < 60_000; k++) {
            int[] kind = KINDS[random.nextInt(KINDS.length)];
            int[] data = new int[kind[1]];
            for (int i = 0; i < data.length; i++) data[i] = random.nextInt(4) == 0 ? 0 : random.nextInt(256);
            if (kind[2] >= 0) data[0] = kind[2];
            if (kind[0] == 0x33) for (int i = 0; i < 8; i += 2) { // pressures that a tyre can have; the old reader took a single 0 for "none"
                data[i] = 0;
                data[i + 1] = 1 + random.nextInt(255);
            }
            if (kind[0] == 0x4A && kind[2] == 1) for (int i = 2; i < 6; i++) data[i] = 1 + random.nextInt(140);
            byte[] b = raise(kind[0], data);
            if (random.nextInt(20) == 0) b[3 + random.nextInt(data.length)] ^= 1 << random.nextInt(8); // broken on the way
            r.take(b, then);
            int n = p.sources.get(0).framing.whole(b);
            assertEquals(ReferenceFrames.whole(b), n > 0);
            if (n > 0) f.message(0, -1, b, n, 1000);
            same(k, then, now);
            if (Float.isNaN(r.kmh)) assertTrue(Float.isNaN(f.own));
            else if (r.kmh <= 400) assertEquals(r.kmh, f.own, .001f);
        }
    }

    /** The same for the unit's own service, which counts while the box is silent. */
    @Test public void serviceAsProven() throws IOException {
        Profile p = load("nwd");
        int service = -1;
        for (int i = 0; i < p.sources.size(); i++) if (p.sources.get(i).type.equals("nwd")) service = i;
        CarState now = new CarState(), then = new CarState();
        Fusion f = new Fusion(now, p.sources);
        Random random = new Random(3);
        for (int k = 0; k < 30_000; k++) {
            int type = new int[]{2, 3, 6}[random.nextInt(3)];
            byte[] b = new byte[type == 2 ? 34 : 8];
            for (int i = 0; i < b.length; i++) b[i] = (byte) (random.nextInt(3) == 0 ? random.nextInt(2) : random.nextInt(256));
            b[0] = 0x6E;
            b[1] = (byte) type;
            if (type == 6) b[4] = (byte) (random.nextInt(4) | (random.nextBoolean() ? 128 : 0));
            ReferenceFrames.service(b, then);
            f.message(service, -1, b, p.sources.get(service).framing.whole(b), 1000);
            same(k, then, now);
        }
    }

    private static void same(int k, CarState a, CarState b) {
        String at = "message " + k;
        assertEquals(at, a.rpm, b.rpm);
        assertEquals(at, a.steering, b.steering, .001f);
        assertEquals(at, a.coolant, b.coolant, .001f);
        assertEquals(at, a.gearbox, b.gearbox, .001f);
        assertEquals(at, a.volts, b.volts, .001f);
        assertEquals(at, a.outside, b.outside, .001f);
        assertEquals(at, a.lever, b.lever);
        assertEquals(at, a.reverse, b.reverse);
        assertEquals(at, a.leftLit, b.leftLit);
        assertEquals(at, a.rightLit, b.rightLit);
        assertArrayEquals(at, a.open, b.open);
        assertArrayEquals(at, a.tyre, b.tyre);
        // These two were set to "unknown" by a number that cannot be; now the last good one stays.
        if (!Float.isNaN(a.fuel)) assertEquals(at, a.fuel, b.fuel, .001f);
        else if (Float.isNaN(b.fuel)) return;
        else a.fuel = b.fuel;
        if (a.oil >= 0) assertEquals(at, a.oil, b.oil);
        else a.oil = b.oil;
    }

    /** The first source in the list counts, and the next one as soon as it has fallen silent. */
    @Test public void nextSourceTakesOver() throws Exception {
        Profile p = new Profile(new JSONObject("{\"id\":\"x\",\"sources\":[{\"id\":\"a\",\"type\":\"log\",\"rules\":[{\"signal\":\"rpm\",\"byte\":0}]},{\"id\":\"b\",\"type\":\"log\",\"rules\":[{\"signal\":\"rpm\",\"byte\":0,\"scale\":2}]}]}"));
        CarState s = new CarState();
        Fusion f = new Fusion(s, p.sources);
        f.message(1, -1, new byte[]{100}, 1, 0);
        assertEquals(200, s.rpm);
        f.message(0, -1, new byte[]{50}, 1, 10);
        assertEquals(50, s.rpm);
        f.message(1, -1, new byte[]{100}, 1, 20);
        assertEquals(50, s.rpm);
        f.silence(7000);
        assertEquals(-1, s.rpm);
        f.message(1, -1, new byte[]{100}, 1, 7010);
        assertEquals(200, s.rpm);
        assertEquals(1, f.from(Signal.RPM, 7010));
    }

    @Test public void childAndParent() throws Exception {
        Profile p = load("chevrolet-trax");
        assertEquals(3, p.sources.size()); // the box with rules of both, the unit's service and its settings
        assertEquals(53, p.vehicle.tank, 0);
        int speed = 0, tyres = 0;
        for (Rule r : p.sources.get(0).rules) {
            if (r.signal == Signal.SPEED) speed++;
            if (r.signal == Signal.TYRE_FL) tyres++;
        }
        assertEquals(2, speed); // the one proven at the car, and the coarse one from NWD's own app
        assertEquals(2, tyres);
    }

    @Test public void circles() {
        try {
            Profile.read("{\"id\":\"a\",\"extends\":\"a\"}", id -> "{\"id\":\"a\",\"extends\":\"a\"}");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("circles"));
        }
    }
}
