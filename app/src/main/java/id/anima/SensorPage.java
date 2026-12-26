package id.anima;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.provider.Settings;
import android.text.InputType;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The settings' page about signals: where they come from, what is heard now, and the guide that finds a new one together with the user. */
final class SensorPage {
    private static final Map<String, String> NAMES = new LinkedHashMap<>();
    private static final String[][] GROUPS = {
            {"Gigi dan jalan", "gear", "reverse", "speed", "rpm", "steering", "brake", "handbrake", "clutch", "throttle"},
            {"Pintu", "door_fl", "door_fr", "door_rl", "door_rr", "trunk", "hood"},
            {"Lampu dan sein", "turn_left", "turn_right", "lamps_small", "lamps_low", "lamps_high", "lamps_fog"},
            {"Bensin, baterai, dan mesin", "fuel", "fuel_percent", "battery", "range", "power", "coolant", "gearbox", "oil_temp", "oil_life", "volts", "odometer", "check_engine", "charging"},
            {"Ban", "tyre_fl", "tyre_fr", "tyre_rl", "tyre_rr", "tyre_temp_fl", "tyre_temp_fr", "tyre_temp_rl", "tyre_temp_rr"},
            {"Kabin", "outside", "cabin_temp", "ac_on", "ac_left", "ac_right", "ac_fan", "belt_open", "belt_passenger_open"},
            {"Sensor parkir"}};

    static {
        String[] all = {"gear", "Posisi gigi", "reverse", "Gigi mundur (R)", "speed", "Kecepatan", "rpm", "Putaran mesin", "steering", "Sudut setir", "brake", "Rem", "door_fl", "Pintu kiri depan", "door_fr", "Pintu kanan depan",
                "door_rl", "Pintu kiri belakang", "door_rr", "Pintu kanan belakang", "trunk", "Bagasi", "hood", "Kap mesin", "turn_left", "Sein kiri", "turn_right", "Sein kanan", "lamps_small", "Lampu kecil", "lamps_low", "Lampu utama",
                "lamps_high", "Lampu jauh", "lamps_fog", "Lampu kabut", "fuel", "Bensin (liter)", "fuel_percent", "Bensin (persen)", "battery", "Baterai penggerak", "range", "Jarak tempuh", "power", "Daya", "coolant", "Suhu mesin",
                "gearbox", "Suhu transmisi", "oil_life", "Umur oli", "volts", "Tegangan aki", "outside", "Suhu luar", "belt_open", "Sabuk pengemudi", "gear_step", "Gigi yang dipakai",
                "tyre_fl", "Ban kiri depan", "tyre_fr", "Ban kanan depan", "tyre_rl", "Ban kiri belakang", "tyre_rr", "Ban kanan belakang"};
        for (int i = 0; i < all.length; i += 2) NAMES.put(all[i], all[i + 1]);
    }

    static String name(String signal) {
        String n = NAMES.get(signal);
        if (n != null) return Lang.t(n);
        Extra e = Extra.of(signal);
        return e == null ? signal : Lang.t(e.name);
    }

    private final SettingsView panel;
    private final Context context;
    private Lab lab;
    /** What the guide looks for, as Finder.what; the states that it asks for next. */
    private String signal;
    private int kind;
    private boolean recording, results, kept;
    private long since;
    private int stop;

    SensorPage(SettingsView panel) {
        this.panel = panel;
        context = panel.getContext();
    }

    private Lab lab() {
        if (lab == null) lab = new Lab(context, panel.host.signals(), panel.body::invalidate);
        return lab;
    }

    /** The signals that nearly every car has: what is missing of these is worth mapping. */
    private static final String[] COMMON = {"gear", "reverse", "speed", "rpm", "steering", "brake", "door_fl", "door_fr", "door_rl", "door_rr", "trunk", "turn_left", "turn_right", "lamps_small", "lamps_low", "fuel", "coolant", "outside", "volts"};
    /** 0: what is not heard, 1: what is; -1: whichever has something to do. */
    private int tab = -1;
    /** The guide was opened for one signal, so one step back leaves it. */
    private boolean direct;
    private boolean forgetting;

    void closed() {
        tab = -1;
        direct = forgetting = false;
        if (lab == null) return;
        lab.quit();
        lab = null;
        signal = null;
        recording = results = kept = false;
    }

    /** One step back within the guide. */
    boolean back() {
        forgetting = false;
        if (signal == null || direct && !results && (lab == null || lab.tried == null)) {
            closed();
            return false;
        }
        if (lab != null && lab.tried != null) lab.attempt(null);
        else if (results) results = false;
        else {
            signal = null;
            recording = kept = false;
        }
        panel.top();
        return true;
    }

    void draw(Sheet s, String inner) {
        if (inner == null) {
            if (lab != null && !lab.records()) {
                lab.quit();
                lab = null;
                signal = null;
                direct = recording = results = kept = false;
            }
            overview(s);
        } else if (inner.equals("help")) help(s);
        else if (inner.equals("profile")) panel.profiles(s);
        else if (inner.equals("raw")) raw(s);
        else if (inner.equals("scan")) scan(s);
        else if (inner.equals("address")) addresses(s);
        else if (inner.equals("adb")) adb(s);
        else if (signal == null) choose(s);
        else guide(s);
    }

    // ---- where the signals come from

    private static String source(String type) {
        switch (type) {
            case "log": return "Log sistem (CAN box)";
            case "settings": return "Setelan sistem head unit";
            case "broadcast": return "Siaran dari head unit";
            case "nwd": return "Layanan NWD";
            case "property": return "Android Automotive (VHAL)";
            case "obd": return "Adaptor OBD-II";
            case "network": return "Jaringan (ESP32, candump)";
            default: return type;
        }
    }

    private boolean heard(String id) {
        Signal k = Signal.of(id);
        Extra e = k == null ? Extra.of(id) : null;
        return (k != null || e != null) && panel.host.signals().from(k != null ? k.ordinal() : Signal.COUNT + e.slot) != null;
    }

    /** First what is heard and what is not; all about where it comes from is one step further. */
    private void overview(Sheet s) {
        int got = 0, not = 0;
        for (String id : COMMON) if (heard(id)) got++;
        else if (Switch.on(id)) not++;
        s.row("unit", Icons.UNIT, Lang.f("Head unit %s", HeadUnit.name(context)), Lang.f("%s terbaca · %s belum", got, not), null, null, s.t.ink);
        boolean logs = false;
        for (Source o : panel.host.signals().sources) logs |= o.what.type.equals("log") && !LogSource.allowed(context);
        if (logs) permission(s);
        s.gap(6);
        int shown = tab >= 0 ? tab : not > 0 ? 0 : 1;
        s.choice("tab", null, new String[]{Lang.t("Belum terbaca"), Lang.t("Terbaca")}, shown, i -> tab = i);
        s.gap(6);
        if (shown == 0) {
            for (String id : COMMON) if (!heard(id) && Switch.on(id) && (Signal.of(id) != null || Extra.of(id) != null)) s.row("miss" + id, -1, name(id), null, Lang.t("Petakan"), () -> {
                panel.into("lab", Lang.t("Petakan sensor"));
                direct = true;
                begin(id);
            }, s.t.ink);
            if (not == 0) s.note(Lang.t("Semua yang umum sudah terbaca."));
            s.row("others", Icons.LOCATE, Lang.t("Sensor lainnya"), null, () -> panel.into("lab", Lang.t("Petakan sensor")));
        } else signals(s);
        s.gap(10);
        s.row("help", Icons.INFO, Lang.t("Sensor tidak terbaca?"), Lang.t("Adaptor, komputer, cara baca"), null, () -> panel.into("help", Lang.t("Sensor tidak terbaca?")), s.t.ink);
        panel.body.postInvalidateDelayed(300);
    }

    private void permission(Sheet s) {
        s.note(Lang.t("Log sistem butuh izin READ_LOGS. Anima bisa memberikannya sendiri lewat ADB head unit ini, atau jalankan dari komputer: adb shell pm grant id.anima android.permission.READ_LOGS"));
        s.buttons("grant", new String[]{Lang.t("Beri izin baca log")}, true, i -> grant());
    }

    private void help(Sheet s) {
        String how = panel.text(Prefs.PROFILE, Garage.AUTO);
        s.row("how", Icons.UNIT, Lang.t("Cara baca"), how.equals(Garage.AUTO) ? Lang.t("Otomatis") : how, () -> panel.into("profile", Lang.t("Cara baca")));
        s.heading(Lang.t("Sumber sinyal"));
        CarSignals all = panel.host.signals();
        for (Source o : all.sources) {
            String says = o.state == Source.SPEAKS ? "Terbaca" : o.state == Source.BLOCKED ? "Perlu izin" : o.state == Source.FAILED ? "Gagal" : "Menunggu";
            s.row("src" + o.number, Icons.WAVE, Lang.t(source(o.what.type)), o.about == null ? o.what.id : o.what.id + " · " + o.about, Lang.t(says), null, o.state == Source.SPEAKS ? s.t.ink : s.t.second);
        }
        if (all.sources.isEmpty()) s.note(Lang.t("Belum ada sumber sinyal. Pilih cara baca, sambungkan OBD-II, atau cari di log sistem."));
        s.heading(Lang.t("Memetakan sensor"));
        s.row("adb", Icons.CHIP, Lang.t("Lewat ADB dari komputer"), Lang.t("Disarankan. Semua yang didengar head unit terbaca sekaligus, dan AI bisa ikut membantu."), null, () -> panel.into("adb", Lang.t("Petakan lewat ADB")), s.t.ink);
        s.row("lab", Icons.LOCATE, Lang.t("Di sini bersama pemandu"), Lang.t("Cadangan tanpa komputer: gerakkan sesuatu di mobil, lalu pastikan hasilnya."), null, () -> panel.into("lab", Lang.t("Petakan sensor")), s.t.ink);
        s.row("raw", Icons.TALK, Lang.t("Pesan mentah dan rekaman"), null, () -> panel.into("raw", Lang.t("Pesan mentah")));
        s.row("scan", Icons.SEARCH, Lang.t("Cari CAN box di log sistem"), null, () -> {
            panel.into("scan", Lang.t("Cari di log sistem"));
            lab().scan(10);
        });
        s.heading(Lang.t("Adaptor OBD-II"));
        panel.pick(s, Prefs.OBD, null, "off", new String[]{"off", "bluetooth", "wifi"}, new String[]{"Mati", "Bluetooth", "Wi-Fi"}, SettingsView.SOURCES);
        String obd = panel.text(Prefs.OBD, "off");
        if (obd.equals("bluetooth")) s.row("address", Icons.BLUETOOTH, Lang.t("Adaptor"), panel.text(Prefs.OBD_NAME, Lang.t("Pilih")), () -> panel.into("address", Lang.t("Pilih adaptor")));
        if (obd.equals("wifi")) address(s, Prefs.OBD_HOST, "192.168.0.10", Prefs.OBD_PORT, 35000);
        if (!obd.equals("off")) s.note(Lang.t("Anima hanya mengirim permintaan baca (mode 01, 09, 21, 22). Tidak ada perintah yang mengubah mobil."));
        s.heading(Lang.t("Jaringan"));
        panel.pick(s, Prefs.NET, null, "off", new String[]{"off", "tcp", "udp"}, new String[]{"Mati", "TCP", "UDP"}, SettingsView.SOURCES);
        if (!panel.text(Prefs.NET, "off").equals("off")) {
            address(s, panel.text(Prefs.NET, "off").equals("tcp") ? Prefs.NET_HOST : null, "192.168.4.1", Prefs.NET_PORT, 3333);
            s.note(Lang.t("Terima baris JSON seperti {\"speed\": 47} atau pesan CAN seperti 123#11223344, misalnya dari ESP32."));
        }
        if (Garage.changes(context).optJSONArray("sources") != null) {
            s.gap(12);
            s.row("forget", Icons.BIN, Lang.t(forgetting ? "Ketuk lagi untuk menghapus pemetaan" : "Hapus semua pemetaan buatanku"), null, null, () -> {
                forgetting = !forgetting;
                if (forgetting) return;
                JSONObject o = Garage.changes(context);
                o.remove("sources");
                Garage.change(context, o);
                panel.host.apply(SettingsView.SOURCES);
            }, s.t.red);
        }
    }

    /** The way that is recommended: from a computer, with tools/probe.py. */
    private void adb(Sheet s) {
        android.content.ContentResolver r = context.getContentResolver();
        boolean opened = Settings.Global.getInt(r, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0, usb = Settings.Global.getInt(r, Settings.Global.ADB_ENABLED, 0) != 0;
        boolean wifi = Settings.Global.getInt(r, "adb_wifi_enabled", 0) != 0;
        long ago = android.os.SystemClock.elapsedRealtime() - Bench.askedAt;
        if (Bench.askedAt > 0 && ago < 120_000) s.value(Lang.t("Komputer"), Lang.t(Bench.listens() ? "Sedang mendengarkan" : "Tersambung"), s.t.green);
        s.note(Lang.t("Dari komputer, log, setelan, dan siaran head unit terbaca sekaligus. Kamu cukup menggerakkan pintu, tuas, atau lampu, dan memastikan setiap sensor sebelum dipasang."));
        s.heading(Lang.t("1. Nyalakan ADB di head unit"));
        s.row("dev", Icons.GEAR, Lang.t("Opsi pengembang"), null, Lang.t(opened ? "Nyala" : "Mati"), () -> panel.host.start(new android.content.Intent(opened ? Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS : Settings.ACTION_DEVICE_INFO_SETTINGS)), opened ? s.t.green : s.t.ink);
        if (!opened) s.note(Lang.t("Buka Setelan Android, Tentang, lalu ketuk Nomor build tujuh kali."));
        s.row("usb", Icons.CHIP, Lang.t("Debugging USB atau ADB jaringan"), null, Lang.t(usb || wifi ? "Nyala" : "Mati"), () -> panel.host.start(new android.content.Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)), usb || wifi ? s.t.green : s.t.ink);
        if (!usb && !wifi) s.note(Lang.t("Beberapa head unit meminta kode pabrik untuk membukanya; tanyakan penjualnya."));
        s.heading(Lang.t("2. Sambungkan komputer"));
        String at = Links.address();
        s.note(Lang.t("Dengan kabel USB, atau di Wi-Fi yang sama:"));
        code(s, "adb connect " + (at == null ? "IP" : at) + ":5555");
        s.heading(Lang.t("3. Jalankan alatnya"));
        s.note(Lang.t("Unduh kode Anima di komputer, lalu:"));
        code(s, "python tools/probe.py doctor");
        s.note(Lang.t("Atau buka foldernya dengan asisten AI dan minta: \"petakan mobilku\". Panduannya ada di docs/AI_MAPPING.md; AI selalu bertanya dahulu sebelum memasang sensor."));
        s.note(Lang.t("Alat ini hanya mendengarkan. Setelah selesai, matikan lagi ADB jaringan: siapa pun di Wi-Fi yang sama bisa memakainya."));
        panel.body.postInvalidateDelayed(1500);
    }

    /** What is to be typed at the computer. */
    private static void code(Sheet s, String text) {
        s.box(s.left - Sheet.OUT, s.y, s.right + Sheet.OUT, s.y + 54, Sheet.ROUND, Sheet.card(s.t.night));
        s.type(18, android.graphics.Typeface.MONOSPACE, s.t.ink, android.graphics.Paint.Align.LEFT);
        s.c.drawText(s.fit(text, s.right - s.left), s.left, s.y + 33, s.text);
        s.y += 68;
    }

    private void address(Sheet s, String host, String usual, String port, int number) {
        if (host != null) s.row(host, -1, Lang.t("Alamat"), panel.text(host, usual), () -> panel.ask(Lang.t("Alamat"), panel.text(host, usual), InputType.TYPE_CLASS_PHONE, v -> panel.put(host, v, SettingsView.SOURCES)));
        int now = panel.prefs.getInt(port, number);
        s.row(port, -1, "Port", String.valueOf(now), () -> panel.ask("Port", String.valueOf(now), InputType.TYPE_CLASS_NUMBER, v -> {
            try {
                panel.put(port, Math.max(1, Math.min(65535, Integer.parseInt(v))), SettingsView.SOURCES);
            } catch (NumberFormatException ignored) { }
        }));
    }

    @SuppressWarnings({"MissingPermission", "deprecation"})
    private void addresses(Sheet s) {
        s.note(Lang.t("Pasangkan adaptor di setelan Bluetooth Android dahulu, biasanya dengan PIN 1234 atau 0000."));
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        try {
            if (a != null && a.isEnabled()) for (BluetoothDevice d : a.getBondedDevices()) panel.choose(s, d.getAddress(), d.getName() == null ? d.getAddress() : d.getName(), d.getAddress(), d.getAddress().equals(panel.text(Prefs.OBD_ADDRESS, "")), () -> {
                panel.prefs.edit().putString(Prefs.OBD_NAME, d.getName()).apply();
                panel.put(Prefs.OBD_ADDRESS, d.getAddress(), SettingsView.SOURCES);
            });
            else s.note(Lang.t("Bluetooth mati."));
        } catch (SecurityException e) {
            s.note(Lang.t("Izin Bluetooth belum diberikan."));
        }
    }

    private void grant() {
        new Thread(() -> {
            String said;
            try {
                said = Adb.run(context, "pm grant " + context.getPackageName() + " " + Manifest.permission.READ_LOGS + " && echo ok", true);
            } catch (java.io.IOException e) {
                said = e.getMessage();
            }
            String end = said == null ? "" : said.trim();
            panel.post(() -> {
                boolean done = LogSource.allowed(context);
                panel.say(done ? Lang.t("Izin diberikan. Bila belum terbaca, mulai ulang Anima.") : Lang.f("ADB head unit ini tidak bisa dipakai (%s). Beri izin dari komputer.", end));
                if (done) panel.host.apply(SettingsView.SOURCES);
            });
        }, "grant").start();
    }

    // ---- what is heard

    private void signals(Sheet s) {
        CarState state = panel.host.state();
        CarSignals all = panel.host.signals();
        s.note(Lang.t("Matikan sensor yang salah atau tidak dikirim head unit ini. Pemetaannya tetap tersimpan."));
        for (Signal k : Signal.values()) if (!Switch.on(k.id)) flip(s, k.id, null);
        for (Extra e : Extra.all()) if (!Switch.on(e.id)) flip(s, e.id, null);
        int n = 0;
        for (Signal k : Signal.values()) {
            Source from = all.from(k.ordinal());
            if (from == null) continue;
            float v = k.of(state);
            flip(s, k.id, (k.kind == 'f' ? Lang.t(v != 0 ? "Ya" : "Tidak") : k.kind == 'g' ? state.gear() == 0 ? "?" : String.valueOf(state.gear()) : trim(v) + (k.unit.isEmpty() ? "" : " " + k.unit)) + "  ·  " + from.what.id);
            n++;
        }
        for (Extra e : Extra.all()) if (!Float.isNaN(state.more[e.slot])) {
            Source from = all.from(Signal.COUNT + e.slot);
            flip(s, e.id, Reading.of(e.id).text(state) + (from == null ? "" : "  ·  " + from.what.id));
            n++;
        }
        if (n == 0) s.note(Lang.t("Belum ada yang terbaca. Hidupkan kontak mobil dan periksa sumber sinyal."));
    }

    private void flip(Sheet s, String id, String says) {
        Float high = highs.get(id);
        if (high != null && !s.seen(s.y, high)) {
            s.y += high;
            return;
        }
        float y = s.y;
        s.toggle("on" + id, name(id), says == null ? Lang.t("Dimatikan") : says, Switch.on(id), on -> panel.switched(id, on, SettingsView.SOURCES));
        highs.put(id, s.y - y);
    }

    /** How high each switch was drawn: what is not seen is not drawn again. */
    private final java.util.Map<String, Float> highs = new java.util.HashMap<>();

    private static String trim(float v) { return Float.isNaN(v) ? "–" : v == Math.rint(v) ? String.valueOf((long) v) : String.format(Lang.locale(), "%.1f", v); }

    private void raw(Sheet s) {
        Lab l = lab();
        s.toggle("rec", Lang.t("Rekam ke berkas"), l.trace == null ? Lang.t("Untuk dibaca di komputer atau oleh AI. Lihat docs/AI_MAPPING.md.") : l.trace.getPath(), l.records(), on -> l.record(on));
        if (l.records()) s.buttons("mark", new String[]{Lang.t("Beri tanda")}, true, i -> panel.ask(Lang.t("Apa yang baru kamu lakukan?"), "", InputType.TYPE_CLASS_TEXT, l::mark));
        s.gap(4);
        s.type(16, android.graphics.Typeface.MONOSPACE, s.t.second, android.graphics.Paint.Align.LEFT);
        for (String line : l.lines) {
            s.type(16, android.graphics.Typeface.MONOSPACE, s.t.second, android.graphics.Paint.Align.LEFT);
            if (s.seen(s.y, 26)) s.c.drawText(s.fit(line, s.right - s.left), s.left, s.y + 18, s.text);
            s.y += 26;
        }
        if (l.lines.isEmpty()) s.note(Lang.t("Menunggu pesan…"));
    }

    private void scan(Sheet s) {
        Lab l = lab();
        s.note(Lang.t("Banyak head unit menulis pesan CAN box ke log sistem. Anima mendengarkan 10 detik dan mencari baris yang berisi byte. Buka-tutup pintu atau nyalakan lampu selama mencari."));
        if (!LogSource.allowed(context)) {
            s.buttons("grant", new String[]{Lang.t("Beri izin baca log")}, true, i -> grant());
            return;
        }
        if (l.scanning) s.note(Lang.t("Mendengarkan…"));
        else s.buttons("again", new String[]{Lang.t("Cari lagi")}, true, i -> l.scan(10));
        if (l.tags != null) for (Lab.Tag t : l.tags) s.row("tag" + t.name, Icons.WAVE, t.name, t.example, String.valueOf(t.lines), () -> {
            try {
                Lab.listen(context, t);
                panel.host.apply(SettingsView.SOURCES);
                closed();
                panel.show("sensors");
                panel.say(Lang.f("%s sekarang jadi sumber sinyal. Lanjutkan dengan memetakan sensor.", t.name));
            } catch (JSONException e) {
                panel.say(e.getMessage());
            }
        }, s.t.ink);
        if (!l.scanning && l.tags != null && l.tags.isEmpty()) s.note(Lang.t("Tidak ada baris yang berisi byte."));
    }

    // ---- the guide

    private void choose(Sheet s) {
        lab();
        s.note(Lang.t("Pilih apa yang ingin dipetakan. Anima hanya mendengarkan; mobil tidak menerima perintah apa pun."));
        for (String[] g : GROUPS) {
            s.heading(Lang.t(g[0]));
            List<String> ids = new ArrayList<>(Arrays.asList(g).subList(1, g.length));
            if (ids.isEmpty()) for (int side = 0; side < Park.SIDES; side++) for (int i = 0; i < Park.EACH; i++) ids.add(Park.id(side, i));
            for (String id : ids) entry(s, id);
        }
        s.heading(Lang.t("Lainnya"));
        for (Extra e : Extra.all()) {
            boolean listed = e.id.startsWith("park_");
            for (String[] g : GROUPS) listed |= Arrays.asList(g).contains(e.id);
            if (!listed) entry(s, e.id);
        }
        s.gap(8);
        s.buttons("new", new String[]{Lang.t("Sensor baru buatanku")}, false, i -> panel.ask(Lang.t("Nama sensor"), "", InputType.TYPE_CLASS_TEXT, this::invent));
    }

    /** A sensor that nobody has thought of: it gets a name, and with it a card. */
    private void invent(String name) {
        String id = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
        if (id.isEmpty()) return;
        try {
            JSONObject o = new JSONObject().put("id", id).put("name", name), all = Garage.changes(context);
            Extra.declare(o);
            JSONArray named = all.optJSONArray("signals");
            if (named == null) all.put("signals", named = new JSONArray());
            named.put(o);
            Garage.change(context, all);
            begin(id);
        } catch (JSONException e) {
            panel.say(e.getMessage());
        }
    }

    private void entry(Sheet s, String id) {
        CarSignals all = panel.host.signals();
        Signal k = Signal.of(id);
        Extra e = k == null ? Extra.of(id) : null;
        if (k == null && e == null) return;
        Source from = all.from(k != null ? k.ordinal() : Signal.COUNT + e.slot);
        s.row("map" + id, -1, name(id), null, Lang.t(from != null ? "Terbaca" : "Belum"), () -> begin(id), from != null ? s.t.second : s.t.ink);
    }

    private void begin(String id) {
        signal = id;
        Signal k = Signal.of(id);
        kind = k != null ? k.kind == 'f' ? Finder.FLAG : k.kind == 'g' ? Finder.PLACE : Finder.NUMBER : Extra.of(id).flag ? Finder.FLAG : Finder.NUMBER;
        lab().look(id, kind);
        recording = results = kept = false;
        stop = 0;
        panel.top();
    }

    /** The places of the lever that this car has. */
    private static String[] levers() {
        if (!Vehicle.now.manual) return new String[]{"P", "R", "N", "D"};
        String[] all = new String[Vehicle.now.steps + 2];
        all[0] = "N";
        for (int i = 1; i <= Vehicle.now.steps; i++) all[i] = String.valueOf(i);
        all[all.length - 1] = "R";
        return all;
    }

    private static final long LONG_MS = 4000;

    private void record(float value, String name) {
        Lab l = lab();
        l.finder.begin(value, name);
        l.mark(signal + " = " + name);
        recording = true;
        since = System.currentTimeMillis();
        panel.postDelayed(() -> {
            if (!recording || lab != l || l.finder == null) return;
            recording = false;
            l.finder.rest();
            stop++;
            panel.body.invalidate();
        }, LONG_MS);
    }

    private void guide(Sheet s) {
        Lab l = lab();
        s.type(24, Theme.medium, s.t.ink, android.graphics.Paint.Align.LEFT);
        s.c.drawText(s.fit(name(signal), s.right - s.left), s.left, s.y + 24, s.text);
        s.y += 44;
        if (kept) {
            s.note(Lang.f("%s sudah terpasang. Nilainya sekarang langsung dipakai di layar dan bisa disematkan sebagai kartu.", name(signal)));
            s.buttons("next", new String[]{Lang.t("Petakan yang lain"), Lang.t("Selesai")}, true, i -> {
                signal = null;
                kept = false;
                if (i == 1) panel.back();
                panel.top();
            });
            return;
        }
        if (l.tried != null) {
            attempt(s, l);
            return;
        }
        if (results) {
            results(s, l);
            return;
        }
        s.value(Lang.t("Pesan yang didengar"), String.valueOf(l.heard), s.t.ink);
        s.gap(6);
        if (l.finder.steps() == 0 && !recording) s.note(Lang.t(kind == Finder.PLACE ? "Dengan mobil berhenti dan rem diinjak, pindahkan tuas ke sebuah posisi, lalu ketuk posisi itu di bawah. Ulangi untuk setiap posisi."
                : kind == Finder.FLAG ? "Biarkan dahulu dalam keadaan mati atau tertutup, lalu ketuk Rekam. Setelah itu ikuti langkahnya." : "Baca angkanya di dashboard, lalu ketikkan di sini. Ulangi dengan dua atau tiga angka yang berbeda jauh."));
        for (int i = 0; i < l.finder.steps(); i++) s.value((i + 1) + ". " + Lang.t(l.finder.name(i)), Lang.t(recording && i == l.finder.steps() - 1 ? "Merekam…" : "Terekam"), s.t.ink);
        if (recording) {
            s.bar((System.currentTimeMillis() - since) / (float) LONG_MS, s.t.blue);
            s.note(Lang.t("Tahan keadaan ini sampai selesai."));
            panel.body.postInvalidateDelayed(60);
            return;
        }
        s.gap(8);
        if (kind == Finder.PLACE) {
            String[] all = levers();
            s.choice("lever", Lang.t("Tuas sekarang di"), all, -1, i -> record(Signal.lever(all[i]), all[i]));
        } else if (kind == Finder.FLAG) {
            boolean on = l.finder.steps() % 2 == 1;
            s.note(Lang.f(on ? "Sekarang nyalakan atau buka: %s. Lalu ketuk Rekam." : "Sekarang matikan atau tutup: %s. Lalu ketuk Rekam.", name(signal)));
            s.buttons("rec", new String[]{Lang.t("Rekam")}, true, i -> record(on ? 1 : 0, on ? "Nyala" : "Mati"));
        } else s.buttons("rec", new String[]{Lang.t("Ketik angka dan rekam")}, true, i -> panel.ask(Lang.t("Angka di dashboard"), "", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED, v -> {
            try {
                record(Float.parseFloat(v.replace(',', '.')), v);
            } catch (NumberFormatException ignored) { }
        }));
        int least = kind == Finder.FLAG ? 4 : 2;
        if (l.finder.steps() > 0) s.buttons("done", l.finder.steps() >= least ? new String[]{Lang.t("Cari sinyalnya"), Lang.t("Hapus yang terakhir")} : new String[]{Lang.t("Hapus yang terakhir")}, false, i -> {
            if (i == 0 && l.finder.steps() >= least) {
                results = true;
                found = l.finder.find();
                panel.top();
            } else l.finder.undo();
        });
    }

    private List<Finder.Found> found = new ArrayList<>();

    private void results(Sheet s, Lab l) {
        if (found.isEmpty()) {
            s.note(Lang.t("Tidak ada pesan yang berubah persis seperti langkahmu. Tambahkan langkah lagi, periksa sumber sinyal, atau sensor ini memang tidak dikirim ke head unit."));
            s.buttons("more", new String[]{Lang.t("Tambah langkah"), Lang.t("Ulang dari awal")}, true, i -> {
                results = false;
                if (i == 1) begin(signal);
            });
            return;
        }
        s.note(Lang.f("%s kemungkinan, yang paling cocok di atas. Pilih satu untuk dicoba.", found.size()));
        for (int i = 0; i < found.size(); i++) {
            Finder.Found f = found.get(i);
            s.row("found" + i, -1, f.says, f.source, null, () -> {
                l.attempt(f);
                panel.top();
            }, s.t.ink);
        }
        s.gap(8);
        s.buttons("more", new String[]{Lang.t("Tambah langkah agar lebih pasti")}, false, i -> results = false);
    }

    /** Nothing is taken over before the user has seen it follow their hand. */
    private void attempt(Sheet s, Lab l) {
        String now = Float.isNaN(l.says) ? "–" : kind == Finder.FLAG ? Lang.t(l.says != 0 ? "Nyala" : "Mati") : kind == Finder.PLACE ? lever(l.says) : trim(l.says);
        s.box(s.left - Sheet.OUT, s.y, s.right + Sheet.OUT, s.y + 130, Sheet.ROUND, Sheet.card(s.t.night));
        s.type(60, Theme.medium, s.t.ink, android.graphics.Paint.Align.CENTER);
        s.c.drawText(now, (s.left + s.right) / 2, s.y + 84, s.text);
        s.y += 142;
        s.note(l.tried.says);
        s.paragraph(Lang.t(kind == Finder.PLACE ? Vehicle.now.manual ? "Coba gigi 1, lalu gigi tertinggi, lalu R. Apakah angka di atas selalu benar?" : "Coba pindahkan dari P ke D, lalu ke R. Apakah huruf di atas selalu benar?"
                : kind == Finder.FLAG ? "Nyalakan dan matikan beberapa kali. Apakah tulisan di atas ikut berubah?" : "Apakah angka di atas sama dengan yang di dashboard, juga saat berubah?"), s.left, s.y, s.right - s.left, 21, s.t.ink);
        s.y += 70;
        s.buttons("sure", new String[]{Lang.t("Ya, pasang di sini"), Lang.t("Bukan ini")}, true, i -> {
            if (i == 1) {
                l.mark("not this one");
                l.attempt(null);
                return;
            }
            try {
                l.keep();
                kept = true;
                results = false;
                lab.quit();
                lab = null;
                panel.host.apply(SettingsView.SOURCES);
                panel.top();
            } catch (JSONException e) {
                panel.say(e.getMessage());
            }
        });
        panel.body.postInvalidateDelayed(120);
    }

    private static String lever(float v) {
        int n = (int) v;
        return n >= CarState.FIRST ? String.valueOf(n - CarState.FIRST + 1) : n == CarState.PARK ? "P" : n == CarState.REVERSE ? "R" : n == CarState.NEUTRAL ? "N" : n == CarState.DRIVE ? "D" : "?";
    }
}
