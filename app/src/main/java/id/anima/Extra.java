package id.anima;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Further sensors, which only some cars have or which only an adapter tells. The launcher knows the usual ones; a profile can name more of its own in "signals",
 * and what a network source calls by a name nobody knows gets one, too. Each can be shown on a card. No Android classes, so the PC can test it.
 */
final class Extra {
    /** So many there can be at once. */
    static final int MOST = 128;

    final int slot;
    /** What a profile calls it, and what the user reads (Indonesian, see Lang). */
    final String id;
    String name;
    /** One of Reading's measures, and what stands behind the number if that is PLAIN. */
    int measure;
    String unit;
    /** On or off. */
    boolean flag;
    /** The ends of its scale, and beyond which numbers it deserves a look, and one at once; NaN: never. */
    float min, max, low = Float.NaN, high = Float.NaN, alarm = Float.NaN;
    int decimals;
    /** The part of the car that it tells of, one of CarRoom's places; null: none. */
    String spot;

    private static final Map<String, Extra> NAMES = new HashMap<>();
    private static final List<Extra> ALL = new ArrayList<>();

    private Extra(int slot, String id) {
        this.slot = slot;
        this.id = id;
        name = id;
        unit = "";
        max = 100;
    }

    /** The one of this name, or null. */
    static synchronized Extra of(String id) { return NAMES.get(id); }

    static synchronized List<Extra> all() { return Collections.unmodifiableList(new ArrayList<>(ALL)); }

    /** The one of this name, made if there is none; null if there is no room for more. */
    static synchronized Extra need(String id) {
        Extra e = NAMES.get(id);
        if (e != null || ALL.size() >= MOST || !id.matches("[A-Za-z0-9._-]{1,40}")) return e;
        ALL.add(e = new Extra(ALL.size(), id));
        NAMES.put(id, e);
        return e;
    }

    /** As a profile describes it. */
    static synchronized void declare(JSONObject o) throws JSONException {
        String id = o.getString("id");
        if (Signal.of(id) != null) throw new JSONException("signals: \"" + id + "\" is one that the launcher knows already");
        Extra e = need(id);
        if (e == null) throw new JSONException("signals: \"" + id + "\" is not a name, or there are too many");
        e.name = o.optString("name", e.name);
        String kind = o.optString("kind", e.flag ? "flag" : "number");
        e.flag = kind.equals("flag");
        String u = o.optString("unit", e.measure == Reading.PLAIN ? e.unit : null);
        if (u != null) {
            e.measure = u.equals("°C") ? Reading.HEAT : u.equals("kPa") ? Reading.PRESSURE : u.equals("km/h") ? Reading.SPEED : u.equals("km") ? Reading.LENGTH : u.equals("L") ? Reading.VOLUME : Reading.PLAIN;
            e.unit = u;
        }
        e.min = (float) o.optDouble("min", e.min);
        e.max = (float) o.optDouble("max", e.max);
        e.low = (float) o.optDouble("low", e.low);
        e.high = (float) o.optDouble("high", e.high);
        e.alarm = (float) o.optDouble("alarm", e.alarm);
        e.decimals = Math.max(0, Math.min(3, o.optInt("decimals", e.decimals)));
        if (o.has("spot")) e.spot = o.optString("spot");
    }

    private static Extra add(String id, String name, int measure, String unit, float min, float max, int decimals) {
        Extra e = need(id);
        e.name = name;
        e.measure = measure;
        e.unit = unit;
        e.min = min;
        e.max = max;
        e.decimals = decimals;
        return e;
    }

    private static void flag(String id, String name, boolean warns) {
        Extra e = add(id, name, Reading.PLAIN, "", 0, 1, 0);
        e.flag = true;
        if (warns) e.high = .5f;
    }

    private Extra at(String spot) {
        this.spot = spot;
        return this;
    }

    private Extra warns(float low, float high, float alarm) {
        this.low = low;
        this.high = high;
        this.alarm = alarm;
        return this;
    }

    static {
        float no = Float.NaN;
        add("throttle", "Pedal gas", Reading.PLAIN, "%", 0, 100, 0);
        add("engine_load", "Beban mesin", Reading.PLAIN, "%", 0, 100, 0).at("engine");
        add("oil_temp", "Suhu oli mesin", Reading.HEAT, "°C", 0, 150, 0).warns(no, 130, 145).at("engine");
        add("oil_pressure", "Tekanan oli", Reading.PRESSURE, "kPa", 0, 700, 0).at("engine");
        add("intake_temp", "Udara masuk", Reading.HEAT, "°C", -20, 80, 0).at("engine");
        add("manifold", "Tekanan intake", Reading.PRESSURE, "kPa", 0, 250, 0).at("engine");
        add("boost", "Tekanan turbo", Reading.PRESSURE, "kPa", -100, 200, 0).at("engine");
        add("air_flow", "Aliran udara", Reading.PLAIN, "g/s", 0, 200, 0).at("engine");
        add("timing", "Waktu pengapian", Reading.PLAIN, "°", -20, 50, 0).at("engine");
        add("lambda", "Lambda", Reading.PLAIN, "", .7f, 1.3f, 2).at("engine");
        add("fuel_pressure", "Tekanan bensin", Reading.PRESSURE, "kPa", 0, 800, 0).at("tank");
        add("fuel_trim_short", "Koreksi bensin sesaat", Reading.PLAIN, "%", -30, 30, 0).warns(-20, 20, no).at("tank");
        add("fuel_trim_long", "Koreksi bensin rata-rata", Reading.PLAIN, "%", -30, 30, 0).warns(-15, 15, no).at("tank");
        add("fuel_rate", "Laju bensin", Reading.PLAIN, "L/jam", 0, 25, 1).at("tank");
        add("odometer", "Odometer", Reading.LENGTH, "km", 0, 1_000_000, 0);
        add("run_time", "Mesin hidup", Reading.PLAIN, "menit", 0, 600, 0).at("engine");
        add("fault_codes", "Kode gangguan", Reading.PLAIN, "", 0, 10, 0).warns(no, .5f, no).at("engine");
        add("cabin_temp", "Suhu kabin", Reading.HEAT, "°C", 0, 60, 0).at("cabin");
        add("ac_left", "AC kiri", Reading.HEAT, "°C", 16, 32, 1);
        add("ac_right", "AC kanan", Reading.HEAT, "°C", 16, 32, 1);
        add("ac_fan", "Kipas AC", Reading.PLAIN, "", 0, 8, 0);
        add("humidity", "Kelembapan kabin", Reading.PLAIN, "%", 0, 100, 0).at("cabin");
        add("ac_mode", "Arah angin AC", Reading.PLAIN, "", 0, 4, 0);
        for (String[] seat : new String[][]{{"seat_heat_left", "Pemanas jok kiri"}, {"seat_heat_right", "Pemanas jok kanan"}, {"seat_cool_left", "Pendingin jok kiri"}, {"seat_cool_right", "Pendingin jok kanan"}}) add(seat[0], seat[1], Reading.PLAIN, "", 0, 3, 0);
        add("pm25", "PM2.5 kabin", Reading.PLAIN, "µg/m³", 0, 200, 0).warns(no, 55, 150).at("cabin");
        add("tyre_temp_fl", "Suhu ban kiri depan", Reading.HEAT, "°C", 0, 120, 0).warns(no, 80, 95).at("wheel_fl");
        add("tyre_temp_fr", "Suhu ban kanan depan", Reading.HEAT, "°C", 0, 120, 0).warns(no, 80, 95).at("wheel_fr");
        add("tyre_temp_rl", "Suhu ban kiri belakang", Reading.HEAT, "°C", 0, 120, 0).warns(no, 80, 95).at("wheel_rl");
        add("tyre_temp_rr", "Suhu ban kanan belakang", Reading.HEAT, "°C", 0, 120, 0).warns(no, 80, 95).at("wheel_rr");
        add("battery_temp", "Suhu baterai", Reading.HEAT, "°C", -10, 70, 0).warns(no, 48, 58).at("pack");
        add("battery_volts", "Tegangan baterai", Reading.PLAIN, "V", 0, 800, 0).at("pack");
        add("battery_current", "Arus baterai", Reading.PLAIN, "A", -300, 300, 0).at("pack");
        add("battery_health", "Kesehatan baterai", Reading.PLAIN, "%", 0, 100, 0).warns(70, no, no).at("pack");
        add("motor_temp", "Suhu motor listrik", Reading.HEAT, "°C", 0, 180, 0).warns(no, 140, 160).at("pack");
        for (int side = 0; side < Park.SIDES; side++) for (int i = 0; i < Park.EACH; i++) add(Park.id(side, i), Park.name(side, i), Reading.PLAIN, "cm", 0, 250, 0);
        add("blind_left", "Titik buta kiri", Reading.PLAIN, "", 0, 2, 0);
        add("blind_right", "Titik buta kanan", Reading.PLAIN, "", 0, 2, 0);
        flag("check_engine", "Check engine", true);
        flag("handbrake", "Rem tangan", false);
        flag("clutch", "Kopling", false);
        flag("charging", "Mengisi daya", false);
        flag("four_wheel", "Penggerak 4 roda", false);
        flag("belt_passenger_open", "Sabuk penumpang", true);
        add("steering_key", "Tombol setir", Reading.PLAIN, "", 0, 255, 0);
        flag("ac_on", "AC", false);
        flag("ac_auto", "AC otomatis", false);
        flag("ac_recirculate", "Sirkulasi udara dalam", false);
        flag("ac_front_defrost", "Penghilang embun depan", false);
        flag("ac_rear_defrost", "Penghilang embun belakang", false);
        flag("ac_sync", "AC kiri dan kanan sama", false);
    }
}
