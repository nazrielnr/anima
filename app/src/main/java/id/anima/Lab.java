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

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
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

/** Listens to all that the head unit hears of the car, shows it as it is and records it for a computer or an AI. It only ever listens. */
final class Lab implements CarSignals.Tap {
    private static final int LINES = 120;

    private final Context context;
    private final CarSignals signals;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable changed;
    /** The last lines, newest first, for those who want to read them as they are. */
    final List<String> lines = new ArrayList<>();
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
                    if (before != null && !before.equals(v)) line("settings " + table + "/" + k + " = " + v);
                }
            } catch (RuntimeException e) { // a unit may forbid it
                Log.i(HomeActivity.TAG, "settings: " + e);
            }
            changed.run();
            main.postDelayed(this, 700);
        }
    };

    @Override public void onRaw(Source from, long id, byte[] b, String name, String text) {
        if (b != null) line(from.what.id + (id >= 0 ? String.format(Locale.ROOT, " %03X#", id) : " ") + Framing.hex(b, b.length) + (from.what.framing.whole(b) == 0 ? "  ?" : ""));
        else if (text != null) line(from.what.id + " " + name + " = " + text);
    }

    /** What a rule has to say to get this value again. */
    static JSONObject named(Source from, String name) {
        if (name == null || from.what.type.equals("obd") || from.what.type.equals("settings")) return null; // the ones are known, the others are looked at above
        if (from.what.type.equals("fyt")) return FytSource.named(name);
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
            for (String k : new String[]{"action", "table", "key", "property", "area", "index", "when", "byte"}) if (rule.has(k)) o.put(k, rule.get(k));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o;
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
}
