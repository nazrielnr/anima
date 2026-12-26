package id.anima;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

public class RuleTest {
    private static Rule rule(String json) throws JSONException { return new Rule(new JSONObject(json.replace('\'', '"'))); }
    private static float read(String json, int... bytes) throws JSONException {
        byte[] b = new byte[bytes.length];
        for (int i = 0; i < b.length; i++) b[i] = (byte) bytes[i];
        return rule(json).read(b, b.length);
    }

    @Test public void numbers() throws JSONException {
        assertEquals(0x1234, read("{'signal':'rpm','byte':1,'size':2}", 9, 0x12, 0x34), 0);
        assertEquals(0x3412, read("{'signal':'rpm','byte':1,'size':2,'order':'little'}", 9, 0x12, 0x34), 0);
        assertEquals(-2, read("{'signal':'outside','signed':true}", 0xfe), 0);
        assertEquals(-5, read("{'signal':'steering','size':2,'signed':'magnitude'}", 0x80, 5), 0);
        assertEquals(12.6f, read("{'signal':'volts','scale':0.1}", 126), .001f);
        assertEquals(50, read("{'signal':'coolant','offset':-40}", 90), 0);
        assertEquals(5, read("{'signal':'gear_step','mask':'0x70'}", 0x5f), 0);
        assertTrue(Float.isNaN(read("{'signal':'fuel','max':60}", 61)));
        assertTrue(Float.isNaN(read("{'signal':'fuel','skip':[0,255]}", 255)));
        assertTrue(Float.isNaN(read("{'signal':'fuel','byte':4}", 1, 2))); // too short
    }

    @Test public void which() throws JSONException {
        String r = "{'signal':'fuel','when':'2E * 04 !00','byte':3}";
        assertEquals(7, read(r, 0x2e, 1, 4, 7), 0);
        assertTrue(Float.isNaN(read(r, 0x2e, 1, 4, 0)));
        assertTrue(Float.isNaN(read(r, 0x2e, 1, 5, 7)));
        assertTrue(Float.isNaN(read(r, 0x2e, 1)));
    }

    @Test public void lever() throws JSONException {
        String r = "{'signal':'gear','map':{'0':'P','1':'R','0x2':'N','3':'D'}}";
        assertEquals(CarState.PARK, read(r, 0), 0);
        assertEquals(CarState.NEUTRAL, read(r, 2), 0);
        assertEquals(CarState.DRIVE, read(r, 3), 0);
        assertEquals(CarState.UNKNOWN, read(r, 9), 0);
        assertEquals(CarState.REVERSE, rule("{'signal':'gear'}").of("R"), 0);
    }

    @Test public void text() throws JSONException {
        assertEquals(1, rule("{'signal':'brake'}").of("on"), 0);
        assertEquals(0, rule("{'signal':'brake'}").of("false"), 0);
        assertEquals(1, rule("{'signal':'turn_left','is':[1,17]}").of("17"), 0);
        assertEquals(36, rule("{'signal':'speed','scale':3.6}").of("10.0"), .001f);
        assertTrue(Float.isNaN(rule("{'signal':'speed'}").of("fast")));
    }

    /** Whatever a profile says, the launcher never writes to a car. */
    @Test public void onlyQuestionsThatRead() throws JSONException {
        for (String good : new String[]{"010C", "01 0D", "22F190", "2101", "0902", "ATRV"}) rule("{'signal':'rpm','request':'" + good + "'}");
        for (String bad : new String[]{"04", "0401", "2E1234", "2F010203", "31010203", "1003", "2701", "1101", "14FFFFFF", "3E00", "ATSP0", "ATWM", "STN", "3B01"}) try {
            rule("{'signal':'rpm','request':'" + bad + "'}");
            fail(bad);
        } catch (JSONException e) {
            assertTrue(e.getMessage().contains("only reads"));
        }
    }

    @Test public void mistakes() {
        for (String bad : new String[]{"{'signal':'warp'}", "{'signal':'rpm','when':'2G'}", "{'signal':'rpm','size':9}", "{'signal':'gear','map':{'1':'X'}}", "{'signal':'rpm','pattern':'('}", "{'signal':'rpm','header':'xyz'}", "{}"}) try {
            rule(bad);
            fail(bad);
        } catch (JSONException e) { /* and says why */ }
    }

    @Test public void framing() throws JSONException {
        Framing none = new Framing(null), xor = new Framing(new JSONObject("{\"head\":\"AA55\",\"length\":2,\"add\":4,\"check\":\"xor\",\"checkFrom\":2}"));
        assertEquals(3, none.whole(new byte[]{1, 2, 3}));
        byte[] good = {(byte) 0xaa, 0x55, 2, 7, 9, (byte) (2 ^ 7 ^ 9)};
        assertEquals(5, xor.whole(good));
        good[3]++;
        assertEquals(0, xor.whole(good));
        assertEquals(0, xor.whole(new byte[]{(byte) 0xaa}));
        assertEquals(0, xor.whole(null));
        assertArrayEquals(new byte[]{0x2e, (byte) 0xff, 0}, Framing.hex("2E ff:00"));
        assertNull(Framing.hex("2E f"));
        assertNull(Framing.hex("xy"));
        assertEquals("2E FF 00", Framing.hex(new byte[]{0x2e, (byte) 0xff, 0}, 3));
    }

    @Test public void adapter() {
        assertArrayEquals(new byte[]{0x1a, (byte) 0xf8}, ObdReply.data("010C", "010C\r410C1AF8\r\r"));
        assertArrayEquals(new byte[]{0x32}, ObdReply.data("010D", "SEARCHING...\r\n41 0D 32\r\n"));
        assertNull(ObdReply.data("010D", "NO DATA"));
        assertNull(ObdReply.data("010D", "UNABLE TO CONNECT"));
        assertTrue(ObdReply.lost("UNABLE TO CONNECT"));
        assertEquals(12.6f, ObdReply.volts("12.6V"), .001f);
        assertArrayEquals(new byte[]{1, 2, 3, 4, 5, 6, 7}, ObdReply.data("22F190", "00A\r0:62F190010203\r1:04050607"));
    }
}
