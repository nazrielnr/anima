package id.anima;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * What tools/probe.py asks over adb while a car is being mapped: which profile counts, what is read now, and to hear all raw messages in the log.
 * Comes in through Door, so nobody but adb's shell, root and the system gets here. See docs/AI_MAPPING.md.
 */
final class Bench {
    /** Under this name everything that any source hears goes to the log while raw is on. */
    static final String TAG = "AnimaRaw";
    /** So many lines a second at most: a car with Android Automotive can tell of thousands of changes. */
    private static final int MOST = 400;

    interface Host {
        CarSignals signals();
        CarState state();
        void apply(int what);
    }

    /** The launcher, while it is there. */
    static volatile Host now;
    private static volatile boolean raw;
    /** When a computer has asked for something last. */
    static volatile long askedAt;
    private static long second;
    private static int lines;

    private Bench() { }

    static Bundle answer(Context c, String method, String arg) {
        JSONObject out = new JSONObject();
        askedAt = android.os.SystemClock.elapsedRealtime();
        try {
            switch (method) {
                case "raw": out.put("raw", raw = "on".equals(arg)); break;
                case "profile":
                    if (arg != null && !arg.equals(Garage.AUTO)) Garage.load(c, arg); // or it says what is wrong with it
                    ui(() -> {
                        Garage.use(c, arg == null ? Garage.AUTO : arg);
                        Prefs.of(c).edit().putBoolean(Prefs.DEMO, false).commit();
                        if (now != null) now.apply(SettingsView.ALL);
                    });
                    out.put("profile", Garage.chosen(c));
                    break;
                case "give": out = new JSONObject(Garage.now(c).json.toString()); break;
                case "state": state(c, out); break;
                default: out.put("error", "unknown: " + method);
            }
        } catch (IOException | JSONException | RuntimeException e) {
            out = new JSONObject();
            try { out.put("error", String.valueOf(e.getMessage())); } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }
        Bundle b = new Bundle();
        b.putString("json", out.toString());
        return b;
    }

    /** The state belongs to the UI thread. */
    private static void ui(Runnable what) {
        CountDownLatch done = new CountDownLatch(1);
        RuntimeException[] wrong = {null};
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                what.run();
            } catch (RuntimeException e) {
                wrong[0] = e;
            }
            done.countDown();
        });
        try {
            if (!done.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("the launcher is busy");
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (wrong[0] != null) throw wrong[0];
    }

    private static void state(Context c, JSONObject out) throws JSONException {
        out.put("unit", HeadUnit.name(c)).put("family", HeadUnit.family(c)).put("device", HeadUnit.about()).put("profile", Garage.chosen(c));
        out.put("read_logs", LogSource.allowed(c)).put("car_service", PropertySource.here()).put("raw", raw).put("demo", Control.demo != null);
        Host h = now;
        out.put("open", h != null);
        if (h == null) return;
        JSONException[] wrong = {null};
        ui(() -> {
            try {
                JSONArray sources = new JSONArray();
                for (Source s : h.signals().sources) sources.put(new JSONObject().put("id", s.what.id).put("type", s.what.type)
                        .put("state", s.state == Source.SPEAKS ? "speaks" : s.state == Source.BLOCKED ? "blocked" : s.state == Source.FAILED ? "failed" : "waits").putOpt("about", s.about));
                JSONObject all = new JSONObject();
                for (Signal k : Signal.values()) one(all, h, k.id, k.ordinal(), k.kind == 'g' ? h.state().gear() == 0 ? null : String.valueOf(h.state().gear()) : number(k.of(h.state())));
                for (Extra e : Extra.all()) one(all, h, e.id, Signal.COUNT + e.slot, number(h.state().more[e.slot]));
                out.put("sources", sources).put("signals", all);
            } catch (JSONException e) {
                wrong[0] = e;
            }
        });
        if (wrong[0] != null) throw wrong[0];
    }

    private static Object number(float v) { return Float.isNaN(v) ? null : (Object) (Math.round(v * 100) / 100d); }

    private static void one(JSONObject all, Host h, String id, int slot, Object v) throws JSONException {
        Source from = h.signals().from(slot);
        if (from != null && v != null) all.put(id, new JSONObject().put("value", v).put("from", from.what.id));
    }

    // ---- everything that is heard

    static boolean listens() { return raw; }

    private static void write(JSONObject o) {
        long s = System.currentTimeMillis() / 1000;
        if (s != second) {
            second = s;
            lines = 0;
        }
        if (++lines <= MOST) Log.i(TAG, o.toString());
    }

    /** As CarSignals.Tap. What stands in the log already is left out: it would come round again. */
    static void hear(Source from, long id, byte[] b, String name, String text) {
        if (from.what.type.equals("log")) return;
        try {
            JSONObject o = new JSONObject().put("s", from.what.id).put("t", from.what.type);
            if (b != null) {
                if (id >= 0) o.put("i", id);
                o.put("b", Framing.hex(b, b.length));
            } else {
                JSONObject named = Lab.named(from, name);
                if (named != null) for (java.util.Iterator<String> k = named.keys(); k.hasNext(); ) {
                    String key = k.next();
                    o.put(key, named.get(key));
                }
                else o.put("n", name);
                o.put("v", text);
            }
            write(o);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A key was pressed; from: what a profile calls it in "buttons". */
    static void key(String from, String name) {
        if (raw) try {
            write(new JSONObject().put("key", from).put("n", name));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
