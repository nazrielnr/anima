package id.anima;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A newer Anima among the releases on GitHub, which .github/workflows/release.yml makes: which file fits this unit, and what has changed since the
 * installed one. No Android classes, so the PC can test it.
 */
final class Update {
    private static final Pattern TAG = Pattern.compile("v(\\d+)\\.(\\d+)\\.(\\d+)"), VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+).*");
    private static final String SUMS = "SHA256SUMS.txt";

    /** The version that is offered, such as "1.2.0". */
    final String version;
    /** What has changed in all releases that are newer than the installed one, the newest first. */
    final String notes;
    /** The file for this unit: what it is called, where it lies, how large it is, and where its checksum stands. */
    final String name, url, sums;
    final long size;

    private Update(String version, String notes, String name, String url, String sums, long size) {
        this.version = version;
        this.notes = notes;
        this.name = name;
        this.url = url;
        this.sums = sums;
        this.size = size;
    }

    /** The list of releases of a repository; the one of the countries is among them, and it has no version. */
    static String releases(String repo) { return "https://api.github.com/repos/" + repo + "/releases?per_page=30"; }

    /** The number that Android compares, as the release workflow makes it from a version; -1: it is none. */
    private static int code(Pattern as, String s) {
        Matcher m = as.matcher(s);
        if (!m.matches()) return -1;
        try {
            return Integer.parseInt(m.group(1)) * 10000 + Integer.parseInt(m.group(2)) * 100 + Integer.parseInt(m.group(3));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The newest release above the installed version that has a file for one of these kinds of processor, the best first; null: there is none. */
    static Update newer(String json, String installed, String[] abis) throws JSONException {
        JSONArray all = new JSONArray(json);
        int has = code(VERSION, installed);
        List<JSONObject> news = new ArrayList<>();
        for (int i = 0; i < all.length(); i++) {
            JSONObject r = all.getJSONObject(i);
            int is = code(TAG, r.optString("tag_name"));
            if (is < 0 || is <= has || r.optBoolean("draft") || r.optBoolean("prerelease")) continue;
            int at = 0;
            while (at < news.size() && code(TAG, news.get(at).optString("tag_name")) > is) at++;
            news.add(at, r);
        }
        for (int i = 0; i < news.size(); i++) {
            JSONObject r = news.get(i);
            String version = r.getString("tag_name").substring(1);
            JSONObject file = null, sums = asset(r, SUMS);
            for (int a = 0; a < abis.length && file == null; a++) file = asset(r, "anima-" + version + "-" + abis[a] + ".apk");
            if (file == null) file = asset(r, "anima-" + version + "-universal.apk");
            if (file == null || sums == null) continue;
            StringBuilder notes = new StringBuilder();
            for (int k = i; k < news.size(); k++) {
                String said = plain(news.get(k).isNull("body") ? "" : news.get(k).optString("body"));
                if (news.size() - i > 1) notes.append(k > i ? "\n\n" : "").append("Anima ").append(news.get(k).getString("tag_name").substring(1)).append('\n');
                notes.append(said);
            }
            return new Update(version, notes.toString().trim(), file.getString("name"), file.getString("browser_download_url"), sums.getString("browser_download_url"), file.optLong("size"));
        }
        return null;
    }

    private static JSONObject asset(JSONObject release, String name) {
        JSONArray a = release.optJSONArray("assets");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && name.equals(o.optString("name"))) return o;
        }
        return null;
    }

    /** The notes without their Markdown, which the screen would show as it is written. */
    static String plain(String markdown) {
        StringBuilder out = new StringBuilder();
        for (String line : markdown.replaceAll("(?s)<!--.*?-->", "").split("\r?\n")) {
            if (line.startsWith("**Full Changelog**")) continue;
            out.append(line.replaceAll("^#+\\s*", "").replaceAll("^(\\s*)[-*] ", "$1• ").replace("**", "").replace("`", "")).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    /** The checksum of this file in a list as sha256sum writes it, or null. */
    static String sum(String list, String name) {
        for (String line : list.split("\r?\n")) {
            String[] w = line.trim().split("\\s+\\*?", 2);
            if (w.length == 2 && w[1].equals(name) && w[0].matches("[0-9a-fA-F]{64}")) return w[0].toLowerCase(Locale.ROOT);
        }
        return null;
    }
}
