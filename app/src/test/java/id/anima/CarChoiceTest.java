package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Choosing a car says which car it is; how the head unit is read stays as it was. */
public class CarChoiceTest {
    private static String text(String path) throws IOException { return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8); }

    private static Showroom.Car car(String id) throws IOException, JSONException {
        for (Showroom.Car c : Showroom.read(text("../catalog/cars/index.json"))) if (c.id.equals(id)) return c;
        throw new AssertionError(id);
    }

    @After public void usual() { Vehicle.now = new Vehicle(); }

    @Test public void aCarWithoutSignalsKeepsTheUnitsSources() throws IOException, JSONException {
        Profile unit = ProfileTest.load("nwd");
        JSONObject about = Showroom.about(text("../catalog/cars/toyota-avanza-2021/profile.json"));
        Profile both = new Profile(Profile.merge(unit.json, about));
        assertFalse(unit.sources.isEmpty());
        assertEquals(unit.sources.size(), both.sources.size());
        assertEquals("mpv", both.vehicle.model);
        assertEquals("Toyota Avanza 2021+", both.name);
    }

    @Test public void aMappingCountsOnlyOnTheUnitItWasHeardOn() throws IOException, JSONException {
        assertTrue(Showroom.reads(car("chevrolet-trax-2013"), HeadUnit.NWD));
        assertFalse(Showroom.reads(car("chevrolet-trax-2013"), HeadUnit.ECARX));
        assertFalse("its unit runs Android, which names no family", Showroom.reads(car("chevrolet-trax-2013"), HeadUnit.OTHER));
        assertTrue(Showroom.reads(car("geely-ex2-2025"), HeadUnit.ECARX));
        assertFalse(Showroom.reads(car("toyota-avanza-2021"), HeadUnit.NWD));
    }
}
