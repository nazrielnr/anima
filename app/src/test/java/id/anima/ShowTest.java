package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

/** Units, gauges and levels of quality. */
public class ShowTest {
    @After public void usual() throws Exception {
        Units.miles = Units.fahrenheit = Units.half = false;
        Units.pressure = Units.PSI;
        Units.volume = Units.LITRES;
        Vehicle.now = new Vehicle();
        Lang.set("id", null);
    }

    @Test public void units() throws Exception {
        assertEquals("350 m", Units.metres(362));
        assertEquals("1,2 km", Units.metres(1190));
        assertEquals("54 km", Units.metres(54_300));
        assertEquals("33", Units.pressure(228));
        assertEquals("19:05", Units.clock(19, 5));
        Units.miles = Units.fahrenheit = Units.half = true;
        Units.pressure = Units.BAR;
        Units.volume = Units.US_GALLONS;
        Lang.set("en", "{\"liter\":\"litres\",\"%s terbuka\":\"%s open\"}");
        assertEquals("300 ft", Units.metres(95));
        assertEquals("0.7 mi", Units.metres(1190));
        assertEquals(62.1f, Units.speed(100), .1f);
        assertEquals(212, Units.heat(100));
        assertEquals("2.3", Units.pressure(228));
        assertEquals("14.0", Units.volumeOf(53));
        assertEquals("7:05", Units.clock(19, 5));
        assertEquals("12:00", Units.clock(0, 0));
        assertEquals("Hood open", Lang.f("%s terbuka", "Hood"));
        assertEquals("belum ada", Lang.t("belum ada")); // what the file lacks stays
    }

    @Test public void readings() throws Exception {
        CarState s = new CarState();
        for (Reading r : Reading.all()) {
            if (Float.isNaN(r.raw(s))) assertNull(r.id, r.text(s));
            assertEquals(r.id, 0, r.warns(s));
        }
        s.tyre[2] = 150;
        s.tyre[0] = 230;
        Reading tyres = Reading.of("tyre_lowest");
        assertEquals("22 psi", tyres.text(s));
        assertEquals(2, tyres.warns(s));
        Reading[] some = Reading.read("rpm,,x,tyre_lowest", Vehicle.FUEL);
        assertEquals("rpm", some[0].id);
        assertEquals("gearbox", some[1].id);
        assertEquals("volts", some[2].id);
        assertEquals("tyre_lowest", some[3].id);
        Vehicle.now = Vehicle.read("e", new JSONObject("{\"energy\":\"electric\"}"));
        s.battery = 9;
        assertEquals(2, Reading.low(s));
        s.battery = 15;
        assertEquals(1, Reading.low(s));
    }

    /** A car that tells of little shows what it does tell of, and nothing that would stay empty. */
    @Test public void fewSensors() {
        try {
            Reading.choose(null, Vehicle.FUEL, new java.util.HashSet<>(java.util.Arrays.asList("speed", "coolant", "rpm")));
            CarState s = new CarState();
            assertEquals("coolant", Reading.row[0].id);
            java.util.List<String> ids = new java.util.ArrayList<>();
            for (Reading r : Reading.row) if (!r.missing(s)) ids.add(r.id);
            assertTrue(ids.toString(), ids.contains("coolant") && ids.contains("rpm") && !ids.contains("oil_life"));
            assertTrue(Reading.dry(s));
        } finally {
            Reading.choose(null, Vehicle.FUEL, null);
        }
    }

    @Test public void levels() {
        assertEquals(Quality.HIGH, Quality.guess("Adreno (TM) 660", 1920, 720, 8, 7600));
        assertEquals(Quality.MEDIUM, Quality.guess("Mali-G31", 1024, 600, 4, 3800)); // the K2501, for which all this was made
        assertEquals(Quality.LOW, Quality.guess("Mali-G31", 1920, 1080, 4, 3800));
        assertEquals(Quality.LOW, Quality.guess("PowerVR Rogue GE8322", 1280, 720, 8, 1000));
        assertEquals(Quality.SAVER, Quality.guess("Mali-450 MP", 1920, 1080, 4, 1900));
        assertTrue(Quality.guess("something new", 1280, 720, 8, 4000) >= Quality.LOW);
        for (int l = 0; l < 3; l++) {
            Quality a = new Quality(l), b = new Quality(l + 1);
            assertTrue(a.pixels <= b.pixels && a.fps <= b.fps && a.samples <= b.samples && a.beside <= b.beside && a.dots >= b.dots && a.mapCalm <= b.mapCalm);
        }
        assertEquals(1, new Quality(Quality.MEDIUM).scale(1024, 600), 0);
        assertTrue(new Quality(Quality.LOW).scale(1920, 1080) < .6f);
    }

    /** Every recording can also be said by a speech engine, and the translation that comes with the launcher fits its sentences. */
    @Test public void spoken() throws Exception {
        java.io.File[] clips = new java.io.File("src/main/assets/voice").listFiles();
        assertTrue(clips.length > 100);
        for (java.io.File f : clips) assertTrue(f.getName(), Words.said(f.getName().replace(".wav", "")).endsWith("."));
        assertEquals("Dalam 300 meter, belok kiri.", Words.said("belok_1_300"));
        assertEquals("Belok kiri.", Words.said("belok_1"));
        String en = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("src/main/assets/lang/en.json")), java.nio.charset.StandardCharsets.UTF_8);
        Lang.set("en", en);
        assertEquals("In 300 metres, turn left.", Words.said("belok_1_300"));
        assertEquals("At the roundabout, take exit 2.", Words.said("bundaran_2"));
        Units.miles = true;
        assertEquals("In 1000 feet, enter the toll road.", Words.said("masuk_tol_300"));
        assertEquals("1 h 5 min", Words.seconds(3900));
        JSONObject o = new JSONObject(en);
        for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) {
            String k = i.next();
            if (k.contains("%")) Lang.f(k, k.contains("%d") || k.contains("%.1f") ? new Object[]{k.contains("%.1f") ? (Object) 1.5f : (Object) 3, 4} : new Object[]{"a", "b", "c"});
        }
    }
}
