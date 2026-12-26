package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The cameras' geometry, the catalogue as it is in this project, 3D files, and the key for adb. */
public class WorldTest {
    private static File project() {
        File f = new File("").getAbsoluteFile();
        while (f != null && !new File(f, "catalog").isDirectory()) f = f.getParentFile();
        assertNotNull("run inside the project", f);
        return f;
    }

    private static String text(String path) throws IOException { return new String(Files.readAllBytes(new File(project(), path).toPath()), StandardCharsets.UTF_8); }

    @Test public void lens() {
        float[] a = new float[2], b = new float[2];
        for (float bend : new float[]{0, .4f, .8f}) for (float x = .1f; x < 1; x += .2f) for (float y = .1f; y < 1; y += .2f) {
            if (!EyeMath.straight(x, y, 1.78f, bend, a)) continue;
            EyeMath.bent(a[0], a[1], 1.78f, bend, b);
            assertEquals(x, b[0], 1e-3f);
            assertEquals(y, b[1], 1e-3f);
            EyeMath.take(x, y, 1.78f, bend, .7f, 1.2f, a);
            if (EyeMath.shown(a[0], a[1], 1.78f, bend, .7f, 1.2f, b)) {
                assertEquals(x, b[0], 2e-3f);
                assertEquals(y, b[1], 2e-3f);
            }
        }
    }

    @Test public void road() {
        for (int eye = 0; eye < EyeMath.COUNT; eye++) {
            float[] spots = EyeMath.usual(eye, 4.5f, 1.8f, 1.78f, .5f), corners = EyeMath.corners(eye, 4.5f, 1.8f), p = new float[2];
            float[] h = EyeMath.road(eye, spots, 1.78f, .5f, 4.5f, 1.8f);
            assertNotNull("camera " + eye, h);
            for (int i = 0; i < 4; i++) {
                assertTrue(EyeMath.see(h, corners[2 * i], corners[2 * i + 1], 1.78f, .5f, p));
                assertEquals(spots[2 * i], p[0], 2e-3f);
                assertEquals(spots[2 * i + 1], p[1], 2e-3f);
            }
        }
        assertNull("crossed corners", EyeMath.road(0, new float[]{.2f, .2f, .8f, .8f, .8f, .2f, .2f, .8f}, 1.78f, 0, 4.5f, 1.8f));
    }

    @Test public void way() {
        float[] p = new float[2];
        EyeMath.path(true, 1, 2, 0, 4.5f, 1.8f, p);
        assertEquals(.9f, p[0], 1e-4f);
        assertEquals(-4.25f, p[1], 1e-4f);
        EyeMath.path(true, 1, 3, 300, 4.5f, 1.8f, p); // wheels to the left, backwards: the tail swings to the left
        assertTrue("" + p[0], p[0] < .9f);
        EyeMath.path(true, 1, 3, -300, 4.5f, 1.8f, p);
        assertTrue("" + p[0], p[0] > .9f);
    }

    @Test public void countries() throws Exception {
        List<Country> all = Country.read(text("catalog/countries/index.json"));
        assertTrue(all.size() + " countries", all.size() > 150);
        Set<String> ids = new HashSet<>();
        for (Country c : all) {
            assertTrue(c.id, ids.add(c.id));
            assertFalse(c.id, c.en.isEmpty());
            assertTrue(c.id, c.lat >= -90 && c.lat <= 90 && c.lon >= -180 && c.lon <= 180);
        }
        Country id = null, de = null;
        for (Country c : all) if (c.id.equals("id")) id = c; else if (c.id.equals("de")) de = c;
        assertTrue(id.left);
        assertFalse(de.left);
        assertFalse(id.roads.isEmpty());
        assertTrue(Country.SIZES.keySet().containsAll(id.roads));
    }

    @Test public void cars() throws Exception {
        List<Showroom.Car> all = Showroom.read(text("catalog/cars/index.json"));
        assertFalse(all.isEmpty());
        for (Showroom.Car c : all) {
            assertNotNull(c.id, Profile.read(text("catalog/cars/" + c.id + "/profile.json"), name -> new File(project(), "app/src/main/assets/profiles/" + name + ".json").isFile() ? text("app/src/main/assets/profiles/" + name + ".json") : null));
        }
    }

    // ---- a triangle in a file

    private static byte[] glb(String json, byte[] bin) throws IOException {
        byte[] j = json.replace('\'', '"').getBytes(StandardCharsets.UTF_8);
        int jl = (j.length + 3) / 4 * 4;
        ByteBuffer b = ByteBuffer.allocate(12 + 8 + jl + 8 + bin.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46546C67).putInt(2).putInt(b.capacity()).putInt(jl).putInt(0x4E4F534A).put(j);
        while (b.position() < 20 + jl) b.put((byte) ' ');
        b.putInt(bin.length).putInt(0x004E4942).put(bin);
        return b.array();
    }

    private static String fails(byte[] file) {
        try {
            Glb.read(new ByteArrayInputStream(file), null, 0);
            return null;
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    @Test public void files() throws IOException {
        assertEquals("Pilih berkas .glb", fails("a photo or anything else, really".getBytes(StandardCharsets.UTF_8)));
        assertEquals("Tidak ada bentuk 3D di berkas ini", fails(glb("{'asset':{'version':'2.0'}}", new byte[4])));
        assertTrue(fails(glb("{'extensionsRequired':['KHR_draco_mesh_compression']}", new byte[4])).startsWith("Model ini dipadatkan"));
        assertEquals("Berkas .glb ini rusak atau tidak dikenal", fails(glb("{'scenes':", new byte[4])));
        byte[] whole = glb("{'scenes':[{'nodes':[0]}],'nodes':[{'mesh':0}],'meshes':[{'primitives':[{'attributes':{'POSITION':9}}]}]}", new byte[36]);
        assertNotNull("a number that leads nowhere is an error and no crash", fails(whole));
        assertNotNull("cut off", fails(java.util.Arrays.copyOf(whole, whole.length - 20)));
    }

    /** adb wants the token signed as if it were a SHA-1 sum already. */
    @Test public void key() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair k = g.generateKeyPair();
        byte[] token = new byte[20];
        new java.util.Random(3).nextBytes(token);
        java.math.BigInteger n = ((RSAPublicKey) k.getPublic()).getModulus(), e = ((RSAPublicKey) k.getPublic()).getPublicExponent();
        byte[] signed = Adb.sign(token, k), open = new java.math.BigInteger(1, signed).modPow(e, n).toByteArray();
        ByteArrayOutputStream end = new ByteArrayOutputStream();
        end.write(open, open.length - 20, 20);
        org.junit.Assert.assertArrayEquals(token, end.toByteArray());
        assertEquals(1, open[0]);
        assertEquals(255, open.length);
    }
}
