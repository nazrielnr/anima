package id.anima;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * The launcher is written in Indonesian; a file of another language (assets/lang) says for each of its sentences what it is called there.
 * What a file lacks stays Indonesian. No Android classes, so painters can be tested on the PC.
 */
final class Lang {
    private static volatile Map<String, String> words = Collections.emptyMap();
    private static volatile Locale locale = new Locale("id", "ID");
    static volatile String code = "id";

    private Lang() { }

    /** text: the file, or null for Indonesian. */
    static void set(String code, String text) throws JSONException {
        Map<String, String> all = new HashMap<>();
        if (text != null) {
            JSONObject o = new JSONObject(text);
            for (Iterator<String> i = o.keys(); i.hasNext(); ) {
                String k = i.next();
                all.put(k, o.getString(k));
            }
        }
        words = all;
        locale = code.equals("id") ? new Locale("id", "ID") : code.equals("en") ? Locale.UK : Locale.forLanguageTag(code);
        Lang.code = code;
    }

    /** The sentence in the language of now. */
    static String t(String indonesian) {
        String s = words.get(indonesian);
        return s == null ? indonesian : s;
    }

    /** The same with something in the place of each %s. */
    static String f(String indonesian, Object... with) { return String.format(locale, t(indonesian), with); }

    static Locale locale() { return locale; }
}
