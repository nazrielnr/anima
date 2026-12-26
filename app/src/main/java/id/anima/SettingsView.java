package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.RectF;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** All settings, in the same panel as the apps: what they are about at the side, one page of them beside it. A change shows itself at once in the launcher behind it. */
@SuppressLint("ViewConstructor")
final class SettingsView extends SidePanel {
    /** What has to be made anew after a change. */
    static final int LOOK = 1, MODEL = 2, QUALITY = 4, LAYOUT = 8, SOURCES = 16, ALL = 32, KEYS_TOO = 64;

    interface Host {
        CarState state();
        CarSignals signals();
        Buttons buttons();
        Navigator navigator();
        MapPane map();
        /** Where the car is, or null. */
        Location place();
        List<AppsView.App> apps();
        void apply(int what);
        /** Lets the user choose a file; what it is for, one of Take's. */
        void choose(int what);
        void start(Intent i);
        void replaySplash();
        /** Asks the user for something that Android guards. */
        void allow(String permission);
        /** Shows the camera of a side as if the car were about to turn there, see TurnWatch. */
        void turning(int side);
        /** Opens the view for parking; eye: the camera that is to be laid on the road, or -1. */
        void parking(int eye);
    }

    static final String CAR = "car", SENSORS = "sensors", LOOKS = "look", CARDS = "cards", BARS = "bars", POWER = "power", MAP = "map", COUNTRY = "country", UNITS = "units", APPS = "apps", CAMERA = "camera", BUTTONS = "buttons", ABOUT = "about";
    private static final String[] PAGE = {CAR, SENSORS, LOOKS, CARDS, BARS, POWER, MAP, COUNTRY, UNITS, CAMERA, BUTTONS, APPS, ABOUT};
    private static final String[] NAME = {"Mobil", "Sensor", "Tampilan", "Kartu", "Bar dan dock", "Performa", "Navigasi", "Negara", "Satuan", "Kamera", "Tombol setir", "Aplikasi", "Tentang"};
    private static final int[] SIGN = {Icons.CAR, Icons.WAVE, Icons.PALETTE, Icons.CARDS, Icons.PANE_LEFT, Icons.CHIP, Icons.MAPS, Icons.GLOBE, Icons.RULER, Icons.CAMERA, Icons.WHEEL, Icons.APPS, Icons.INFO};

    final Host host;
    final SharedPreferences prefs;
    /** The page, and what is open within it; null: the page itself. */
    private String page = CAR, inner;
    /** What was open before it, with its title: the way back. */
    private final java.util.ArrayDeque<String[]> before = new java.util.ArrayDeque<>();
    private String title;
    /** Something is typed in: what it is for, and who gets it. */
    private String asked;
    private Told told;
    private final SensorPage sensors;
    private final ShowroomPage showroom;
    private final CountryPage countries;
    private final CameraPage cameras;
    private final UpdatePage updates;
    private final ButtonsPage buttons;
    private String note;

    interface Told { void with(String s); }

    SettingsView(Context c, Theme theme, Host host, Frame frame) {
        super(c, theme, frame);
        this.host = host;
        prefs = Prefs.of(c);
        sensors = new SensorPage(this);
        showroom = new ShowroomPage(this);
        countries = new CountryPage(this);
        cameras = new CameraPage(this);
        updates = new UpdatePage(this);
        buttons = new ButtonsPage(this);
    }

    /** page: which one, with "/" and what is to be open in it; null: where it was. */
    void show(String to) {
        if (to != null && !to.isEmpty()) {
            String[] p = to.split("/", 2);
            page = java.util.Arrays.asList(PAGE).contains(p[0]) ? p[0] : CAR;
            inner = null;
            before.clear();
            if (p.length > 1) into(p[1], null);
        }
        asked = null;
        note = null;
        ui.open = null;
        show();
        top();
    }

    String page() { return inner == null ? page : page + "/" + inner; }

    /** Opens something within the page. */
    void into(String what, String title) {
        before.push(new String[]{inner, this.title});
        inner = what;
        this.title = title;
        asked = null;
        top();
    }

    @Override boolean back() {
        if (ui.open != null) {
            ui.open = null;
            body.invalidate();
        } else if (asked != null) {
            asked = null;
            keyboard(false);
        } else if (inner != null) {
            buttons.closed();
            String[] b = before.isEmpty() ? new String[2] : before.pop();
            inner = b[0];
            title = b[1];
        } else return false;
        top();
        return true;
    }

    @Override void closed() {
        sensors.closed();
        buttons.closed();
    }

    /** A sentence that stands above the page until something else is touched. */
    void say(String s) {
        note = s;
        post(this::top);
    }

    /** Asks for a line of text. */
    void ask(String what, String now, int type, Told told) {
        asked = what;
        this.told = told;
        field.setInputType(type);
        field.setText(now == null ? "" : now);
        field.setHint(what);
        field.setSelection(field.length());
        body.invalidate();
        postDelayed(() -> keyboard(true), 120);
    }

    @Override void entered(String s) {
        keyboard(false);
        Told t = told;
        asked = null;
        told = null;
        if (t != null) t.with(s.trim());
        body.invalidate();
    }

    @Override void typed(String s) { }

    @Override void list(Sheet s, boolean names) {
        for (int i = 0; i < PAGE.length; i++) {
            String p = PAGE[i];
            s.entry("page" + i, SIGN[i], Lang.t(NAME[i]), page.equals(p), names, () -> {
                keyboard(false);
                page = p;
                inner = asked = note = null;
                before.clear();
                sensors.closed();
                buttons.closed();
                top();
            });
        }
    }

    @Override void head(Sheet s) {
        float x = s.left;
        if (inner != null || asked != null) {
            if (s.on("back")) s.box(s.left - 12, s.y - 2, s.left + 40, s.y + 50, 26, theme.line);
            s.icons.draw(s.c, Icons.BACK, s.left + 14, s.y + 24, 32, theme.ink);
            s.hit("back", s.left - 20, s.y - 10, s.left + 46, s.y + 58, this::back);
            s.left += 50;
        }
        if (asked != null) {
            s.box(s.left, s.y - 6, s.right - 96, s.y + 52, Sheet.ROUND, Sheet.card(theme.night));
            field(s, s.left + 18, s.y - 6, s.right - 110, s.y + 52);
            s.box(s.right - 84, s.y - 6, s.right, s.y + 52, Sheet.ROUND, theme.blue);
            s.type(19, Theme.medium, 0xffffffff, android.graphics.Paint.Align.CENTER);
            s.c.drawText("OK", s.right - 42, s.y + 30, s.text);
            s.hit("ok", s.right - 84, s.y - 6, s.right, s.y + 52, () -> entered(field.getText().toString()));
            s.y += 70;
        } else {
            int n = java.util.Arrays.asList(PAGE).indexOf(page);
            s.title(inner != null && title != null ? title : Lang.t(NAME[Math.max(0, n)]));
        }
        s.left = x;
        s.y += 2;
    }

    @Override void page(Sheet s) {
        if (note != null) {
            s.gap(4);
            float high = s.paragraph(note, s.left, s.y + 14, s.right - s.left, 18, 0);
            s.box(s.left - Sheet.OUT, s.y, s.right + Sheet.OUT, s.y + high + 32, Sheet.ROUND, Theme.alpha(theme.blue, .16f));
            s.paragraph(note, s.left, s.y + 14, s.right - s.left, 18, theme.ink);
            s.hit("note", s.left - Sheet.OUT, s.y, s.right + Sheet.OUT, s.y + high + 32, () -> note = null);
            s.y += high + 48;
        }
        switch (page) {
            case CAR: car(s); break;
            case SENSORS: sensors.draw(s, inner); break;
            case LOOKS: looks(s); break;
            case CARDS: cards(s); break;
            case BARS: bars(s); break;
            case POWER: power(s); break;
            case MAP: map(s); break;
            case COUNTRY: countries.draw(s, inner); break;
            case UNITS: units(s); break;
            case CAMERA: cameras.draw(s, inner); break;
            case BUTTONS: buttons.draw(s, inner); break;
            case APPS: apps(s); break;
            default: about(s);
        }
    }

    // ---- shorthand

    String text(String key, String other) { return prefs.getString(key, other); }

    void put(String key, String v, int what) {
        prefs.edit().putString(key, v).commit(); // the dashcam's own process reads the file
        host.apply(what);
    }

    void put(String key, int v, int what) {
        prefs.edit().putInt(key, v).commit();
        host.apply(what);
    }

    void put(String key, boolean v, int what) {
        prefs.edit().putBoolean(key, v).commit();
        host.apply(what);
    }

    /** One of several words for a key. */
    void pick(Sheet s, String key, String name, String other, String[] values, String[] names, int what) {
        String now = text(key, other), all[] = new String[names.length];
        int at = -1;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(now)) at = i;
            all[i] = Lang.t(names[i]);
        }
        s.choice(key, name == null ? null : Lang.t(name), all, at, i -> put(key, values[i], what));
    }

    void pick(Sheet s, String key, String name, int other, int[] values, String[] names, int what) {
        int now = prefs.getInt(key, other), at = -1;
        String[] all = new String[names.length];
        for (int i = 0; i < values.length; i++) {
            if (values[i] == now) at = i;
            all[i] = Lang.t(names[i]);
        }
        s.choice(key, name == null ? null : Lang.t(name), all, at, i -> put(key, values[i], what));
    }

    void toggle(Sheet s, String key, String name, String below, boolean other, int what) {
        s.toggle(key, Lang.t(name), below == null ? null : Lang.t(below), prefs.getBoolean(key, other), on -> put(key, on, what));
    }

    // ---- the car

    private static final int[] PAINTS = {0, 0xf2f3f4, 0xc3c7cb, 0x7d848b, 0x272b2f, 0x0b0c0e, 0x8c1c1f, 0xc8322b, 0x1f3f77, 0x2f6fb0, 0x1f4a3a, 0x7a8a5c, 0xd9a441, 0xe0672b, 0x5a4033, 0x6b4a7d};

    private void car(Sheet s) {
        Context c = getContext();
        if (inner != null && inner.startsWith("catalog")) {
            showroom.draw(s, inner.length() > 8 ? inner.substring(8) : "");
            return;
        }
        if ("model".equals(inner)) {
            String now = text(Prefs.MODEL, "");
            choose(s, "own", Lang.t("Sesuai profil"), Cars.name(Vehicle.now.model), now.isEmpty(), () -> put(Prefs.MODEL, "", MODEL));
            for (String id : Cars.all(c)) choose(s, "m" + id, Cars.name(id), id.endsWith(".glb") ? Lang.t("Model sendiri") : null, now.equals(id), () -> {
                prefs.edit().remove(Prefs.MODEL_TURN).commit();
                put(Prefs.MODEL, id, MODEL);
            });
            if (now.endsWith(".glb")) pick(s, Prefs.MODEL_TURN, "Putar model bila depannya terbalik", 0, new int[]{0, 1, 2, 3}, new String[]{"0°", "90°", "180°", "270°"}, MODEL);
            s.gap(10);
            s.buttons("glb", new String[]{Lang.t("Impor model 3D (.glb)")}, true, i -> host.choose(Take.MODEL));
            s.note(Lang.f("Atau salin berkas .glb ke %s. Nama bagian seperti door_fl, wheel_rr, dan tail_light membuat pintu, roda, dan lampunya hidup.", Cars.folder(c).getPath()));
            return;
        }
        if (inner != null && inner.startsWith("gauge")) {
            int at = inner.charAt(5) - '0';
            for (Reading r : Reading.all()) choose(s, "g" + r.id, Lang.t(r.name), r.known(host.state()) ? r.text(host.state()) : null, Reading.row[at].id.equals(r.id), () -> {
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < Reading.ROW; i++) all.append(i > 0 ? "," : "").append(i == at ? r.id : Reading.row[i].id);
                put(Prefs.GAUGES, all.toString(), LOOK);
                back();
            });
            return;
        }
        boolean chosen = prefs.contains(Prefs.CAR_SPEC) || !text(Prefs.PROFILE, Garage.AUTO).equals(Garage.AUTO);
        boolean custom = Garage.custom(getContext());
        String car = !chosen || Vehicle.now.name.isEmpty() ? Lang.t("Belum dipilih") : custom ? Lang.t("Custom") + "  ·  " + Vehicle.now.name : Vehicle.now.name;
        s.row("catalog", Icons.CAR, car, custom ? Lang.t("Dipetakan sendiri") : Lang.t("Bentuk, tangki, dan transmisi"), Lang.t("Ganti"), () -> into("catalog", Lang.t("Ganti mobil")), theme.ink);
        s.heading(Lang.t("Tampilan"));
        int paint = Vehicle.color(text(Prefs.PAINT, null), 0) & 0xffffff, at = 0;
        for (int i = 1; i < PAINTS.length; i++) if (PAINTS[i] == paint && text(Prefs.PAINT, null) != null) at = i;
        s.swatches("paint", Lang.t("Warna bodi"), PAINTS, at, Vehicle.now.paint, i -> put(Prefs.PAINT, i == 0 ? null : String.format(Locale.ROOT, "#%06x", PAINTS[i]), MODEL));
        s.row("model", Icons.CUBE, Lang.t("Model 3D"), Cars.name(text(Prefs.MODEL, "").isEmpty() ? Vehicle.now.model : text(Prefs.MODEL, "")), () -> into("model", Lang.t("Model 3D")));
        s.heading(Lang.t("Spesifikasi"));
        pick(s, Prefs.TRANSMISSION, "Transmisi", "auto", new String[]{"auto", "automatic", "manual"}, new String[]{"Sesuai mobil", "Otomatis", "Manual"}, SOURCES);
        if (Vehicle.now.manual) s.choice("gears", Lang.t("Jumlah gigi maju"), new String[]{"4", "5", "6", "7"}, Vehicle.now.steps - 4, i -> put(Prefs.GEAR_COUNT, i + 4, LOOK));
        s.heading(Lang.t("Angka di layar mobil"));
        for (int i = 0; i < Reading.ROW; i++) {
            int n = i;
            Reading r = Reading.row[i];
            s.row("row" + i, -1, Lang.t(r.name), r.known(host.state()) ? r.text(host.state()) : Lang.t("Belum terbaca"), () -> into("gauge" + n, Lang.t("Pilih angka")));
        }
        s.gap(14);
        toggle(s, Prefs.DEMO, "Mode demo", "Launcher memakai mobil pura-pura, untuk mencoba tanpa mobil.", false, ALL);
    }

    /** How the signals are read: that is about the head unit, so it stands with the sensors. */
    void profiles(Sheet s) {
        Context c = getContext();
        s.note(Lang.t("Ini soal head unit, bukan mobilnya. Biarkan \"Otomatis\" kecuali sensor tidak terbaca."));
        String now = text(Prefs.PROFILE, Garage.AUTO);
        choose(s, "auto", Lang.t("Otomatis"), HeadUnit.name(c) + " → " + HeadUnit.profile(c), now.equals(Garage.AUTO), () -> profile(Garage.AUTO));
        for (Garage.Entry e : garage()) choose(s, "p" + e.id, e.name, (e.own ? Lang.t("Profil sendiri") + " · " : "") + (e.note == null || e.note.isEmpty() ? e.id : Lang.t(e.note)), now.equals(e.id), () -> profile(e.id));
        s.gap(10);
        s.buttons("load", new String[]{Lang.t("Impor profil (.json)"), Lang.t("Bagikan profil ini")}, false, i -> {
            if (i == 0) host.choose(Take.PROFILE);
            else give();
        });
        s.note(Lang.f("Berkas juga bisa disalin langsung ke %s", Garage.folder(c).getPath()));
    }

    private List<Garage.Entry> garage;
    private long garageAt;

    List<Garage.Entry> garage() { // read from files, so not with each picture
        if (garage == null || System.currentTimeMillis() - garageAt > 5000) {
            garage = Garage.all(getContext());
            garageAt = System.currentTimeMillis();
        }
        return garage;
    }

    void taken() { garage = null; }

    private void profile(String id) {
        Garage.use(getContext(), id); // one of one's own is its own car
        if (!prefs.contains(Prefs.CAR_SPEC)) prefs.edit().remove(Prefs.CAR).commit(); // that car was one with its profile
        put(Prefs.PROFILE, id, MODEL | SOURCES | LOOK);
    }

    private void give() {
        try {
            say(Lang.f("Profil tersimpan di %s", Garage.give(getContext()).getPath()));
        } catch (java.io.IOException e) {
            say(e.getMessage());
        }
    }

    /** An entry of a list of which one is chosen. */
    void choose(Sheet s, String id, String name, String below, boolean chosen, Runnable tap) {
        float y = s.y;
        s.plain = true;
        s.keep = 36;
        s.row(id, -1, name, below, null, tap, theme.ink);
        s.plain = false;
        s.keep = 0;
        if (chosen) s.tick(s.right - 12, (y + s.y) / 2);
    }

    // ---- how it looks

    private static final int[] ACCENTS = {0, 0x3e6ae1, 0x1f9d8f, 0x2f9e44, 0xe8890c, 0xd9480f, 0xe03131, 0xc2255c, 0x7950f2, 0x868e96};

    /** One signal or one part of the screen is switched on or off; what has been mapped stays. */
    void switched(String id, boolean on, int what) { put(Prefs.OFF, Switch.with(text(Prefs.OFF, ""), id, on), what); }

    private void looks(Sheet s) {
        if ("parts".equals(inner)) {
            s.note(Lang.t("Matikan yang tidak berguna di mobilmu. Tidak ada yang dihapus, dan bisa dinyalakan lagi kapan saja."));
            for (int i = 0; i < Switch.PARTS.length; i++) {
                String id = Switch.PARTS[i];
                s.toggle(id, Lang.t(Switch.NAMES[i]), null, Switch.on(id), on -> switched(id, on, LOOK));
            }
            return;
        }
        if ("splash".equals(inner)) {
            String now = text(Prefs.SPLASH, "auto");
            s.buttons("play", new String[]{Lang.t("Putar sekarang"), Lang.t("Gambar sendiri")}, true, i -> {
                if (i == 0) host.replaySplash();
                else host.choose(Take.SPLASH);
            });
            Brand auto = Brand.of(getContext(), "auto");
            choose(s, "s-auto", Lang.t("Sesuai profil mobil"), auto == null ? "Anima" : auto.name, now.equals("auto"), () -> put(Prefs.SPLASH, "auto", 0));
            choose(s, "s-anima", "Anima", null, now.equals("anima"), () -> put(Prefs.SPLASH, "anima", 0));
            if (Brand.picture(getContext()).exists()) choose(s, "s-own", Lang.t("Gambar sendiri"), null, now.equals("own"), () -> put(Prefs.SPLASH, "own", 0));
            choose(s, "s-off", Lang.t("Tanpa animasi pembuka"), null, now.equals("off"), () -> put(Prefs.SPLASH, "off", 0));
            s.heading(Lang.t("Merek mobil"));
            int columns = s.columns(128);
            float each = s.tileWide(columns);
            List<Brand> all = Brand.all(getContext());
            for (int i = 0; i < all.size(); i++) {
                Brand b = all.get(i);
                float x = s.tile(i, columns), y = s.y + i / columns * (118 + Sheet.GAP);
                if (!s.seen(y, 118)) continue;
                boolean on = now.equals(b.id);
                s.box(x, y, x + each, y + 118, Sheet.ROUND, on ? Theme.alpha(theme.blue, .25f) : s.on("b" + b.id) ? theme.line : Sheet.card(theme.night));
                s.fill.setColor(theme.ink);
                b.draw(s.c, x + each / 2, y + 47, 52, s.fill);
                s.type(15.5f, Theme.regular, on ? theme.ink : theme.second, android.graphics.Paint.Align.CENTER);
                s.c.drawText(s.fit(b.name, each - 14), x + each / 2, y + 98, s.text);
                s.hit("b" + b.id, x, y, x + each, y + 118, () -> put(Prefs.SPLASH, b.id, 0));
            }
            s.y += (all.size() + columns - 1) / columns * (118 + Sheet.GAP);
            s.gap(8);
            s.note(Lang.t("Logo merek adalah milik pemiliknya masing-masing. Anima tidak berafiliasi dengan merek mana pun."));
            return;
        }
        pick(s, Prefs.THEME, "Siang dan malam", "auto", new String[]{"auto", "day", "night", "lamps", "clock", "system"}, new String[]{"Otomatis", "Siang", "Malam", "Ikut lampu mobil", "Ikut jam", "Ikut Android"}, LOOK);
        String theme = text(Prefs.THEME, "auto");
        if (theme.equals("auto") || theme.equals("clock")) {
            hour(s, Prefs.DUSK, "Gelap mulai", Settle.DUSK, 15, 23);
            hour(s, Prefs.DAWN, "Terang mulai", Settle.DAWN, 3, 10);
        }
        int accent = Vehicle.color(text(Prefs.ACCENT, null), 0) & 0xffffff, at = 0;
        for (int i = 1; i < ACCENTS.length; i++) if (ACCENTS[i] == accent && text(Prefs.ACCENT, null) != null) at = i;
        s.swatches("accent", Lang.t("Warna aksen"), ACCENTS, at, this.theme.night ? 0x4c7dff : 0x3e6ae1, i -> put(Prefs.ACCENT, i == 0 ? null : String.format(Locale.ROOT, "#%06x", ACCENTS[i]), LOOK));
        pick(s, Prefs.DRIVER, "Posisi setir", "auto", new String[]{"auto", "left", "right"}, new String[]{"Otomatis", "Kiri", "Kanan"}, LAYOUT);
        int size = prefs.getInt(Prefs.SIZE, 100);
        float shown = sizing > 0 ? sizing : size;
        s.slider(Prefs.SIZE, Lang.t("Ukuran tampilan"), Math.round(shown) + "%", (shown - 70) / 80, (p, let) -> {
            sizing = Math.round((70 + p * 80) / 5) * 5;
            if (!let) return;
            put(Prefs.SIZE, Math.round(sizing), LAYOUT); // not while the finger is on it, or it would run away from under it
            sizing = 0;
        });
        pick(s, Prefs.ORIENTATION, "Arah layar", "auto", new String[]{"auto", "landscape", "reverse", "portrait"}, new String[]{"Otomatis", "Mendatar", "Mendatar terbalik", "Tegak"}, LAYOUT);
        s.row("splash", Icons.PLAY, Lang.t("Layar pembuka"), splash(), () -> into("splash", Lang.t("Layar pembuka")));
        s.row("parts", Icons.CARDS, Lang.t("Bagian layar yang tampil"), null, () -> into("parts", Lang.t("Bagian layar")));
        s.row("cards", Icons.CARDS, Lang.t("Kartu"), String.valueOf(Deck.cards.size()), () -> show(CARDS));
    }

    private float sizing;

    private String splash() {
        String now = text(Prefs.SPLASH, "auto");
        if (now.equals("off")) return Lang.t("Mati");
        if (now.equals("own")) return Lang.t("Gambar sendiri");
        Brand b = Brand.of(getContext(), now);
        return b == null ? "Anima" : b.name;
    }

    private void hour(Sheet s, String key, String name, int other, int from, int to) {
        int now = prefs.getInt(key, other);
        s.slider(key, Lang.t(name), now + ":00", (now - from) / (float) (to - from), (p, let) -> put(key, Math.round(Mat.lerp(from, to, p)), let ? LOOK : 0));
    }

    // ---- cards

    private void cards(Sheet s) {
        CarState state = host.state();
        if ("add".equals(inner)) {
            List<String> live = new ArrayList<>(), rest = new ArrayList<>();
            for (Reading r : Reading.all()) if (!Deck.cards.contains(Deck.OF + r.id)) (r.known(state) ? live : rest).add(Deck.OF + r.id);
            boolean any = false;
            for (String k : Deck.KINDS) if (!Deck.cards.contains(k)) {
                if (!any) s.heading(Lang.t("Kartu bawaan"));
                any = true;
                offer(s, k, Deck.alive(k, state) ? null : Lang.t("Belum ada data dari mobil"));
            }
            s.heading(Lang.t("Terbaca di mobil ini sekarang"));
            if (live.isEmpty()) s.note(Lang.t("Belum ada sensor lain yang terbaca. Hidupkan mesin, atau hubungkan sumber lain di halaman Sensor."));
            for (String k : live) offer(s, k, Reading.of(k.substring(2)).text(state));
            s.heading(Lang.t("Sensor lain"));
            for (String k : rest) offer(s, k, null);
            return;
        }
        s.note(Lang.t("Kartu pertama paling lebar. Kartu yang disematkan tampil di samping mobil dan di layar penuh."));
        for (int i = 0; i < Deck.cards.size(); i++) {
            int n = i;
            String card = Deck.cards.get(i);
            float y = s.y;
            s.keep = SIGNS;
            s.row("c" + card, Deck.icon(card), Deck.name(card), null, null, null, theme.ink);
            s.keep = 0;
            float mid = (y + s.y) / 2, x = s.right - 22;
            sign(s, "x" + card, Icons.CLOSE, x, mid, Deck.cards.size() > 1, () -> deck(n, -1));
            sign(s, "d" + card, Icons.DOWN, x - STEP, mid, i < Deck.cards.size() - 1, () -> deck(n, n + 1));
            sign(s, "u" + card, Icons.UP, x - 2 * STEP, mid, i > 0, () -> deck(n, n - 1));
        }
        s.gap(8);
        s.buttons("more", new String[]{Lang.t("Tambah kartu"), Lang.t("Kembalikan bawaan")}, true, i -> {
            if (i == 0) into("add", Lang.t("Tambah kartu"));
            else put(Prefs.CARDS, null, LOOK);
        });
    }

    /** From one of the signs at the end of a row to the next, and how much room they take. */
    private static final float STEP = 52, SIGNS = 22 + 2 * STEP + 24;

    private void sign(Sheet s, String id, int icon, float x, float mid, boolean on, Runnable tap) {
        if (s.on(id)) s.box(x - 26, mid - 26, x + 26, mid + 26, 26, theme.line);
        s.icons.draw(s.c, icon, x, mid, 25, on ? theme.second : Theme.alpha(theme.faint, .35f));
        if (on) s.hit(id, x - STEP / 2, mid - 32, x + STEP / 2, mid + 32, tap);
    }

    /** to: its new place, or -1: it goes. */
    private void deck(int from, int to) {
        List<String> all = new ArrayList<>(Deck.cards);
        String card = all.remove(from);
        if (to >= 0) all.add(to, card);
        put(Prefs.CARDS, Deck.write(all), LOOK);
    }

    private void offer(Sheet s, String card, String says) {
        float y = s.y;
        s.keep = 40;
        s.row("a" + card, Deck.icon(card), Deck.name(card), null, says, null, theme.ink);
        s.keep = 0;
        float mid = (y + s.y) / 2;
        s.icons.draw(s.c, Icons.PLUS, s.right - 14, mid, 26, theme.blue);
        s.hit("a" + card, s.left, y, s.right, s.y, () -> {
            if (Deck.cards.size() >= Deck.MOST) {
                say(Lang.f("Paling banyak %s kartu.", Deck.MOST));
                return;
            }
            List<String> all = new ArrayList<>(Deck.cards);
            all.add(card);
            put(Prefs.CARDS, Deck.write(all), LOOK);
        });
    }

    // ---- status bar and dock

    private void bars(Sheet s) {
        if ("climate".equals(inner)) {
            if (Control.any()) s.toggle(Prefs.CONTROLS, Lang.t("Tombol AC boleh mengirim perintah"), Lang.t("Profil mobil ini tahu cara meminta head unit mengubah AC. Dikirim hanya saat tombolnya kamu tekan. CAN bus tidak pernah ditulisi langsung."), Prefs.on(getContext(), Prefs.CONTROLS, false), on -> put(Prefs.CONTROLS, on, 0));
            s.heading(Lang.t("Aplikasi AC bawaan head unit"));
            choose(s, "none", Lang.t("Tidak ada"), Lang.t("Hanya menampilkan suhu"), text(Prefs.CLIMATE, "").isEmpty(), () -> put(Prefs.CLIMATE, "", 0));
            for (AppsView.App a : host.apps()) if (!a.own()) choose(s, a.key(), a.name, null, text(Prefs.CLIMATE, "").equals(a.key()), () -> put(Prefs.CLIMATE, a.key(), 0));
            return;
        }
        if ("add".equals(inner)) {
            for (String k : Act.DOCK) if (!Dock.items.contains(k)) dockOffer(s, k, Act.name(k), Act.icon(k, null));
            s.heading(Lang.t("Aplikasi"));
            for (AppsView.App a : host.apps()) if (!a.own() && !Dock.items.contains(Dock.APP + a.key())) dockOffer(s, Dock.APP + a.key(), a.name, Icons.APPS);
            return;
        }
        pick(s, Prefs.STATUS, "Status bar", "anima", new String[]{"anima", "android"}, new String[]{"Milik Anima", "Milik Android"}, LAYOUT);
        s.note(Lang.t("Status bar Android tampil transparan. Jam dan sinyal ikut Android; baris tipis Anima di bawahnya memuat aplikasi, bensin, lampu, dan gigi, dan hilang bila dock dinyalakan."));
        s.toggle(Prefs.KEYS, Lang.t("Tombol navigasi Android"), null, prefs.getBoolean(Prefs.KEYS, false), on -> put(Prefs.KEYS, on, LAYOUT));
        s.toggle(Prefs.DOCK, Lang.t("Dock di bawah layar"), Lang.t("Bar berisi pintasan, seperti di Tesla: mobil, peta, musik, volume, AC, dan aplikasi pilihanmu."), prefs.getBoolean(Prefs.DOCK, false), on -> put(Prefs.DOCK, on, LAYOUT));
        if (!prefs.getBoolean(Prefs.DOCK, false)) return;
        s.heading(Lang.t("Isi dock"));
        for (int i = 0; i < Dock.items.size(); i++) {
            int n = i;
            String item = Dock.items.get(i), name = Act.name(item);
            if (item.startsWith(Dock.APP)) {
                name = item;
                for (AppsView.App a : host.apps()) if (item.equals(Dock.APP + a.key())) name = a.name;
            }
            float y = s.y;
            s.keep = SIGNS;
            s.row("k" + item, item.startsWith(Dock.APP) ? Icons.APPS : Act.icon(item, null), name, null, null, null, theme.ink);
            s.keep = 0;
            float mid = (y + s.y) / 2, x = s.right - 22;
            sign(s, "kx" + item, Icons.CLOSE, x, mid, true, () -> dock(n, -1));
            sign(s, "kd" + item, Icons.DOWN, x - STEP, mid, i < Dock.items.size() - 1, () -> dock(n, n + 1));
            sign(s, "ku" + item, Icons.UP, x - 2 * STEP, mid, i > 0, () -> dock(n, n - 1));
        }
        s.gap(8);
        s.buttons("dockmore", new String[]{Lang.t("Tambah ke dock"), Lang.t("Kembalikan bawaan")}, true, i -> {
            if (i == 0) into("add", Lang.t("Tambah ke dock"));
            else put(Prefs.DOCK_ITEMS, null, LAYOUT);
        });
        s.row("climate", Icons.HEAT, Lang.t("Aplikasi AC"), app(text(Prefs.CLIMATE, "")), () -> into("climate", Lang.t("Aplikasi AC")));
    }

    String app(String key) {
        for (AppsView.App a : host.apps()) if (a.key().equals(key)) return a.name;
        return Lang.t("Tidak ada");
    }

    private void dock(int from, int to) {
        List<String> all = new ArrayList<>(Dock.items);
        String item = all.remove(from);
        if (to >= 0) all.add(to, item);
        put(Prefs.DOCK_ITEMS, Deck.write(all), LAYOUT);
    }

    private void dockOffer(Sheet s, String item, String name, int icon) {
        float y = s.y;
        s.keep = 40;
        s.row("ko" + item, icon, name, null, null, null, theme.ink);
        s.keep = 0;
        s.icons.draw(s.c, Icons.PLUS, s.right - 14, (y + s.y) / 2, 26, theme.blue);
        s.hit("ko" + item, s.left, y, s.right, s.y, () -> {
            List<String> all = new ArrayList<>(Dock.items);
            if (all.size() >= Dock.MOST) return;
            all.add(item);
            put(Prefs.DOCK_ITEMS, Deck.write(all), LAYOUT);
        });
    }

    // ---- performance

    private void power(Sheet s) {
        pick(s, Prefs.QUALITY, "Kualitas grafis", "auto", new String[]{"auto", "saver", "low", "medium", "high"}, new String[]{"Otomatis", "Hemat", "Rendah", "Sedang", "Tinggi"}, QUALITY);
        String chip = Tuner.chip(getContext());
        float ms = Tuner.took(getContext());
        String[] names = {"Hemat", "Rendah", "Sedang", "Tinggi"};
        s.value(Lang.t("Dipakai sekarang"), Lang.t(names[Math.max(0, Math.min(3, Quality.now.level))]), theme.ink);
        s.value(Lang.t("Chip grafis"), chip == null ? "–" : chip, theme.ink);
        s.value(Lang.t("Satu gambar 3D penuh"), Float.isNaN(ms) ? Lang.t("Belum diukur") : String.format(Lang.locale(), "%.1f ms", ms), theme.ink);
        s.value(Lang.t("Memori dan inti CPU"), Tuner.megabytes(getContext()) + " MB · " + Runtime.getRuntime().availableProcessors() + " · " + Build.SUPPORTED_ABIS[0], theme.ink);
        s.gap(10);
        s.note(Lang.t("Otomatis mengukur chip grafis sekali, lalu turun sendiri bila gambar tersendat atau head unit panas."));
        s.heading(Lang.t("Atur satu per satu"));
        pick(s, Prefs.Q_SCALE, "Resolusi gambar 3D", "auto", new String[]{"auto", "50", "75", "100"}, new String[]{"Otomatis", "50%", "75%", "100%"}, QUALITY);
        pick(s, Prefs.Q_FPS, "Gambar per detik saat jalan", "auto", new String[]{"auto", "20", "30", "60"}, new String[]{"Otomatis", "20", "30", "60"}, QUALITY);
        pick(s, Prefs.Q_EDGES, "Tepi halus (antialias)", "auto", new String[]{"auto", "0", "2", "4"}, new String[]{"Otomatis", "Mati", "2×", "4×"}, ALL);
        pick(s, Prefs.Q_ROAD, "Jalan 3D dari data peta", "auto", new String[]{"auto", "0", "1"}, new String[]{"Otomatis", "Mati", "Nyala"}, QUALITY);
        pick(s, Prefs.Q_BESIDE, "Pohon, gedung, dan lampu jalan", "auto", new String[]{"auto", "0", "1", "2"}, new String[]{"Otomatis", "Mati", "Sebagian", "Semua"}, QUALITY);
        pick(s, Prefs.Q_MIRROR, "Pantulan mobil di lantai", "auto", new String[]{"auto", "0", "1"}, new String[]{"Otomatis", "Mati", "Nyala"}, QUALITY);
        pick(s, Prefs.Q_HILLS, "Bukit titik-titik", "auto", new String[]{"auto", "2", "1"}, new String[]{"Otomatis", "Jarang", "Penuh"}, QUALITY);
        if (Build.VERSION.SDK_INT >= 33) pick(s, Prefs.Q_GLASS, "Kaca buram pada kartu", "auto", new String[]{"auto", "0", "1", "2"}, new String[]{"Otomatis", "Mati", "Sederhana", "Progresif"}, QUALITY);
        else pick(s, Prefs.Q_GLASS, "Kaca buram pada kartu", "auto", new String[]{"auto", "0", "1"}, new String[]{"Otomatis", "Mati", "Nyala"}, QUALITY);
        s.buttons("again", new String[]{Lang.t("Ukur ulang")}, false, i -> {
            Tuner.forget(getContext());
            host.apply(ALL);
        });
    }

    // ---- the map

    private void map(Sheet s) {
        Navigator nav = host.navigator();
        if ("home".equals(inner) || "work".equals(inner)) {
            Shortcut k = "home".equals(inner) ? Shortcut.HOME : Shortcut.WORK;
            NavState.Place p = nav.own(k);
            if (p == null) s.note(Lang.t("Belum diatur."));
            else {
                s.value(Lang.t("Nama"), p.name, theme.ink);
                if (!p.detail.isEmpty()) s.note(p.detail);
            }
            Location at = host.place();
            s.gap(6);
            if (at != null) s.row("here", Icons.LOCATE, Lang.t("Pakai posisi mobil sekarang"), null, () -> {
                nav.own(k, Places.place(Lang.t(k.label), "", at.getLatitude(), at.getLongitude()));
                say(Lang.t("Tersimpan."));
            });
            s.row("find", Icons.SEARCH, Lang.t("Cari alamat"), null, () -> {
                close();
                nav.set(k);
            });
            if (p != null) s.row("bin", Icons.BIN, Lang.t("Hapus alamat ini"), null, null, () -> nav.own(k, null), theme.red);
            boolean shown = Shortcut.shown().contains(k);
            s.toggle("show", Lang.t("Tampilkan di pintasan"), null, shown, on -> shortcut(k, on));
            return;
        }
        for (Shortcut k : new Shortcut[]{Shortcut.HOME, Shortcut.WORK}) {
            NavState.Place p = nav.own(k);
            s.row(k.name(), k.icon, Lang.t(k.label), p == null ? Lang.t("Belum diatur") : p.detail.isEmpty() ? p.name : p.name + ", " + p.detail, () -> into(k == Shortcut.HOME ? "home" : "work", Lang.t(k.label)));
        }
        MapPane map = host.map();
        s.toggle("north", Lang.t("Utara selalu di atas"), null, map.north(), on -> map.toggleNorth());
        s.toggle("flat", Lang.t("Peta datar (2D)"), null, map.flat(), on -> map.toggleFlat());
        s.toggle("toll", Lang.t("Hindari jalan tol"), null, nav.state.noToll, nav::noToll);
        s.toggle("voice", Lang.t("Suara petunjuk arah"), null, !nav.state.muted, on -> nav.muted(!on));
        pick(s, Prefs.VOICE, "Jenis suara", "auto", new String[]{"auto", "recorded", "speech"}, new String[]{"Otomatis", "Rekaman (Indonesia)", "Mesin suara Android"}, 0);
        s.heading(Lang.t("Pintasan di bawah pencarian"));
        for (Shortcut k : Shortcut.values()) s.toggle("s" + k.name(), Lang.t(k.label()), null, Shortcut.shown().contains(k), on -> shortcut(k, on));
        s.gap(10);
        pick(s, Prefs.WORSHIP, "Tempat ibadah", "auto", new String[]{"auto", "muslim", "christian", "hindu", "buddhist", "jewish", "any"}, new String[]{"Otomatis", "Masjid", "Gereja", "Pura", "Vihara", "Sinagoge", "Semua"}, LOOK);
        s.row("country", Icons.GLOBE, Lang.t("Data jalan dan rambu"), null, () -> show(COUNTRY));
    }

    private void shortcut(Shortcut k, boolean on) {
        List<Shortcut> all = new ArrayList<>(Shortcut.shown());
        if (on && all.size() >= Shortcut.MOST) {
            say(Lang.f("Paling banyak %s pintasan.", Shortcut.MOST));
            return;
        }
        all.remove(k);
        if (on) all.add(Math.min(all.size(), k.own() ? k.ordinal() : all.size()), k);
        StringBuilder s = new StringBuilder();
        for (Shortcut o : all) s.append(s.length() > 0 ? "," : "").append(o.name());
        put(Prefs.SHORTCUTS, s.toString(), LOOK);
    }

    // ---- units

    private void units(Sheet s) {
        pick(s, Prefs.LANGUAGE, "Bahasa", "auto", new String[]{"auto", "id", "en"}, new String[]{"Otomatis", "Indonesia", "English"}, LOOK);
        pick(s, Prefs.SPEED, "Kecepatan dan jarak", "auto", new String[]{"auto", "kmh", "mph"}, new String[]{"Otomatis", "km/jam", "mph"}, LOOK);
        pick(s, Prefs.HEAT, "Suhu", "auto", new String[]{"auto", "c", "f"}, new String[]{"Otomatis", "Celsius", "Fahrenheit"}, LOOK);
        pick(s, Prefs.PRESSURE, "Tekanan ban", "psi", new String[]{"psi", "bar", "kpa"}, new String[]{"psi", "bar", "kPa"}, LOOK);
        pick(s, Prefs.VOLUME, "Isi tangki", "auto", new String[]{"auto", "l", "us", "uk"}, new String[]{"Otomatis", "Liter", "Galon AS", "Galon Inggris"}, LOOK);
        pick(s, Prefs.CLOCK, "Jam", "auto", new String[]{"auto", "24", "12"}, new String[]{"Otomatis", "24 jam", "12 jam"}, LOOK);
    }

    // ---- apps

    private void apps(Sheet s) {
        Context c = getContext();
        if ("player".equals(inner)) {
            s.note(Lang.t("Pemutar ini ditawarkan paling depan di kartu musik dan panel musik."));
            choose(s, "none", Lang.t("Otomatis"), null, text(Prefs.PLAYER, "").isEmpty(), () -> put(Prefs.PLAYER, "", 0));
            if (players == null) players = Media.players(c);
            for (String[] p : players) choose(s, "pl" + p[0], p[1], null, text(Prefs.PLAYER, "").equals(p[0]), () -> put(Prefs.PLAYER, p[0], 0));
            return;
        }
        players = null;
        pick(s, Prefs.BESIDE, "Buka aplikasi", "auto", new String[]{"auto", "on", "off"}, new String[]{"Otomatis", "Di dalam Anima", "Layar penuh"}, 0);
        if (HeadUnit.besideHarms(c)) s.note(Lang.t("Di head unit ini layar tambahan membuat bar bawaan mobil macet, jadi Otomatis berarti layar penuh."));
        boolean inside = Helper.wanted(c);
        if (inside) {
            int how = Helper.state;
            s.value(Lang.t("Pembantu tampilan aplikasi"), Lang.t(how == Helper.READY ? "Siap" : how == Helper.UNKNOWN ? "Belum dicoba" : "Belum tersambung") + (how == Helper.READY ? "  ·  " + Helper.way : ""), how == Helper.READY ? theme.green : theme.ink);
            if (how != Helper.READY) {
                s.note(Lang.t(!Helper.possible() ? "Butuh Android 8 atau lebih baru. Aplikasi dibuka satu layar penuh."
                        : how == Helper.WANTS_SHIZUKU ? "Jalankan Shizuku, lalu ketuk Sambungkan dan izinkan Anima."
                        : "Android hanya mengizinkan ini lewat ADB, root, atau aplikasi Shizuku. Nyalakan Opsi pengembang dan Debugging USB atau ADB jaringan di head unit, ketuk Sambungkan, lalu izinkan sekali. Sampai tersambung, aplikasi dibuka satu layar penuh."));
                if (Helper.possible()) s.buttons("helper", new String[]{Lang.t(joining ? "Menyambungkan…" : "Sambungkan"), Lang.t("Opsi pengembang")}, true, i -> {
                    if (i == 1) host.start(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                    else join();
                });
            }
            int[] most = {0, 2, 3, 4, 5, 6};
            pick(s, Prefs.PANES, "Panel berdampingan paling banyak", 0, most, new String[]{"Otomatis", "2", "3", "4", "5", "6"}, LAYOUT);
            s.note(Lang.f("Layar ini muat %d panel, atau %d bersama mobil. Lebih dari itu aplikasi terlalu sempit untuk dipakai.", Panes.most, Panes.beside));
            pick(s, Prefs.APP_DOTS, "Ukuran isi aplikasi", 0, new int[]{0, 120, 160, 200, 240}, new String[]{"Otomatis", "Kecil", "Sedang", "Besar", "Paling besar"}, 0);
            toggle(s, Prefs.APPS_NIGHT, "Aplikasi lain ikut mode malam", null, true, 0);
        }
        String player = text(Prefs.PLAYER, "");
        s.row("player", Icons.NOTE, Lang.t("Pemutar musik utama"), player.isEmpty() ? Lang.t("Otomatis") : Media.name(c, player), () -> into("player", Lang.t("Pemutar musik utama")));
        boolean home = Safety.isHome(c);
        s.row("home", Icons.HOUSE, Lang.t("Jadikan layar utama"), Lang.t(home ? "Sudah" : "Belum"), () -> {
            c.getPackageManager().setComponentEnabledSetting(Safety.alias(c), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
            host.start(new Intent(Settings.ACTION_HOME_SETTINGS));
        });
        s.row("notes", Icons.NOTE, Lang.t("Izin baca musik yang diputar"), Lang.t(Ears.allowed(c) ? "Diizinkan" : "Belum"), () -> host.start(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));
        s.row("overlay", Icons.FULL, Lang.t("Izin tampil di atas aplikasi lain"), Lang.t(Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c) ? "Diizinkan" : "Belum"), () -> host.start(new Intent("android.settings.action.MANAGE_OVERLAY_PERMISSION", Uri.fromParts("package", c.getPackageName(), null))));
        s.row("system", Icons.GEAR, Lang.t("Setelan Android"), null, () -> host.start(new Intent(Settings.ACTION_SETTINGS)));
    }

    /** While they are offered: package and name of each. */
    private List<String[]> players;
    private boolean joining;
    private void join() {
        if (joining) return;
        joining = true;
        Context c = getContext();
        new Thread(() -> {
            boolean done = Helper.get(c, true) != null;
            post(() -> {
                joining = false;
                say(done ? Lang.t("Tersambung. Aplikasi sekarang bisa dibuka di dalam Anima.") : Lang.f("Belum bisa: %s", Helper.why));
                body.invalidate();
            });
        }, "join").start();
    }

    // ---- about

    private boolean sure;
    private String licences;

    private void about(Sheet s) {
        Context c = getContext();
        if ("update".equals(inner)) {
            updates.draw(s);
            return;
        }
        if ("licences".equals(inner)) {
            if (licences == null) try (java.io.InputStream in = c.getAssets().open("licences.txt")) {
                licences = Garage.text(in);
            } catch (java.io.IOException e) {
                licences = "Apache License 2.0";
            }
            s.pages(licences);
            return;
        }
        s.value(Lang.t("Sumber"), "github.com/nazrielnr/anima", theme.ink); // not BuildConfig.REPO, which is a fork's own
        s.value(Lang.t("Versi"), BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")", theme.ink);
        s.value(Lang.t("Head unit"), HeadUnit.name(c), theme.ink);
        s.value(Lang.t("Perangkat"), HeadUnit.about(), theme.ink);
        s.value(Lang.t("Layar"), Math.round(getWidth() * Theme.scale) + "×" + Math.round(getHeight() * Theme.scale), theme.ink);
        s.gap(12);
        updates.row(s);
        s.note(Lang.t("Anima adalah perangkat lunak bebas berlisensi Apache 2.0. Anima membaca sinyal mobil dan tidak pernah menulis ke CAN bus. Hanya tombol AC yang bisa meminta sesuatu ke head unit, dan itu mati sampai kamu izinkan."));
        s.row("licences", Icons.INFO, Lang.t("Lisensi dan sumber data"), null, () -> into("licences", Lang.t("Lisensi")));
        s.row("reset", Icons.BIN, Lang.t(sure ? "Ketuk lagi untuk menghapus semua setelan" : "Kembalikan semua setelan"), null, null, () -> {
            if (sure) {
                prefs.edit().clear().commit();
                host.apply(ALL);
            }
            sure = !sure;
        }, theme.red);
    }
}
