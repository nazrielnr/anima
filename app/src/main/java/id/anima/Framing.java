package id.anima;

import org.json.JSONException;
import org.json.JSONObject;

/** How the messages of a CAN box are put together, so that a broken one is not believed. No Android classes, so the PC can test it. */
final class Framing {
    private final int[] head;
    /** Which byte says how long the message is, and how many bytes it has beside those counted there; -1: nothing says so. */
    private final int length, add;
    /** The last byte: 0 nothing special, 1 the sum of the others, 2 that sum with all bits turned round, 3 all of them XORed; and from which byte on they count. */
    private final int check, from;

    Framing(JSONObject o) throws JSONException {
        String h = o == null ? "" : o.optString("head", "").replace(" ", "");
        head = new int[h.length() / 2];
        try {
            for (int i = 0; i < head.length; i++) head[i] = Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        } catch (NumberFormatException e) {
            throw new JSONException("head must be hexadecimal");
        }
        length = o == null ? -1 : o.optInt("length", -1);
        add = o == null ? 0 : o.optInt("add", 0);
        String c = o == null ? "none" : o.optString("check", "none");
        check = c.equals("sum") ? 1 : c.equals("sum-inverted") ? 2 : c.equals("xor") ? 3 : 0;
        if (check == 0 && !c.equals("none")) throw new JSONException("unknown check \"" + c + "\"");
        from = o == null ? 0 : o.optInt("checkFrom", 1);
    }

    /** How many bytes of b are the message without its checksum, or 0 if it is none. */
    int whole(byte[] b) {
        if (b == null || b.length <= head.length) return 0;
        for (int i = 0; i < head.length; i++) if ((b[i] & 255) != head[i]) return 0;
        int n = b.length;
        if (length >= 0) {
            if (b.length <= length || (b[length] & 255) == 0) return 0;
            n = (b[length] & 255) + add;
            if (b.length < n) return 0;
        }
        if (check == 0) return n;
        if (n < 2) return 0;
        int sum = 0;
        for (int i = from; i < n - 1; i++) sum = check == 3 ? sum ^ b[i] : sum + b[i];
        if (check == 2) sum ^= 0xff;
        return (sum & 255) == (b[n - 1] & 255) ? n - 1 : 0;
    }

    /** How messages that nobody has described are put together, as "frame" in a profile; null if it cannot be told. */
    static JSONObject guess(java.util.Collection<byte[]> heard) throws JSONException {
        java.util.Map<String, byte[]> once = new java.util.LinkedHashMap<>();
        for (byte[] b : heard) if (b.length > 3) once.put(hex(b, b.length), b);
        if (once.size() < 6) return null;
        java.util.List<byte[]> all = new java.util.ArrayList<>(once.values());
        int most = (int) Math.ceil(all.size() * .97);
        StringBuilder head = new StringBuilder();
        for (int i = 0; i < 2; i++) {
            int[] n = new int[256];
            int best = 0;
            for (byte[] b : all) if (++n[b[i] & 255] > n[best]) best = b[i] & 255;
            if (n[best] < most) break;
            head.append(String.format(java.util.Locale.ROOT, "%02X", best));
        }
        if (head.length() == 0) return null;
        JSONObject frame = new JSONObject().put("head", head.toString());
        java.util.Set<Integer> lengths = new java.util.HashSet<>();
        for (byte[] b : all) lengths.add(b.length);
        for (int i = head.length() / 2; i < 5 && lengths.size() > 1 && !frame.has("length"); i++) {
            java.util.Map<Integer, Integer> n = new java.util.HashMap<>();
            for (byte[] b : all) if (b.length > i) n.merge(b.length - (b[i] & 255), 1, Integer::sum);
            for (java.util.Map.Entry<Integer, Integer> e : n.entrySet()) if (e.getKey() >= 0 && e.getValue() >= most) frame.put("length", i).put("add", (int) e.getKey());
        }
        for (String check : new String[]{"sum-inverted", "sum", "xor"}) for (int start : new int[]{1, 0, 2}) {
            JSONObject o = new JSONObject(frame.toString()).put("check", check).put("checkFrom", start);
            Framing f = new Framing(o);
            int good = 0;
            for (byte[] b : all) if (f.whole(b) > 0) good++;
            if (good >= most) return o;
        }
        return frame.has("length") ? frame : null;
    }

    /** Bytes written as hexadecimal digits, with or without spaces between them, or null. */
    static byte[] hex(String s) {
        int n = 0;
        byte[] b = new byte[s.length() / 2 + 1];
        for (int i = 0; i < s.length(); ) {
            char c = s.charAt(i);
            if (c == ' ' || c == ',' || c == ':' || c == '-') {
                i++;
                continue;
            }
            if (i + 1 >= s.length()) return null;
            int high = Character.digit(c, 16), low = Character.digit(s.charAt(i + 1), 16);
            if (high < 0 || low < 0) return null;
            b[n++] = (byte) (high << 4 | low);
            i += 2;
        }
        return n == 0 ? null : java.util.Arrays.copyOf(b, n);
    }

    static String hex(byte[] b, int n) {
        StringBuilder s = new StringBuilder(n * 3);
        for (int i = 0; i < n; i++) s.append(i > 0 ? " " : "").append(Character.toUpperCase(Character.forDigit(b[i] >> 4 & 15, 16))).append(Character.toUpperCase(Character.forDigit(b[i] & 15, 16)));
        return s.toString();
    }
}
