package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

/** What follows the car for a while: the drive, the gears, the turn signals and the parking sensors. */
public class WatchTest {
    @After public void usual() {
        Vehicle.now = new Vehicle();
        Switch.set(Collections.emptyList(), null);
    }

    @Test public void drive() {
        CarState s = new CarState();
        Trip t = new Trip();
        s.driving = true;
        s.kmh = 60;
        s.more[Extra.of("fuel_rate").slot] = 6; // litres an hour: 10 for 100 km
        for (int i = 0; i <= 600; i++) t.step(s, i * 1000L);
        assertEquals(10, t.km, .05f);
        assertEquals(60, t.average(), .5f);
        assertEquals(10, t.use(), .1f);
        s.kmh = 0;
        for (int i = 601; i <= 660; i++) t.step(s, i * 1000L);
        assertEquals("a stop counts for the time only", 660, t.seconds, 1);
        assertEquals(600, t.moving, 1);
        Trip again = new Trip();
        again.read(t.write());
        assertEquals(t.km, again.km, 0);
        assertEquals(t.use(), again.use(), .001f);
        again.read("1;2;x;4;5;6");
        assertEquals("a broken note changes nothing", t.km, again.km, 0);
        t.step(s, 3_600_000);
        assertTrue("an hour asleep is not an hour on the road", t.seconds < 670);
    }

    @Test public void gears() {
        GearLearner g = new GearLearner();
        float[] turns = {140, 78, 50, 37, 30}; // a minute for each km/h
        long now = 0;
        for (int round = 0; round < 3; round++) for (int k = 0; k < turns.length; k++) for (int i = 0; i < 40; i++) {
            float kmh = 1500 / turns[k] + i * .15f;
            g.learn(kmh, Math.round(kmh * turns[k]), false, now += 250);
        }
        for (int k = 0; k < turns.length; k++) assertEquals("gear " + (k + 1), k + 1, g.gear(40, Math.round(40 * turns[k])));
        assertEquals("between two gears nothing is claimed", 0, g.gear(40, 40 * 62));
        GearLearner none = new GearLearner(); // a gearbox without steps
        for (int i = 0; i < 4000; i++) none.learn(40 + i * .01f, Math.round((40 + i * .01f) * (30 + 90f * (i % 997) / 997)), false, i * 250L);
        assertEquals(0, none.gear(40, 1600));
    }

    @Test public void turning() {
        TurnWatch w = new TurnWatch();
        long now = 10_000;
        assertEquals(TurnWatch.NONE, w.side(now));
        for (int i = 0; i < 8; i++) { // it blinks: on, off, on, off
            w.look(i % 2 == 0, false, now += 400);
            assertEquals(TurnWatch.LEFT, w.wanted(30, 0, 60, now));
        }
        w.refuse(now);
        w.look(true, false, now += 400);
        assertEquals("put away until the turn is over", TurnWatch.NONE, w.wanted(30, 0, 60, now));
        assertEquals(TurnWatch.NONE, w.wanted(30, 0, 60, now += 2000));
        w.look(false, true, now);
        assertEquals(TurnWatch.RIGHT, w.wanted(30, 0, 60, now));
        assertEquals("a little faster changes nothing", TurnWatch.RIGHT, w.wanted(63, 0, 60, now));
        assertEquals(TurnWatch.NONE, w.wanted(70, 0, 60, now));
        assertEquals("and it does not come back at once", TurnWatch.NONE, w.wanted(63, 0, 60, now));
        w.look(true, true, now);
        assertEquals("hazard lights", TurnWatch.NONE, w.wanted(30, 0, 60, now));
    }

    @Test public void parking() {
        CarState s = new CarState();
        assertFalse(Park.known(s));
        assertTrue(Float.isNaN(Park.nearest(s, -1)));
        s.more[Extra.of("park_rear_2").slot] = 60;
        s.more[Extra.of("park_left_3").slot] = 30;
        assertTrue(Park.known(s, Park.REAR));
        assertFalse(Park.known(s, Park.FRONT));
        assertEquals(60, Park.nearest(s, Park.REAR), 0);
        assertEquals(30, Park.nearest(s, -1), 0);
        assertEquals(3, Park.level(30));
        assertEquals(0, Park.level(Float.NaN));
        assertEquals("one long tone", 0, Park.beat(20));
        assertEquals(-1, Park.beat(200));
        assertTrue(Park.beat(50) < Park.beat(120));
    }

    @Test public void parkingComesAndGoes() {
        ParkWatch w = new ParkWatch();
        CarState s = new CarState();
        s.kmh = 0;
        long now = 50_000;
        assertEquals(0, w.look(s, true, false, false, now));
        s.reverse = true;
        assertEquals(1, w.look(s, true, false, false, now += 100));
        assertEquals(0, w.look(s, true, false, true, now += 1000));
        s.reverse = false;
        assertEquals("it stays for the turn ahead", 0, w.look(s, true, false, true, now += 1000));
        s.reverse = true;
        assertEquals(0, w.look(s, true, false, true, now += 1000));
        s.reverse = false;
        s.kmh = 20;
        assertEquals(-1, w.look(s, true, false, true, now += 100));
        s.kmh = 0;
        s.reverse = true;
        assertEquals(1, w.look(s, true, false, false, now += 9000));
        w.look(s, true, false, true, now += 300);
        assertEquals("closed by the user", 0, w.look(s, true, false, false, now += 300));
        assertEquals(0, w.look(s, true, false, false, now += 20_000));
    }

    @Test public void lever() throws Exception {
        CarState s = new CarState();
        s.lever = CarState.PARK;
        assertEquals('P', s.gear());
        s.lever = CarState.NEUTRAL;
        assertEquals('N', s.gear());
        s.forward = true;
        assertEquals('D', s.gear());
        s.reverse = true;
        assertEquals('R', s.gear());
        Vehicle.now = Vehicle.read("m", new JSONObject("{\"transmission\":\"manual\",\"gears\":6}"));
        assertEquals('R', s.gear());
        s.reverse = false;
        s.shift = 4;
        assertEquals('4', s.gear());
        s.shift = 0;
        assertEquals('N', s.gear());
    }

    @Test public void switches() {
        Switch.set(Arrays.asList("gear", Switch.FUEL), "+gear,ui:doors");
        assertTrue("the user's word counts more", Switch.on("gear"));
        assertFalse(Switch.on(Switch.FUEL));
        assertFalse(Switch.on(Switch.DOORS));
        String s = Switch.with("+gear,ui:doors", Switch.DOORS, true);
        assertEquals("+gear,+ui:doors", s);
        Switch.set(Collections.emptyList(), Switch.with(s, "gear", false));
        assertFalse(Switch.on("gear"));
        assertTrue(Switch.on(Switch.DOORS));
    }

    @Test public void cards() {
        assertEquals(Arrays.asList("music", "r:rpm"), Deck.read("music,nonsense,r:rpm,music,r:nothing"));
        assertEquals("never empty", Collections.singletonList(Deck.CLOCK), Deck.read(""));
        assertEquals(Arrays.asList("music", "weather", "trip", "compass"), Deck.usual(null, Collections.emptySet()));
        assertEquals(Arrays.asList("music", "car", "tyres", "weather"), Deck.usual(null, new HashSet<>(Arrays.asList("fuel", "tyre_fl"))));
        assertEquals(Arrays.asList("clock", "music"), Deck.usual(new JSONArray(Arrays.asList("clock", "music")), Collections.emptySet()));
        assertEquals("clock,music", Deck.write(Deck.read("clock,music")));
    }

    @Test public void ownSignals() throws Exception {
        Extra.declare(new JSONObject("{\"id\":\"turbo_test\",\"name\":\"Turbo\",\"unit\":\"kPa\",\"max\":250,\"high\":200}"));
        Extra e = Extra.of("turbo_test");
        assertEquals(Reading.PRESSURE, e.measure);
        assertEquals(250, e.max, 0);
        CarState s = new CarState();
        s.more[e.slot] = 210;
        assertEquals(1, Reading.of("turbo_test").warns(s));
        for (String bad : new String[]{"{\"id\":\"rpm\"}", "{\"id\":\"no spaces please\"}"}) try {
            Extra.declare(new JSONObject(bad));
            org.junit.Assert.fail(bad);
        } catch (org.json.JSONException x) { /* as it should be */ }
    }
}
