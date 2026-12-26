package id.anima;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds out which part of which message tells something: the user brings the car into one state after the other, all messages of each are kept, and
 * what differs exactly as the states do is offered. The launcher has no screen for it; tools/rules.py does the same on a computer. No Android classes, so the PC can test it.
 */
final class Finder {
    /** On or off, one of several places, or a number that the user reads from the dashboard. */
    static final int FLAG = 0, PLACE = 1, NUMBER = 2;
    private static final int KEPT = 600, OFFERED = 24;

    /** One state of the car, and what was heard in it. */
    private static final class Step {
        final float value;
        final String name;
        final Map<String, List<byte[]>> bytes = new HashMap<>();
        final Map<String, List<String>> texts = new HashMap<>();
        /** What was really said in this state, and not only before it. */
        final java.util.Set<String> live = new java.util.HashSet<>();
        Step(float value, String name) {
            this.value = value;
            this.name = name;
        }
    }

    /** A kind of message: where it comes from, its number on the bus or -1, and the bytes that it always begins with. */
    static final class Kind {
        final String source;
        final long id;
        final String when;
        /** For a source that names its values: what the rule has to say to get this one. */
        final JSONObject named;
        Kind(String source, long id, String when, JSONObject named) {
            this.source = source;
            this.id = id;
            this.when = when;
            this.named = named;
        }
    }

    /** A rule that fits all that was heard. */
    static final class Found {
        String source, says;
        /** The first two bytes of the messages, and all by which they are told; empty for others. */
        private String two = "", when = "", says0, key;
        JSONObject rule;
        float score;
    }

    final int what;
    final String signal;
    private final List<Step> steps = new ArrayList<>();
    private final Map<String, Kind> kinds = new LinkedHashMap<>();
    private Step now;

    Finder(String signal, int what) {
        this.signal = signal;
        this.what = what;
    }

    int steps() { return steps.size(); }
    String name(int i) { return steps.get(i).name; }

    /** From here on the car is in this state. name: as the user calls it. */
    void begin(float value, String name) {
        steps.add(now = new Step(value, name));
        // Some messages are sent only when something changes: what they said last is how it is now.
        for (Map.Entry<String, byte[]> e : last.entrySet()) now.bytes.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue());
        for (Map.Entry<String, String> e : said.entrySet()) now.texts.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue());
    }
    /** The last word of each kind of message, and of each value. */
    private final Map<String, byte[]> last = new HashMap<>();
    private final Map<String, String> said = new HashMap<>();

    /** Until the next one nothing counts: the hand is on its way. */
    void rest() { now = null; }
    void undo() {
        if (!steps.isEmpty()) steps.remove(steps.size() - 1);
        now = null;
    }

    /** How many kinds of messages have been heard in the last state. */
    int heard() { return steps.isEmpty() ? 0 : steps.get(steps.size() - 1).bytes.size() + steps.get(steps.size() - 1).texts.size(); }

    void bytes(String source, long id, byte[] b, int n) {
        if (n < 1) return;
        byte[] kept = java.util.Arrays.copyOf(b, n);
        String two = id >= 0 ? "" : Framing.hex(b, Math.min(2, n));
        bytes(source, id, two, kept);
        // Where the kind of a message is told by its third or its fourth byte, those with the same first two are of different kinds.
        if (id < 0 && n > 4) {
            bytes(source, id, two + Framing.hex(b, 3).substring(5), kept);
            bytes(source, id, two + " *" + Framing.hex(b, 4).substring(8), kept);
        }
    }

    private void bytes(String source, long id, String when, byte[] b) {
        String key = source + "/" + id + "/" + when;
        if (!kinds.containsKey(key)) kinds.put(key, new Kind(source, id, when, null));
        last.put(key, b);
        if (now == null) return;
        now.live.add(key);
        List<byte[]> all = now.bytes.computeIfAbsent(key, k -> new ArrayList<>());
        if (all.size() < KEPT) all.add(b);
    }

    void text(String source, JSONObject named, String text) {
        if (text == null) return;
        String key = source + "/" + named;
        if (!kinds.containsKey(key)) kinds.put(key, new Kind(source, -1, "", named));
        said.put(key, text);
        if (now == null) return;
        List<String> all = now.texts.computeIfAbsent(key, k -> new ArrayList<>());
        if (all.size() < KEPT) all.add(text);
    }

    /** All that fits, the likeliest first. */
    List<Found> find() {
        List<Found> out = new ArrayList<>();
        if (steps.size() < 2) return out;
        for (Map.Entry<String, Kind> k : kinds.entrySet()) try {
            if (k.getValue().named != null) named(out, k.getKey(), k.getValue());
            else bytes(out, k.getKey(), k.getValue());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        out = once(out);
        for (Found f : out) for (Step s : steps) if (f.key != null && !s.live.contains(f.key)) try { // told only when it changes: the launcher has to look back for it
            f.rule.put("recall", true);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        Collections.sort(out, (a, b) -> Float.compare(b.score, a.score));
        return out.size() > OFFERED ? new ArrayList<>(out.subList(0, OFFERED)) : out;
    }

    /**
     * The same bits, found for all messages that begin alike and again for a part of them. If there were different ones among them, those of all are right;
     * if there were not, nobody can know, and both are offered.
     */
    private List<Found> once(List<Found> all) {
        java.util.Set<String> wide = new java.util.HashSet<>(), seen = new java.util.HashSet<>();
        for (Found f : all) if (f.when.equals(f.two)) wide.add(f.source + f.two + f.says0);
        List<Found> out = new ArrayList<>();
        for (Found f : all) {
            boolean part = !f.when.equals(f.two);
            if (part && wide.contains(f.source + f.two + f.says0) && !(same(f.source + "/-1/" + f.two, 2) && same(f.source + "/-1/" + f.two, 3))) continue;
            if (!part || seen.add(f.source + f.when + f.says0)) out.add(f);
        }
        return out;
    }

    /** Whether this byte is the same in all messages of a kind. */
    private boolean same(String key, int at) {
        int v = -1;
        for (Step s : steps) {
            List<byte[]> all = s.bytes.get(key);
            if (all != null) for (byte[] b : all) {
                if (b.length <= at || v >= 0 && v != (b[at] & 255)) return false;
                v = b[at] & 255;
            }
        }
        return true;
    }

    // ---- messages of bytes

    private void bytes(List<Found> out, String key, Kind k) throws JSONException {
        int n = Integer.MAX_VALUE;
        for (Step s : steps) {
            List<byte[]> all = s.bytes.get(key);
            if (all == null) return; // it has to be there in every state, or nothing can be compared
            for (byte[] b : all) n = Math.min(n, b.length);
        }
        if (k.when.length() > 5 && same(key, 2) && same(key, 3)) k = new Kind(k.source, k.id, Framing.hex(steps.get(0).bytes.get(key).get(0), 4), null);
        int first = k.when.isEmpty() ? 0 : k.when.split(" ").length, before = out.size();
        for (int i = first; i < n; i++) {
            if (what == NUMBER) {
                numbers(out, key, k, i, 1, false, n);
                if (i + 1 < n && !same(key, i) && !same(key, i + 1)) {
                    numbers(out, key, k, i, 2, false, n);
                    numbers(out, key, k, i, 2, true, n);
                }
            } else if (what == FLAG) for (int bit = 0; bit < 8; bit++) flag(out, key, k, i, bit);
            else for (int mask : new int[]{0xff, 0x0f, 0xf0, 0x07, 0x70}) place(out, key, k, i, mask);
        }
        if (k.id < 0) for (Found f : out.subList(before, out.size())) f.key = key;
    }

    private interface Raw { long of(byte[] b); }

    /** What most messages of a state say, and in how many of a hundred; the first few may still belong to the state before. */
    private static long[] most(List<byte[]> all, Raw r) {
        Map<Long, Integer> n = new HashMap<>();
        long best = 0;
        int most = 0, from = all.size() > 6 ? all.size() / 5 : 0;
        for (int i = from; i < all.size(); i++) {
            long v = r.of(all.get(i));
            int c = n.merge(v, 1, Integer::sum);
            if (c > most) {
                most = c;
                best = v;
            }
        }
        return new long[]{best, most * 100L / Math.max(1, all.size() - from)};
    }

    private void flag(List<Found> out, String key, Kind k, int at, int bit) throws JSONException {
        Raw r = b -> b[at] >> bit & 1;
        long off = -1, on = -1;
        float sure = 100;
        for (Step s : steps) {
            long[] m = most(s.bytes.get(key), r);
            if (s.value == 0) {
                if (off >= 0 && off != m[0] || m[1] < 97) return;
                off = m[0];
                sure = Math.min(sure, m[1]);
            }
        }
        if (off < 0) return;
        for (Step s : steps) if (s.value != 0) { // a direction indicator blinks: then it is on half of the time
            long[] m = most(s.bytes.get(key), r);
            float part = m[0] != off ? m[1] : 100 - m[1];
            if (part < 25) return;
            on = 1 - off;
            sure = Math.min(sure, part);
        }
        if (on < 0) return;
        JSONObject rule = rule(k, at, 1).put("bit", bit);
        if (off == 1) rule.put("is", 0);
        add(out, k, rule, String.format(Locale.ROOT, "byte %d, bit %d%s", at, bit, off == 1 ? " (0 = on)" : ""), sure + alone(key, at, 1 << bit) + steps.size() * 4);
    }

    /** More, if nothing else in this byte changes from state to state. */
    private float alone(String key, int at, int mask) {
        for (int i = 1; i < steps.size(); i++) {
            Raw r = b -> b[at] & ~mask & 0xff;
            if (most(steps.get(i).bytes.get(key), r)[0] != most(steps.get(i - 1).bytes.get(key), r)[0]) return 0;
        }
        return 12;
    }

    private void place(List<Found> out, String key, Kind k, int at, int mask) throws JSONException {
        Raw r = b -> (b[at] & mask) >> Integer.numberOfTrailingZeros(mask);
        Map<Long, Step> of = new LinkedHashMap<>();
        Map<Float, Long> to = new HashMap<>();
        float sure = 100;
        for (Step s : steps) {
            long[] m = most(s.bytes.get(key), r);
            if (m[1] < 90) return;
            sure = Math.min(sure, m[1]);
            if (of.containsKey(m[0]) && of.get(m[0]).value != s.value || to.containsKey(s.value) && to.get(s.value) != m[0]) return;
            of.put(m[0], s);
            to.put(s.value, m[0]);
        }
        if (of.size() < 2) return;
        JSONObject map = new JSONObject();
        StringBuilder says = new StringBuilder();
        for (Map.Entry<Long, Step> e : of.entrySet()) {
            map.put(String.valueOf(e.getKey()), signal.equals("gear") ? e.getValue().name : (Object) e.getValue().value);
            says.append(says.length() > 0 ? ", " : "").append(e.getKey()).append(" = ").append(e.getValue().name);
        }
        JSONObject rule = rule(k, at, 1).put("map", map);
        if (mask != 0xff) rule.put("mask", mask);
        // The whole byte says no less than a part of it, and is easier to believe if the rest stands still.
        float whole = mask == 0xff ? 6 : alone(key, at, mask) > 0 ? -8 : 4;
        add(out, k, rule, String.format(Locale.ROOT, "byte %d%s: %s", at, mask == 0xff ? "" : String.format(Locale.ROOT, " & %02X", mask), says), sure + whole + of.size() * 5);
    }

    private static final double[] NICE = {1, .5, .25, .125, .0625, .1, .01, .001, .05, .02, .2, .4, 2, 4, 5, 10, .392157, .621371, 1.609344, .05625, .015625, 6.894757, 2.5, .03125, 100};

    private void numbers(List<Found> out, String key, Kind k, int at, int size, boolean little, int n) throws JSONException {
        Raw r = b -> size == 1 ? b[at] & 255 : little ? b[at] & 255 | (b[at + 1] & 255) << 8 : (b[at] & 255) << 8 | b[at + 1] & 255;
        double[] x = new double[steps.size()], y = new double[x.length];
        double spread = 0, low = Double.MAX_VALUE, high = 0;
        for (int i = 0; i < x.length; i++) {
            List<Long> all = new ArrayList<>();
            List<byte[]> heard = steps.get(i).bytes.get(key);
            for (int j = heard.size() > 6 ? heard.size() / 5 : 0; j < heard.size(); j++) all.add(r.of(heard.get(j)));
            Collections.sort(all);
            x[i] = all.get(all.size() / 2);
            y[i] = steps.get(i).value;
            spread = Math.max(spread, all.get(all.size() * 9 / 10) - all.get(all.size() / 10));
            low = Math.min(low, x[i]);
            high = Math.max(high, x[i]);
        }
        if (spread > (high - low) * .25) return; // these are different things that only begin alike
        double[] fit = line(x, y);
        if (fit == null) return;
        String field = String.format(Locale.ROOT, "byte %d%s", at, size == 1 ? "" : little ? "–" + (at + 1) + " little" : "–" + (at + 1) + " big");
        JSONObject rule = rule(k, at, size);
        if (little) rule.put("order", "little");
        if (fit[0] != 1) rule.put("scale", fit[0]);
        if (fit[1] != 0) rule.put("offset", fit[1]);
        add(out, k, rule, field + String.format(Locale.ROOT, ": × %s %+.2f", plain(fit[0]), fit[1]), (float) (110 - 400 * fit[2] + fit[3] - size));
    }

    private static String plain(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.5f", v).replaceAll("0+$", ""); }

    /** The line through the points: scale, offset, how far off it is as a part of the whole way, and more points for a scale that people would choose. Null if there is none. */
    static double[] line(double[] x, double[] y) {
        int n = x.length;
        double mx = 0, my = 0, xx = 0, xy = 0, low = y[0], high = y[0];
        for (int i = 0; i < n; i++) {
            mx += x[i] / n;
            my += y[i] / n;
            low = Math.min(low, y[i]);
            high = Math.max(high, y[i]);
        }
        for (int i = 0; i < n; i++) {
            xx += (x[i] - mx) * (x[i] - mx);
            xy += (x[i] - mx) * (y[i] - my);
        }
        if (xx == 0 || high == low || xy == 0) return null;
        double[] best = null;
        double plain = xy / xx;
        List<Double> tries = new ArrayList<>();
        for (double s : NICE) if (Math.abs(s - Math.abs(plain)) < Math.abs(plain) * .12) tries.add(plain < 0 ? -s : s);
        tries.add(plain);
        for (int k = 0; k < tries.size(); k++) for (int round = 0; round < 2; round++) {
            double s = tries.get(k), off = my - s * mx, worst = 0;
            boolean nice = k < tries.size() - 1;
            if (round == 0) {
                double to = Math.rint(off);
                off = Math.abs(to) < Math.max(1.5, (high - low) * .02) ? 0 : to;
            }
            for (int i = 0; i < n; i++) worst = Math.max(worst, Math.abs(s * x[i] + off - y[i]) / (high - low));
            double points = (nice ? 14 : 0) + (off == 0 ? 8 : off == -40 ? 8 : round == 0 ? 3 : 0);
            if (n == 2 && !nice) continue; // through two points there is always a line
            if (worst > .045) continue;
            if (best == null || -400 * worst + points > -400 * best[2] + best[3]) best = new double[]{Math.round(s * 1e6) / 1e6, Math.round(off * 100) / 100d, worst, points};
        }
        return best;
    }

    private JSONObject rule(Kind k, int at, int size) throws JSONException {
        JSONObject o = new JSONObject().put("signal", signal);
        if (k.id >= 0) o.put("id", k.id);
        if (!k.when.isEmpty()) o.put("when", k.when);
        o.put("byte", at);
        return size > 1 ? o.put("size", size) : o;
    }

    private static void add(List<Found> out, Kind k, JSONObject rule, String says, float score) {
        Found f = new Found();
        f.source = k.source;
        f.rule = rule;
        f.says = (k.id >= 0 ? String.format(Locale.ROOT, "CAN %03X", k.id) : k.when.isEmpty() ? "" : k.when) + (k.named != null ? "" : " · ") + says;
        f.score = score;
        if (k.id < 0 && k.named == null) {
            f.when = k.when;
            f.two = k.when.substring(0, Math.min(5, k.when.length()));
            if (!f.when.equals(f.two)) f.score -= 3;
        }
        f.says0 = says;
        out.add(f);
    }

    // ---- values that have a name

    private void named(List<Found> out, String key, Kind k) throws JSONException {
        List<String> said = new ArrayList<>();
        for (Step s : steps) {
            List<String> all = s.texts.get(key);
            if (all == null) return;
            said.add(all.get(all.size() - 1));
        }
        JSONObject rule = new JSONObject(k.named.toString()).put("signal", signal);
        double[] x = new double[steps.size()], y = new double[x.length];
        boolean numbers = true;
        for (int i = 0; i < x.length; i++) try {
            x[i] = Double.parseDouble(said.get(i).trim());
            y[i] = steps.get(i).value;
        } catch (NumberFormatException e) {
            numbers = false;
        }
        String name = k.named.optString("key", k.named.optString("property", k.named.optString("request")));
        if (what == NUMBER) {
            double[] fit = numbers ? line(x, y) : null;
            if (fit == null) return;
            if (fit[0] != 1) rule.put("scale", fit[0]);
            if (fit[1] != 0) rule.put("offset", fit[1]);
            add(out, k, rule, name + String.format(Locale.ROOT, ": × %s %+.2f", plain(fit[0]), fit[1]), (float) (120 - 400 * fit[2] + fit[3]));
            return;
        }
        if (!numbers) return;
        Map<Long, Step> of = new LinkedHashMap<>();
        Map<Float, Long> to = new HashMap<>();
        for (int i = 0; i < x.length; i++) {
            long v = (long) x[i];
            Step s = steps.get(i);
            if (of.containsKey(v) && of.get(v).value != s.value || to.containsKey(s.value) && to.get(s.value) != v) return;
            of.put(v, s);
            to.put(s.value, v);
        }
        if (of.size() < 2) return;
        StringBuilder says = new StringBuilder(name).append(": ");
        if (what == FLAG) {
            for (Map.Entry<Long, Step> e : of.entrySet()) if (e.getValue().value != 0) rule.put("is", e.getKey());
            says.append(rule.opt("is")).append(" = on");
        } else {
            JSONObject map = new JSONObject();
            for (Map.Entry<Long, Step> e : of.entrySet()) {
                map.put(String.valueOf(e.getKey()), signal.equals("gear") ? e.getValue().name : (Object) e.getValue().value);
                says.append(e.getKey()).append(" = ").append(e.getValue().name).append(' ');
            }
            rule.put("map", map);
        }
        add(out, k, rule, says.toString().trim(), 118 + of.size() * 5);
    }
}
