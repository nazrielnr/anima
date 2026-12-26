package id.anima;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * How one signal is read out of what a source tells: which message, which bytes or bits of it, and what the number means.
 * See docs/PROFILES.md. No Android classes, so the PC can test it with recordings.
 */
final class Rule {
    /** In when: any byte does, or any but the one that is added to NOT. */
    private static final int ANY = -1, NOT = 256;

    /** One that every car could have, or else a further one. */
    final Signal signal;
    final Extra extra;
    /** Its place among all of them. */
    final int slot;
    /** What the bytes of a message have to be for this rule, from the first one on. */
    private final int[] when;
    /** The first byte of the number, how many, and which of them comes first. */
    private final int at, size;
    private final boolean little;
    /** 0: never below zero, 1: two's complement, 2: the highest bit is the sign. */
    private final int sign;
    private final long mask;
    private final int shift;
    private final double scale, offset, min, max;
    /** Numbers that mean "not known", and those that mean "on"; null: none, or all but 0. */
    private final double[] skip, is;
    private final Map<Long, Float> map;
    /** The last message of this kind still holds however old it is, so it is looked for in what was said before the launcher started. */
    final boolean recall;
    /** Counts only until a rule without this has told the same signal: it is the better one. */
    final boolean coarse;

    /** For sources that name their values: the key of a setting or an extra, the group of a pattern, the property and its area, the question to an adapter. */
    final String key, table, action, request, header;
    /** Finds the value in a line of text. */
    final java.util.regex.Pattern pattern;
    final int group, property, area, index;
    /** Another property that says how much 100 percent are, or 0. */
    final int percentOf;
    final long id;
    /** Ask again when the property says that it has changed: its events cannot be trusted. */
    final boolean reread;

    Rule(JSONObject o) throws JSONException {
        String name = o.getString("signal");
        signal = Signal.of(name);
        extra = signal == null ? Extra.of(name) : null;
        if (signal == null && extra == null) throw new JSONException("unknown signal \"" + name + "\": describe it in \"signals\"");
        slot = signal != null ? signal.ordinal() : Signal.COUNT + extra.slot;
        when = pattern(o.optString("when", ""));
        at = (int) whole(o, "byte", 0);
        size = (int) whole(o, "size", 1);
        if (at < 0 || size < 1 || size > 7) throw new JSONException(name + ": byte or size out of range");
        little = o.optString("order", "big").equals("little");
        String s = o.optString("signed", "false");
        sign = s.equals("true") ? 1 : s.equals("magnitude") ? 2 : 0;
        int bit = (int) whole(o, "bit", -1);
        mask = bit >= 0 ? 1L << bit : whole(o, "mask", -1);
        shift = mask == -1 || mask == 0 ? 0 : Long.numberOfTrailingZeros(mask);
        scale = o.optDouble("scale", 1);
        offset = o.optDouble("offset", 0);
        min = o.optDouble("min", Double.NEGATIVE_INFINITY);
        max = o.optDouble("max", Double.POSITIVE_INFINITY);
        skip = numbers(o, "skip");
        is = numbers(o, "is");
        map = map(o.optJSONObject("map"));
        recall = o.optBoolean("recall", false);
        coarse = o.optBoolean("coarse", false);
        key = o.optString("key", null);
        table = o.optString("table", "system");
        action = o.optString("action", null);
        String find = o.optString("pattern", null);
        try {
            pattern = find == null ? null : java.util.regex.Pattern.compile(find);
        } catch (java.util.regex.PatternSyntaxException e) {
            throw new JSONException(name + ": pattern: " + e.getDescription());
        }
        group = (int) whole(o, "group", 1);
        property = (int) whole(o, "property", 0);
        area = (int) whole(o, "area", 0);
        index = (int) whole(o, "index", 0);
        percentOf = (int) whole(o, "percentOf", 0);
        id = whole(o, "id", -1);
        reread = o.optBoolean("reread", false);
        request = question(o.optString("request", null));
        header = o.optString("header", null);
        if (header != null && !header.matches("[0-9A-Fa-f]{3,8}")) throw new JSONException(name + ": header must be hexadecimal");
    }

    /**
     * Questions that only read: OBD services 01 and 09, 21 and 22, and the adapter's own voltmeter.
     * Everything else could change something in a control unit, so it does not even get into a profile.
     */
    private static String question(String s) throws JSONException {
        if (s == null) return null;
        s = s.replace(" ", "").toUpperCase(Locale.US);
        if (!s.equals("ATRV") && !s.matches("(01|09|21|22)([0-9A-F]{2}){1,3}")) throw new JSONException("request \"" + s + "\" is not one that only reads");
        return s;
    }

    /** "2E 7D * 03 !00": bytes in hexadecimal, any, or any but this one. */
    private static int[] pattern(String s) throws JSONException {
        s = s.trim();
        if (s.isEmpty()) return new int[0];
        String[] part = s.split("\\s+");
        int[] out = new int[part.length];
        for (int i = 0; i < part.length; i++) try {
            out[i] = part[i].equals("*") ? ANY : part[i].startsWith("!") ? NOT + Integer.parseInt(part[i].substring(1), 16) : Integer.parseInt(part[i], 16);
        } catch (NumberFormatException e) {
            throw new JSONException("when: cannot read \"" + part[i] + "\"");
        }
        return out;
    }

    /** A whole number, which may be written as "0x1f". */
    private static long whole(JSONObject o, String key, long other) throws JSONException {
        Object v = o.opt(key);
        if (v == null || v == JSONObject.NULL) return other;
        if (v instanceof Number) return ((Number) v).longValue();
        return whole(v.toString());
    }

    static long whole(String s) throws JSONException {
        try {
            return Long.decode(s.trim());
        } catch (NumberFormatException e) {
            throw new JSONException("not a whole number: \"" + s + "\"");
        }
    }

    private static double[] numbers(JSONObject o, String key) throws JSONException {
        Object v = o.opt(key);
        if (v == null) return null;
        JSONArray a = v instanceof JSONArray ? (JSONArray) v : new JSONArray().put(v);
        double[] out = new double[a.length()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i) instanceof Number ? a.getDouble(i) : a.get(i) instanceof Boolean ? a.getBoolean(i) ? 1 : 0 : whole(a.getString(i));
        return out;
    }

    private Map<Long, Float> map(JSONObject o) throws JSONException {
        if (o == null) return null;
        Map<Long, Float> out = new HashMap<>();
        for (Iterator<String> i = o.keys(); i.hasNext(); ) {
            String k = i.next();
            Object v = o.get(k);
            float to = v instanceof Number ? ((Number) v).floatValue() : v instanceof Boolean ? (Boolean) v ? 1 : 0 : lever() ? Signal.lever(v.toString()) : Float.NaN;
            if (Float.isNaN(to)) throw new JSONException("map: cannot read \"" + v + "\"");
            out.put(whole(k), to);
        }
        return out;
    }

    private boolean lever() { return signal != null && signal.kind == 'g'; }

    /** Whether this rule reads bytes: then it says which messages it is about. */
    boolean framed() { return when.length > 0; }

    /** Whether this rule is about messages like b, of which the first n bytes count. */
    boolean fits(byte[] b, int n) {
        if (when.length > n) return false;
        for (int i = 0; i < when.length; i++) {
            int w = when[i], v = b[i] & 255;
            if (w >= NOT ? v == w - NOT : w != ANY && v != w) return false;
        }
        return at + size <= n;
    }

    /** What the message says, or NaN if it says nothing about this signal. */
    float read(byte[] b, int n) {
        if (!fits(b, n)) return Float.NaN;
        long v = 0;
        for (int i = 0; i < size; i++) v = v << 8 | b[little ? at + size - 1 - i : at + i] & 255;
        long top = 1L << 8 * size - 1;
        if (sign == 2) v = (v & top) != 0 ? -(v & top - 1) : v;
        else if (sign == 1 && (v & top) != 0) v -= top << 1;
        return of(v);
    }

    /** What the number of a source that names its values means. */
    float of(double raw) {
        if (Double.isNaN(raw)) return Float.NaN;
        if (mask != -1) raw = ((long) raw & mask) >>> shift;
        if (skip != null) for (double s : skip) if (raw == s) return Float.NaN;
        if (map != null) {
            Float v = map.get((long) raw);
            return v == null ? lever() ? CarState.UNKNOWN : Float.NaN : v;
        }
        if (is != null) {
            for (double s : is) if (raw == s) return 1;
            return 0;
        }
        if (signal != null ? signal.kind == 'f' : extra.flag) return raw != 0 ? 1 : 0;
        double v = raw * scale + offset;
        return v < min || v > max ? Float.NaN : (float) v;
    }

    /** The same for text: a number in it, the letter of the lever, or a yes or no. */
    float of(String text) {
        text = text.trim();
        if (lever() && map == null) return Signal.lever(text);
        if (text.equalsIgnoreCase("true") || text.equalsIgnoreCase("on")) return of(1);
        if (text.equalsIgnoreCase("false") || text.equalsIgnoreCase("off")) return of(0);
        try {
            return of(text.startsWith("0x") ? Long.decode(text) : Double.parseDouble(text));
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }
}
