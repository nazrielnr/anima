package id.anima;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Paint;
import android.net.Uri;
import android.text.InputType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;

/** Choosing one's car from those that the community has mapped, and handing one's own in. In the settings under "Mobil". */
final class ShowroomPage {
    private final SettingsView panel;
    private final Context context;
    private List<Showroom.Car> all;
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
                panel.body.invalidate();
            });
        }, "showroom").start();
    }

    /** what: "" for the makes, "make/ID" for its types, "type/ID/NAME" for the years, "none" or "share". */
    void draw(Sheet s, String what) {
        load();
        if (fetching != null) {
            s.bar(Math.max(0, part), s.t.blue);
            s.buttons("stop", new String[]{Lang.t("Batalkan")}, false, i -> stop = true);
        }
        if (what.startsWith("make/")) types(s, what.substring(5));
        else if (what.startsWith("type/")) {
            String[] w = what.split("/", 3);
            steps(s, 2);
            for (Showroom.Car c : all) if (c.make.equals(w[1]) && c.model.equals(w[2])) row(s, c, c.years().isEmpty() ? c.model : c.years());
        } else if (what.equals("none")) none(s);
        else if (what.equals("share")) share(s);
        else makes(s);
    }

    /** Where one is on the way to one's car. */
    private void steps(Sheet s, int at) {
        String[] all = {Lang.t("Merek"), Lang.t("Tipe"), Lang.t("Tahun")};
        s.note((at + 1) + " / " + all.length + "  ·  " + all[at]);
    }

    private void makes(Sheet s) {
        s.buttons("find", new String[]{words.isEmpty() ? Lang.t("Cari, misalnya Avanza 2020") : words}, false, i -> panel.ask(Lang.t("Merek, model, atau tahun"), words, InputType.TYPE_CLASS_TEXT, t -> {
            words = t;
            panel.top();
        }));
        if (!words.isEmpty()) {
            int n = 0;
            for (Showroom.Car c : all) if (c.fits(words)) {
                row(s, c, Showroom.brand(c.make) + " " + c.model + " " + c.years());
                n++;
            }
            if (n == 0) s.note(Lang.t("Belum ada mobil itu."));
            s.gap(8);
            s.buttons("clear", new String[]{Lang.t("Hapus pencarian")}, false, i -> words = "");
        } else {
            steps(s, 0);
            TreeMap<String, TreeSet<String>> makes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Showroom.Car c : all) {
                if (!makes.containsKey(c.make)) makes.put(c.make, new TreeSet<>());
                makes.get(c.make).add(c.model);
            }
            List<String> ids = new ArrayList<>(makes.keySet());
            int columns = s.columns(146);
            float each = s.tileWide(columns);
            for (int i = 0; i < ids.size(); i++) {
                String id = ids.get(i);
                float x = s.tile(i, columns), y = s.y + i / columns * (128 + Sheet.GAP);
                if (!s.seen(y, 128)) continue;
                s.box(x, y, x + each, y + 128, Sheet.ROUND, s.on("mk" + id) ? s.t.line : Sheet.card(s.t.night));
                Brand b = Showroom.sign(id);
                s.fill.setColor(s.t.ink);
                if (b != null) b.draw(s.c, x + each / 2, y + 46, 50, s.fill);
                s.type(17, Theme.medium, s.t.ink, Paint.Align.CENTER);
                s.c.drawText(s.fit(Showroom.brand(id), each - 16), x + each / 2, y + 95, s.text);
                s.type(14.5f, Theme.regular, s.t.second, Paint.Align.CENTER);
                s.c.drawText(Lang.f("%d tipe", makes.get(id).size()), x + each / 2, y + 114, s.text);
                s.hit("mk" + id, x, y, x + each, y + 128, () -> panel.into("catalog/make/" + id, Showroom.brand(id)));
            }
            s.y += (ids.size() + columns - 1) / columns * (128 + Sheet.GAP);
            s.gap(6);
        }
        s.row("none", Icons.CAR, Lang.t("Mobilku tidak ada"), null, () -> panel.into("catalog/none", Lang.t("Mobilku tidak ada")));
        if (words.isEmpty()) s.note(asking ? Lang.t("Memeriksa daftar terbaru…") : trouble != null ? Lang.f("Daftar tersimpan; yang terbaru belum bisa diambil (%s).", trouble) : Lang.f("%d mobil. Daftar terbaru.", all.size()));
    }

    private void types(Sheet s, String make) {
        steps(s, 1);
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Showroom.Car c : all) if (c.make.equals(make)) names.add(c.model);
        for (String name : names) s.row("t" + name, -1, name, null, () -> panel.into("catalog/type/" + make + "/" + name, Showroom.brand(make) + " " + name));
    }

    private static String status(int s) { return Lang.t(s == Showroom.PROVEN ? "Terbukti" : s == Showroom.WORKS ? "Dipakai pembuatnya" : "Data dasar"); }

    /** One car to take with a touch. */
    private void row(Sheet s, Showroom.Car c, String name) {
        String now = panel.text(Prefs.CAR, "");
        boolean used = now.startsWith(c.id + "@"), older = used && !now.endsWith("@" + c.profileSum);
        String about = older ? Lang.t("Ada pembaruan. Ketuk untuk memasang.")
                : c.signals.isEmpty() ? Lang.t("Bentuk dan tangki saja. Sensor dibaca dari head unit.")
                : Lang.f("%s sensor dipetakan", c.signals.size()) + (c.unit.isEmpty() ? "" : "  ·  " + c.unit);
        if (!c.by.isEmpty() && !c.signals.isEmpty()) about += "  ·  " + c.by;
        s.row("c" + c.id, -1, name, about, used ? Lang.t("Dipakai") : status(c.status), () -> take(c), s.t.ink);
    }

    /** Nothing in the list fits: the launcher's usual shape, and the sensors as the unit is read. */
    private void none(Sheet s) {
        s.row("usual", Icons.CAR, Lang.t("Pakai bentuk umum"), Lang.t("Sensor tetap dibaca seperti biasa"), null, () -> {
            SharedPreferences p = panel.prefs;
            SharedPreferences.Editor e = p.edit().remove(Prefs.CAR_SPEC).remove(Prefs.CAR).remove(Prefs.MODEL).remove(Prefs.MODEL_TURN);
            if (p.getString(Prefs.CAR, "").startsWith(p.getString(Prefs.PROFILE, Garage.AUTO) + "@")) e.remove(Prefs.PROFILE);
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
        s.row("smake", Icons.CAR, Lang.t("Merek"), make.isEmpty() ? Lang.t("Pilih") : Showroom.brand(make), () -> panel.ask(Lang.t("Merek, misalnya Toyota"), Showroom.brand(make), InputType.TYPE_CLASS_TEXT, t -> make = t.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "")));
        s.row("smodel", Icons.CUBE, Lang.t("Model"), model.isEmpty() ? Lang.t("Isi") : model, () -> panel.ask(Lang.t("Model, misalnya Avanza 1.5 G"), model, InputType.TYPE_CLASS_TEXT, t -> model = t));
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
        s.row("map", Icons.CHIP, Lang.t("Petakan sensornya lewat ADB"), Lang.t("Dari komputer, sendiri atau bersama AI"), null, () -> panel.show("sensors/adb"), s.t.ink);
    }
}
