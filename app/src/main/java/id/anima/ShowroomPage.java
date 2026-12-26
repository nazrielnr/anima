package id.anima;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Paint;
import android.net.Uri;
import android.text.InputType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Choosing one's car, and handing one's own in. In the settings under "Mobil". The cars that the community has mapped and those in the list of the head
 * unit's own app stand together: make, model, and then which of them it is.
 */
final class ShowroomPage {
    private final SettingsView panel;
    private final Context context;
    private List<Showroom.Car> all;
    /** The cars in the head unit's own list; they are read on their own thread, the list is long. */
    private List<Showroom.Car> units = new ArrayList<>();
    private boolean reading;
    /** All of them by make and by model; null: to be put together again. */
    private TreeMap<String, TreeMap<String, List<Showroom.Car>>> index;
    /** What the search last found, and for which words. */
    private List<Showroom.Car> found = new ArrayList<>();
    private String foundFor;
    /** So many of them are shown; more help nobody. */
    private static final int MOST = 60;
    private String words = "", trouble;
    private boolean asking;
    /** The car that is being fetched, and how far it is, or -1. */
    private String fetching;
    private volatile float part = -1;
    private volatile boolean stop;
    // What is said about one's own car.
    private String make = "", model = "", years = "", by = "";

    ShowroomPage(SettingsView p) {
        panel = p;
        context = p.getContext();
    }

    private void load() {
        if (all != null) return;
        all = Showroom.kept(context);
        renew();
        reading = true;
        new Thread(() -> {
            List<Showroom.Car> got = Showroom.units(context);
            panel.post(() -> {
                units = got;
                reading = false;
                renewed();
            });
        }, "units").start();
    }

    private void renewed() {
        index = null;
        foundFor = null;
        panel.body.invalidate();
    }

    /** What models are told apart by: names differ in spaces and capitals from list to list. */
    private static String model(Showroom.Car c) { return c.model.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }

    private TreeMap<String, TreeMap<String, List<Showroom.Car>>> index() {
        if (index != null) return index;
        // by the name that is read, and what belongs to no make at the end
        index = new TreeMap<>((a, b) -> a.equals(b) ? 0 : a.equals("lainnya") ? 1 : b.equals("lainnya") ? -1 : (Showroom.brand(a) + ' ' + a).compareToIgnoreCase(Showroom.brand(b) + ' ' + b));
        for (List<Showroom.Car> list : Arrays.asList(all, units)) for (Showroom.Car c : list) {
            TreeMap<String, List<Showroom.Car>> models = index.get(c.make);
            if (models == null) index.put(c.make, models = new TreeMap<>());
            List<Showroom.Car> cars = models.get(model(c));
            if (cars == null) models.put(model(c), cars = new ArrayList<>());
            cars.add(c);
        }
        return index;
    }

    private void renew() {
        if (asking) return;
        asking = true;
        trouble = null;
        new Thread(() -> {
            List<Showroom.Car> now = null;
            String why = null;
            try {
                now = Showroom.fresh(context);
            } catch (IOException e) {
                why = e.getMessage();
            }
            List<Showroom.Car> got = now;
            String says = why;
            panel.post(() -> {
                asking = false;
                if (got != null) all = got;
                trouble = got == null ? says : null;
                renewed();
            });
        }, "showroom").start();
    }

    /** what: "" for the makes, "make/ID" for its types, "type/ID/MODEL" for the versions of one, "none" or "share". */
    void draw(Sheet s, String what) {
        load();
        if (fetching != null) {
            s.bar(Math.max(0, part), s.t.blue);
            s.buttons("stop", new String[]{Lang.t("Batalkan")}, false, i -> stop = true);
        }
        if (what.startsWith("make/")) types(s, what.substring(5));
        else if (what.startsWith("type/")) {
            String[] w = what.split("/", 3);
            versions(s, w[1], w[2]);
        } else if (what.equals("none")) none(s);
        else if (what.equals("share")) share(s);
        else makes(s);
    }

    /** Where one is on the way to one's car. */
    private void steps(Sheet s, int at) {
        String[] all = {Lang.t("Merek"), Lang.t("Tipe"), Lang.t("Versi")};
        s.note((at + 1) + " / " + all.length + "  ·  " + all[at]);
    }

    private void makes(Sheet s) {
        s.buttons("find", new String[]{words.isEmpty() ? Lang.t("Cari") : words}, false, i -> panel.ask(Lang.t("Merek, model, atau tahun"), words, InputType.TYPE_CLASS_TEXT, t -> {
            words = t;
            panel.top();
        }));
        if (!words.isEmpty()) {
            search(s);
            s.gap(8);
            s.buttons("clear", new String[]{Lang.t("Hapus pencarian")}, false, i -> words = "");
        } else {
            List<Garage.Entry> own = own();
            if (!own.isEmpty()) {
                s.heading(Lang.t("Custom"));
                for (Garage.Entry e : own) mine(s, e);
                s.gap(6);
            }
            steps(s, 0);
            // first the makes that the community has cars of, which are those that are driven here
            List<String> known = new ArrayList<>(), rest = new ArrayList<>();
            for (String id : index().keySet()) (ours(id) ? known : rest).add(id);
            tiles(s, known);
            if (!rest.isEmpty()) {
                s.heading(Lang.t("Merek lain"));
                tiles(s, rest);
            }
            s.gap(6);
        }
        s.row("none", Icons.CAR, Lang.t("Mobilku tidak ada"), null, () -> panel.into("catalog/none", Lang.t("Mobilku tidak ada")));
        if (!words.isEmpty()) return;
        s.note(asking ? Lang.t("Memeriksa daftar terbaru…") : trouble != null ? Lang.f("Daftar tersimpan; yang terbaru belum bisa diambil (%s).", trouble) : Lang.f("%d mobil. Daftar terbaru.", all.size()));
        if (reading) s.note(Lang.t("Membaca daftar mobil head unit…"));
        else if (!units.isEmpty()) s.note(Lang.f("Ditambah %d pilihan dari daftar mobil head unit, belum dicoba di mobil.", units.size()));
    }

    /** The cars of one's own: what was mapped with an AI or brought in as a file. */
    private List<Garage.Entry> own() {
        Set<String> catalog = new HashSet<>();
        for (Showroom.Car c : all) catalog.add(c.id);
        return Garage.cars(context, panel.garage(), catalog);
    }

    private void mine(Sheet s, Garage.Entry e) {
        boolean used = panel.text(Prefs.PROFILE, Garage.AUTO).equals(e.id) && Garage.custom(context);
        s.row("my" + e.id, -1, e.name, Lang.f("%d sensor", e.signals), used ? Lang.t("Dipakai") : null, () -> {
            Garage.use(context, e.id);
            panel.host.apply(SettingsView.MODEL | SettingsView.SOURCES | SettingsView.LOOK);
            panel.show(SettingsView.SENSORS);
        }, s.t.ink);
    }

    private boolean ours(String make) {
        for (Showroom.Car c : all) if (c.make.equals(make)) return true;
        return false;
    }

    private void tiles(Sheet s, List<String> makes) {
        int columns = s.columns(146), i = 0;
        float each = s.tileWide(columns);
        for (String id : makes) {
            float x = s.tile(i, columns), y = s.y + i++ / columns * (128 + Sheet.GAP);
            if (!s.seen(y, 128)) continue;
            s.box(x, y, x + each, y + 128, Sheet.ROUND, s.on("mk" + id) ? s.t.line : Sheet.card(s.t.night));
            Brand b = Showroom.sign(id);
            s.fill.setColor(s.t.ink);
            if (b != null) b.draw(s.c, x + each / 2, y + 46, 50, s.fill);
            s.type(17, Theme.medium, s.t.ink, Paint.Align.CENTER);
            s.c.drawText(s.fit(Showroom.brand(id), each - 16), x + each / 2, y + 95, s.text);
            s.type(14.5f, Theme.regular, s.t.second, Paint.Align.CENTER);
            s.c.drawText(Lang.f("%d tipe", index().get(id).size()), x + each / 2, y + 114, s.text);
            s.hit("mk" + id, x, y, x + each, y + 128, () -> panel.into("catalog/make/" + id, Showroom.brand(id)));
        }
        s.y += (makes.size() + columns - 1) / columns * (128 + Sheet.GAP);
    }

    private void search(Sheet s) {
        if (!words.equals(foundFor)) {
            foundFor = words;
            found = new ArrayList<>();
            for (List<Showroom.Car> list : Arrays.asList(all, units)) for (Showroom.Car c : list) if (c.fits(words)) found.add(c);
        }
        boolean custom = false;
        for (Garage.Entry e : own()) if (e.name.toLowerCase(Locale.ROOT).contains(words.trim().toLowerCase(Locale.ROOT))) {
            mine(s, e);
            custom = true;
        }
        for (Showroom.Car c : found.subList(0, Math.min(MOST, found.size()))) row(s, c, Showroom.brand(c.make) + " " + c.model + " " + c.years() + (c.variant.isEmpty() ? "" : "  ·  " + c.variant));
        if (found.isEmpty() && !custom) s.note(reading ? Lang.t("Membaca daftar mobil head unit…") : Lang.t("Belum ada mobil itu."));
        else if (found.size() > MOST) s.note(Lang.f("Masih ada %d lagi. Tambahkan tahun, tipe, atau merek kotak CAN.", found.size() - MOST));
    }

    private void types(Sheet s, String make) {
        steps(s, 1);
        TreeMap<String, List<Showroom.Car>> models = index().get(make);
        if (models == null) return;
        for (Map.Entry<String, List<Showroom.Car>> m : models.entrySet()) {
            boolean mapped = false;
            int theirs = 0;
            for (Showroom.Car c : m.getValue()) {
                mapped |= !c.signals.isEmpty();
                if (c.list != null) theirs++;
            }
            String name = m.getValue().get(0).model, key = m.getKey();
            s.row("t" + key, -1, name, mapped ? Lang.t("Ada sensor") : theirs > 0 ? Lang.f("%d pilihan", theirs) : Lang.t("Belum dipetakan"),
                    () -> panel.into("catalog/type/" + make + "/" + key, Showroom.brand(make) + " " + name));
        }
    }

    /** All there is of one model: first what the community has, then what the head unit's list has. */
    private void versions(Sheet s, String make, String model) {
        steps(s, 2);
        TreeMap<String, List<Showroom.Car>> models = index().get(make);
        List<Showroom.Car> cars = models == null ? null : models.get(model);
        if (cars == null) return;
        List<Showroom.Car> theirs = new ArrayList<>();
        for (Showroom.Car c : cars) if (c.list == null) row(s, c, c.years().isEmpty() ? c.model : c.years());
        else theirs.add(c);
        if (theirs.isEmpty()) return;
        // those of which more is read first, then the newest
        Collections.sort(theirs, (a, b) -> !a.list.unit.equals(b.list.unit) ? b.list.unit.compareTo(a.list.unit) : (a.told <= a.list.common) != (b.told <= b.list.common) ? a.told <= a.list.common ? 1 : -1
                : a.from != b.from ? b.from - a.from : !a.canbox.equals(b.canbox) ? a.canbox.compareToIgnoreCase(b.canbox) : a.variant.compareToIgnoreCase(b.variant));
        String list = "";
        for (Showroom.Car c : theirs) {
            if (!c.list.unit.equals(list)) {
                list = c.list.unit;
                s.heading(Lang.f("Dari daftar head unit %s", list.toUpperCase(Locale.ROOT)));
                s.note(Lang.t("Pilih yang sama dengan pilihan di aplikasi CAN head unitmu. Belum dicoba di mobil."));
            }
            row(s, c, (c.years().isEmpty() ? Lang.t("Semua tahun") : c.years()) + (c.variant.isEmpty() ? "" : "  ·  " + c.variant));
        }
    }

    private static String status(int s) { return Lang.t(s == Showroom.PROVEN ? "Terbukti" : s == Showroom.WORKS ? "Dipakai pembuatnya" : "Belum dipetakan"); }

    /** One car to take with a touch. */
    private void row(Sheet s, Showroom.Car c, String name) {
        String now = panel.text(Prefs.CAR, "");
        boolean used = now.startsWith(c.id + "@"), older = used && !now.endsWith("@" + c.profileSum);
        boolean mapped = !c.signals.isEmpty(), here = Showroom.reads(c, HeadUnit.family(context));
        String about = c.list != null ? c.canbox + "  ·  " + Lang.f(c.told <= c.list.common ? "%d sensor umum" : "%d sensor", c.told)
                : older ? Lang.t("Ada pembaruan. Ketuk untuk memasang.")
                : !mapped ? Lang.t("Sensor belum dipetakan. Hanya bentuk dan tangki.")
                : !here ? Lang.f("Sensornya dipetakan di %s, tidak berlaku di head unit ini.", c.unit.split(",")[0])
                : Lang.f("%s sensor dipetakan", c.signals.size()) + (c.unit.isEmpty() ? "" : "  ·  " + c.unit) + (c.by.isEmpty() ? "" : "  ·  " + c.by);
        s.row("c" + c.id, -1, name, about, used ? Lang.t("Dipakai") : mapped && here ? status(c.status) : null, () -> take(c), s.t.ink);
    }

    /** Nothing in the list fits: the launcher's usual shape, and the sensors as the unit is read. */
    private void none(Sheet s) {
        s.row("usual", Icons.CAR, Lang.t("Pakai bentuk umum"), Lang.t("Sensor tetap dibaca seperti biasa"), null, () -> {
            SharedPreferences p = panel.prefs;
            SharedPreferences.Editor e = p.edit().remove(Prefs.CAR_SPEC).remove(Prefs.CAR).remove(Prefs.MODEL).remove(Prefs.MODEL_TURN);
            if (Showroom.cameWithACar(p)) e.remove(Prefs.PROFILE);
            e.commit();
            panel.host.apply(SettingsView.MODEL | SettingsView.SOURCES | SettingsView.LOOK);
            panel.show(SettingsView.CAR);
        }, s.t.ink);
        map(s);
        s.row("share", Icons.PEOPLE, Lang.t("Bagikan mobilku"), null, () -> panel.into("catalog/share", Lang.t("Bagikan mobilku")));
    }

    private void take(Showroom.Car c) {
        if (fetching != null) return;
        fetching = c.id;
        part = 0;
        stop = false;
        new Thread(() -> {
            String says;
            boolean done = false;
            try {
                String but = Showroom.take(context, c, (n, sum) -> {
                    float now = sum <= 0 ? 0 : n / (float) sum;
                    if (now - part > .01f) {
                        part = now;
                        panel.body.postInvalidate();
                    }
                    return !stop;
                });
                says = but != null ? but : Lang.f("%s dipakai.", Showroom.brand(c.make) + " " + c.model);
                done = true;
            } catch (Fetch.Stopped e) {
                says = null;
            } catch (IOException e) {
                says = Lang.f("Gagal: %s", e.getMessage());
            }
            String said = says;
            boolean ok = done;
            panel.post(() -> {
                fetching = null;
                panel.taken();
                if (ok) {
                    panel.host.apply(SettingsView.MODEL | SettingsView.SOURCES | SettingsView.LOOK);
                    panel.show(SettingsView.SENSORS); // the next thing to look at: what this car says
                }
                if (said != null) panel.say(said);
                panel.body.invalidate();
            });
        }, "car").start();
    }

    // ---- one's own

    private void share(Sheet s) {
        s.note(Lang.t("Sudah memetakan sensor mobilmu? Bagikan supaya pemilik mobil yang sama tinggal memakainya. Yang dikirim hanya profil dan model 3D, tanpa lokasi, nomor rangka, atau rekaman."));
        s.row("smake", Icons.CAR, Lang.t("Merek"), make.isEmpty() ? Lang.t("Pilih") : Showroom.brand(make), () -> panel.ask(Lang.t("Merek, misalnya Toyota"), Showroom.brand(make), InputType.TYPE_CLASS_TEXT, t -> make = t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "")));
        s.row("smodel", Icons.CUBE, Lang.t("Model"), model.isEmpty() ? Lang.t("Isi") : model, () -> panel.ask(Lang.t("Model dan tipe"), model, InputType.TYPE_CLASS_TEXT, t -> model = t));
        s.row("syears", Icons.INFO, Lang.t("Tahun"), years.isEmpty() ? Lang.t("Isi") : years, () -> panel.ask(Lang.t("Tahun, misalnya 2019-2021"), years, InputType.TYPE_CLASS_TEXT, t -> years = t));
        s.row("sby", Icons.PEOPLE, Lang.t("Nama pembuat (boleh kosong)"), by, () -> panel.ask(Lang.t("Nama atau akun GitHub"), by, InputType.TYPE_CLASS_TEXT, t -> by = t));
        boolean ready = !make.isEmpty() && !model.isEmpty() && years.matches("\\d{4}(\\D+\\d{4})?");
        s.gap(8);
        s.buttons("pack", new String[]{Lang.t("Buat berkas"), Lang.t("Buka halaman kirim")}, ready, i -> {
            if (i == 1) {
                panel.host.start(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + BuildConfig.REPO + "/issues/new?template=car.yml")));
                return;
            }
            if (!ready) {
                panel.say(Lang.t("Isi merek, model, dan tahun dahulu."));
                return;
            }
            try {
                panel.say(Lang.f("Tersimpan di %s. Lampirkan berkas itu di halaman kirim, dari head unit atau dari ponsel dan komputer.", Showroom.pack(context, make, model, years, by).getPath()));
            } catch (IOException e) {
                panel.say(Lang.f("Gagal: %s", e.getMessage()));
            }
        });
        s.note(Lang.t("Profil yang kamu bagikan menjadi milik umum (CC0). Bagikan model 3D hanya bila kamu berhak membagikannya."));
    }

    /** Nobody has mapped this car yet: how the user can. */
    private void map(Sheet s) {
        s.row("map", Icons.CHIP, Lang.t("Petakan dengan AI lewat ADB"), Lang.t("Dari komputer, asisten AI yang mengerjakan"), null, () -> panel.show("sensors/adb"), s.t.ink);
    }
}
