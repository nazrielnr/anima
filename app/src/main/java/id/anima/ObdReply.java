package id.anima;

import java.util.Locale;

/** Understands what an ELM327 answers. No Android classes, so the PC can test it. */
final class ObdReply {
    private ObdReply() { }

    /** The bytes after the echo of the question, or null if there is no answer. text: all that came before the adapter's prompt. */
    static byte[] data(String question, String text) {
        String echo = Integer.toHexString(Integer.parseInt(question.substring(0, 1), 16) + 4).toUpperCase(Locale.US) + question.substring(1);
        StringBuilder all = new StringBuilder();
        for (String line : text.toUpperCase(Locale.US).split("[\\r\\n]+")) {
            line = line.replace(" ", "").replace(">", "");
            if (line.isEmpty() || line.equals(question)) continue;
            int colon = line.indexOf(':');
            if (colon >= 0) { // a long answer in pieces: 0: 1: 2:
                all.append(line.substring(colon + 1));
                continue;
            }
            if (!line.matches("[0-9A-F]+")) continue;
            if (line.startsWith(echo)) return Framing.hex(even(line.substring(echo.length())));
        }
        int at = all.indexOf(echo);
        return at < 0 ? null : Framing.hex(even(all.substring(at + echo.length())));
    }

    private static String even(String s) { return s.length() % 2 == 0 ? s : s.substring(0, s.length() - 1); }

    /** The adapter's own voltmeter: "12.6V"; NaN if it says something else. */
    static float volts(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,2}\\.\\d)\\s*V").matcher(text.toUpperCase(Locale.US));
        return m.find() ? Float.parseFloat(m.group(1)) : Float.NaN;
    }

    /** The adapter does not reach the car: it sleeps, or the ignition is off. */
    static boolean lost(String text) {
        String t = text.toUpperCase(Locale.US);
        return t.contains("UNABLE") || t.contains("BUS INIT: ERROR") || t.contains("BUS ERROR") || t.contains("CAN ERROR") || t.contains("LV RESET") || t.contains("STOPPED");
    }
}
