package id.anima;

import android.content.Context;
import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Listens to all that the head unit hears of the car while the user moves something in it, and tries out what Finder makes of that. It only ever listens. */
final class Lab implements CarSignals.Tap {
    /** One of the tags of the system log that writes bytes. */
    static final class Tag {
        String name, example;
        int lines;
        final List<byte[]> heard = new ArrayList<>();
    }

    private static final String BYTES = "((?:[0-9A-Fa-f]{2}[ ,]?){5,})";
    private static final int LINES = 120;

    private final Context context;
    private final CarSignals signals;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable changed;
    Finder finder;
    /** What is being tried, and what it says now. */
    Finder.Found tried;
    private Rule rule;
    float says = Float.NaN;
    int heard;
    /** The last lines, newest first, for those who want to read them as they are. */
    final List<String> lines = new ArrayList<>();
    /** What of the system log looks as if it came from the car; null: not looked for yet. */
    List<Tag> tags;
    boolean scanning;
    private Writer file;
    File trace;
    private final Map<String, String> settings = new TreeMap<>();

    Lab(Context c, CarSignals signals, Runnable changed) {
        context = c;
        this.signals = signals;
        this.changed = changed;
        signals.tap = this;
        poll.run();
    }

    void quit() {
        if (signals.tap == this) signals.tap = null;
        main.removeCallbacksAndMessages(null);
        record(false);
    }

    /** Android's own settings, where some units keep what they know of the car; there is no other way to see all of them than to look again and again. */
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            for (String table : new String[]{"system", "global"}) try (Cursor c = context.getContentResolver().query(table.equals("system") ? Settings.System.CONTENT_URI : Settings.Global.CONTENT_URI, new String[]{"name", "value"}, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    String k = c.getString(0), v = c.getString(1);
                    if (k == null || v == null || v.length() > 12) continue;
                    String before = settings.put(table + "/" + k, v);
                    JSONObject named = new JSONObject().put("table", table).put("key", k);
                    if (finder != null) finder.text("settings", named, v);
                    if (tried != null && rule != null && k.equals(rule.key) && tried.source.equals("settings")) says = rule.of(v);
                    if (before != null && !before.equals(v)) line("settings " + table + "/" + k + " = " + v);
                }
            } catch (RuntimeException | JSONException e) { // a unit may forbid it
                Log.i(HomeActivity.TAG, "settings: " + e);
            }
            changed.run();
            main.postDelayed(this, 700);
        }
    };

    @Override public void onRaw(Source from, long id, byte[] b, String name, String text) {
        heard++;
        if (b != null) {
            int n = from.what.framing.whole(b);
            line(from.what.id + (id >= 0 ? String.format(Locale.ROOT, " %03X#", id) : " ") + Framing.hex(b, b.length) + (n == 0 ? "  ?" : ""));
            if (n == 0) return;
            if (finder != null) finder.bytes(from.what.id, id, b, n);
            if (tried != null && rule != null && tried.source.equals(from.what.id) && (rule.id < 0 || rule.id == id)) {
                float v = rule.read(b, n);
                if (!Float.isNaN(v)) says = v;
            }
        } else if (text != null) {
            line(from.what.id + " " + name + " = " + text);
            JSONObject named = named(from, name);
            if (named == null) return;
            if (finder != null) finder.text(from.what.id, named, text);
            if (tried != null && rule != null && tried.source.equals(from.what.id) && named.toString().equals(named(tried.rule).toString())) says = rule.of(text);
        }
    }

    /** What a rule has to say to get this value again. */
    static JSONObject named(Source from, String name) {
        if (name == null || from.what.type.equals("obd") || from.what.type.equals("settings")) return null; // the ones are known, the others are looked at above
        for (int i = 0; i < from.what.rules.size(); i++) {
            JSONObject o = from.what.options.optJSONArray("rules") == null ? null : from.what.options.optJSONArray("rules").optJSONObject(i);
            if (o == null) continue;
            String own = o.has("action") ? o.optString("action") + " " + o.optString("key") : o.optString("key", o.optString("property"));
            if (own.equals(name)) return named(o);
        }
        // One that no rule has asked for yet: its name says where it stands.
        JSONObject o = new JSONObject();
        try {
            int cut = name.indexOf(from.what.type.equals("property") ? '/' : ' ');
            if (cut > 0 && from.what.type.equals("property")) return o.put("property", name.substring(0, cut)).put("area", name.substring(cut + 1));
            if (cut > 0 && from.what.type.equals("broadcast")) return o.put("action", name.substring(0, cut)).put("key", name.substring(cut + 1));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return null;
    }

    private static JSONObject named(JSONObject rule) {
        JSONObject o = new JSONObject();
        try {
            for (String k : new String[]{"action", "table", "key", "property", "area", "index"}) if (rule.has(k)) o.put(k, rule.get(k));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o;
    }

    void look(String signal, int what) {
        finder = new Finder(signal, what);
        tried = null;
        rule = null;
    }

    void attempt(Finder.Found f) {
        tried = f;
        says = Float.NaN;
        settings.clear();
        try {
            rule = f == null ? null : new Rule(f.rule);
        } catch (JSONException e) {
            rule = null;
            Log.w(HomeActivity.TAG, "rule: " + e.getMessage());
        }
    }

    /** What was tried works: it belongs to the car from now on. */
    void keep() throws JSONException {
        Profile.Source to = null;
        for (Source s : signals.sources) if (s.what.id.equals(tried.source)) to = s.what;
        if (to == null) to = new Profile.Source(new JSONObject().put("type", tried.source).put("id", tried.source));
        Garage.learn(context, to, tried.rule);
        mark("kept " + tried.rule);
    }

    // ---- a record of all, for the PC or an AI

    private void line(String s) {
        lines.add(0, s);
        if (lines.size() > LINES) lines.remove(LINES);
        write(s);
    }

    private void write(String s) {
        if (file != null) try {
            file.write(String.format(Locale.ROOT, "%.3f %s\n", SystemClock.elapsedRealtime() / 1000d, s));
        } catch (IOException e) {
            record(false);
        }
    }

    /** What the user has just done, between the messages. */
    void mark(String what) {
        write("# " + what);
        try {
            if (file != null) file.flush();
        } catch (IOException ignored) { }
    }

    boolean records() { return file != null; }

    void record(boolean on) {
        if (on == (file != null)) return;
        try {
            if (!on) {
                file.close();
                file = null;
                return;
            }
            File folder = context.getExternalFilesDir("traces");
            if (folder == null) folder = new File(context.getFilesDir(), "traces");
            folder.mkdirs();
            trace = new File(folder, new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".txt");
            file = new OutputStreamWriter(new FileOutputStream(trace), StandardCharsets.UTF_8);
            file.write("# Anima trace 1, " + HeadUnit.name(context) + ", profile " + Garage.chosen(context) + "\n");
        } catch (IOException e) {
            file = null;
            Log.w(HomeActivity.TAG, "trace: " + e);
        }
    }

    // ---- looking through the system log

    /** Listens some seconds to the whole log, for lines with bytes in them. */
    void scan(int seconds) {
        if (scanning) return;
        scanning = true;
        tags = new ArrayList<>();
        new Thread(() -> {
            Map<String, Tag> found = new TreeMap<>();
            Pattern head = Pattern.compile("^[VDIWEF]/(.*?)\\s*\\(\\s*\\d+\\): (.*)$"), bytes = Pattern.compile("(?<![0-9A-Za-z])" + BYTES + "(?![0-9A-Za-z])");
            long end = SystemClock.elapsedRealtime() + seconds * 1000L;
            java.io.InputStream[] log = {null};
            try {
                log[0] = LogSource.open(context, null, "brief", false);
                if (log[0] == null) throw new IOException("READ_LOGS");
                main.postDelayed(() -> { try { log[0].close(); } catch (IOException ignored) { } }, seconds * 1000L + 500);
                BufferedReader in = new BufferedReader(new InputStreamReader(log[0], StandardCharsets.UTF_8));
                for (String s; SystemClock.elapsedRealtime() < end && (s = in.readLine()) != null; ) {
                    Matcher m = head.matcher(s);
                    if (!m.matches() || m.group(1).equals(HomeActivity.TAG)) continue;
                    Matcher b = bytes.matcher(m.group(2));
                    byte[] whole = b.find() ? Framing.hex(b.group(1).trim()) : null;
                    if (whole == null) continue;
                    Tag t = found.get(m.group(1));
                    if (t == null) found.put(m.group(1), t = new Tag());
                    t.name = m.group(1);
                    t.example = b.group(1).trim();
                    t.lines++;
                    if (t.heard.size() < 2000) t.heard.add(whole);
                }
            } catch (IOException e) {
                Log.i(HomeActivity.TAG, "scan: " + e);
            } finally {
                if (log[0] != null) try { log[0].close(); } catch (IOException ignored) { }
            }
            List<Tag> all = new ArrayList<>(found.values());
            all.sort((a, b) -> b.lines - a.lines);
            main.post(() -> {
                scanning = false;
                tags = all;
                changed.run();
            });
        }, "scan").start();
    }

    /** From now on this tag is one of the car's sources. */
    static void listen(Context c, Tag t) throws JSONException {
        JSONObject all = Garage.changes(c);
        org.json.JSONArray sources = all.optJSONArray("sources");
        if (sources == null) all.put("sources", sources = new org.json.JSONArray());
        String id = "log-" + t.name.replaceAll("[^A-Za-z0-9._-]", "_");
        for (int i = 0; i < sources.length(); i++) if (sources.getJSONObject(i).optString("id").equals(id)) return;
        sources.put(new JSONObject().put("id", id).put("type", "log").put("tag", t.name).put("hex", BYTES).putOpt("frame", Framing.guess(t.heard)).put("rules", new org.json.JSONArray()));
        Garage.change(c, all);
    }
}
