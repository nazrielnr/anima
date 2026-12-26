package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

/** Which of the releases on GitHub is offered, with which file and which notes. */
public class UpdateTest {
    private static final String[] ARM = {"arm64-v8a", "armeabi-v7a"};

    /** A release as release.yml makes it, with a file for each of these kinds of processor. */
    private static JSONObject release(String tag, String notes, String... abis) throws JSONException {
        JSONArray assets = new JSONArray();
        String version = tag.replaceFirst("^v", "");
        for (String abi : abis) assets.put(asset("anima-" + version + "-" + abi + ".apk"));
        assets.put(asset("SHA256SUMS.txt"));
        return new JSONObject().put("tag_name", tag).put("body", notes).put("assets", assets);
    }

    private static JSONObject asset(String name) throws JSONException {
        return new JSONObject().put("name", name).put("size", 1000).put("browser_download_url", "https://example.org/" + name);
    }

    private static String list(JSONObject... releases) {
        JSONArray a = new JSONArray();
        for (JSONObject r : releases) a.put(r);
        return a.toString();
    }

    @Test public void theNewestWithAFileForThisUnit() throws JSONException {
        String all = list(release("countries", "packs"), release("v1.2.0", "two", "armeabi-v7a", "universal"), release("v1.10.0", "ten", "arm64-v8a", "universal"),
                release("v2.0.0-beta1", "beta", "universal").put("prerelease", true), release("v3.0.0", "draft", "universal").put("draft", true));
        Update u = Update.newer(all, "1.1.0", ARM);
        assertEquals("1.10.0", u.version);
        assertEquals("anima-1.10.0-arm64-v8a.apk", u.name);
        assertEquals("https://example.org/SHA256SUMS.txt", u.sums);
        assertEquals("Anima 1.10.0\nten\n\nAnima 1.2.0\ntwo", u.notes);
        assertEquals("anima-1.2.0-universal.apk", Update.newer(list(release("v1.2.0", "two", "universal")), "0.1.0", ARM).name);
    }

    @Test public void nothingThatIsNotNewer() throws JSONException {
        assertNull(Update.newer(list(release("v0.1.0", "", "universal")), "0.1.0", ARM));
        assertNull(Update.newer(list(release("v1.0.0", "", "universal")), "1.0.1", ARM));
        assertNull(Update.newer(list(release("countries", "")), "0.1.0", ARM));
        assertNull("no file for it", Update.newer(list(release("v9.0.0", "", "x86")), "0.1.0", ARM));
        assertNull("a pre-release counts as its version", Update.newer(list(release("v1.0.0", "", "universal")), "1.0.0-beta1", ARM));
    }

    @Test public void notesWithoutMarkdown() {
        assertEquals("What changed\n• Doors are read\n• AC too", Update.plain("## What changed\r\n- **Doors** are `read`\r\n* AC too\r\n\r\n**Full Changelog**: https://x/compare/a...b"));
    }

    @Test public void theChecksumOfAFile() {
        String hex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        String list = hex.replace('0', 'f') + "  other.apk\n" + hex + "  anima-1.0.0-universal.apk\n";
        assertEquals(hex, Update.sum(list, "anima-1.0.0-universal.apk"));
        assertNull(Update.sum(list, "anima.apk"));
    }
}
