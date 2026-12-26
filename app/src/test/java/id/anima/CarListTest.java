package id.anima;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** The lists of the head units' own apps that come with the launcher. */
public class CarListTest {
    private static CarList list(String unit) throws IOException, JSONException {
        return new CarList(new String(Files.readAllBytes(new File("src/main/assets/units", unit + ".json").toPath()), StandardCharsets.UTF_8));
    }

    private static Profile read(CarList list, Showroom.Car c) throws IOException, JSONException {
        return Profile.read(list.profile(c, c.make + " " + c.model).toString(), id -> new String(Files.readAllBytes(new File("src/main/assets/profiles", id + ".json").toPath()), StandardCharsets.UTF_8));
    }

    @After public void usual() { Vehicle.now = new Vehicle(); }

    /** Whatever car is chosen, its profile can be read and there is something to hear it with. */
    @Test public void everyCarGivesAProfile() throws IOException, JSONException {
        for (String unit : new String[]{HeadUnit.NWD, HeadUnit.FYT}) {
            CarList list = list(unit);
            assertEquals(unit, list.unit);
            assertTrue(list.cars.size() > 1000);
            Set<String> ids = new HashSet<>(), done = new HashSet<>();
            for (Showroom.Car c : list.cars) {
                assertTrue("twice: " + c.make + " " + c.model + " " + c.canbox, ids.add(c.id));
                assertTrue(c.make.matches("[a-z0-9-]+"));
                assertFalse(c.model.isEmpty());
                assertNotNull(list.makes.get(c.make));
                if (!done.add(c.reader + " " + c.shape)) continue; // the same profile but for its name
                Profile p = read(list, c);
                assertEquals(CarList.PROFILE, p.id);
                assertFalse(p.sources.isEmpty());
            }
        }
    }

    @Test public void years() {
        Showroom.Car c = new Showroom.Car();
        c.span("2014-");
        assertEquals(2014, c.from);
        assertEquals(0, c.to);
        c.span("2007-2011");
        assertEquals(2011, c.to);
        c.span("2020");
        assertEquals(2020, c.from);
        assertEquals(2020, c.to);
    }

    /**
     * What was translated out of NWD's app for a Trax with a Raise box says of the same message what the profile says that was compared with the car.
     * Left out: the front doors, which NWD's own app names the other way round, and the fan, whose eighth step the app does not read.
     */
    @Test public void translationAgreesWithTheCar() throws IOException, JSONException {
        CarList nwd = list(HeadUnit.NWD);
        Showroom.Car trax = null;
        for (Showroom.Car c : nwd.cars) if (c.make.equals("chevrolet") && c.model.equals("Trax") && c.canbox.equals("Raise") && c.from == 2014) trax = c;
        assertNotNull(trax);
        Profile theirs = read(nwd, trax), proven = ProfileTest.load("chevrolet-trax");
        Vehicle.now = proven.vehicle;
        CarState a = new CarState(), b = new CarState();
        Fusion fa = new Fusion(a, theirs.sources), fb = new Fusion(b, proven.sources);
        Random random = new Random(11);
        int[][] kinds = {{0x03, 8, -1}, {0x24, 2, -1}, {0x4A, 10, 0x01}, {0x4A, 11, 0x04}};
        for (int k = 0; k < 20_000; k++) {
            int[] kind = kinds[random.nextInt(kinds.length)];
            byte[] m = new byte[kind[1] + 4];
            m[0] = 0x2E;
            m[1] = (byte) kind[0];
            m[2] = (byte) kind[1];
            for (int i = 3; i < m.length - 1; i++) m[i] = (byte) (random.nextInt(4) == 0 ? 0 : random.nextInt(256));
            if (kind[2] >= 0) m[3] = (byte) kind[2];
            if (kind[0] == 0x03) m[8] = (byte) (random.nextInt(100) - 30); // an outside temperature that there can be
            if (kind[0] == 0x4A && kind[2] == 1) for (int i = 5; i < 9; i++) m[i] = (byte) (1 + random.nextInt(140)); // pressures that a tyre can have
            int sum = 0;
            for (int i = 1; i < m.length - 1; i++) sum += m[i];
            m[m.length - 1] = (byte) ~sum;
            fa.message(0, -1, m, theirs.sources.get(0).framing.whole(m), 1000);
            fb.message(0, -1, m, proven.sources.get(0).framing.whole(m), 1000);
            String at = "message " + k;
            for (String id : new String[]{"ac_on", "ac_auto", "ac_left", "ac_right", "ac_recirculate", "ac_rear_defrost", "ac_front_defrost", "ac_sync"}) {
                int slot = Extra.of(id).slot;
                assertEquals(at + " " + id, b.more[slot], a.more[slot], .001f);
            }
            assertEquals(at, b.coolant, a.coolant, .001f);
            assertEquals(at, b.outside, a.outside, .001f);
            assertArrayEquals(at, b.tyre, a.tyre);
            for (int door : new int[]{CarState.RL, CarState.RR, CarState.TRUNK, CarState.HOOD}) assertEquals(at, b.open[door], a.open[door]);
        }
    }
}
