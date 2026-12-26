package id.anima;

import android.content.Context;
import android.content.Intent;
import android.graphics.Paint;
import android.net.Uri;
import android.text.InputType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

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

    /** what: "", "make/ID", "car/ID" or "share". */
    void draw(Sheet s, String what) {
        load();
        if (what.startsWith("make/")) {
            String id = what.substring(5);
            for (Showroom.Car c : all) if (c.make.equals(id)) row(s, c);
        } else if (what.startsWith("car/")) {
            for (Showroom.Car c : all) if (c.id.equals(what.substring(4))) car(s, c);
        } else if (what.equals("share")) share(s);
        else makes(s);
    }

    private void makes(Sheet s) {
        s.note(Lang.t("Pilih mobilmu, dan bentuk 3D serta pemetaan sensornya langsung dipakai. Daftar ini dibuat bersama oleh para pemakai Anima."));
        s.buttons("find", new String[]{words.isEmpty() ? Lang.t("Cari, misalnya Avanza 2020") : words, Lang.t("Bagikan mobilku")}, false, i -> {
            if (i == 1) panel.into("catalog/share", Lang.t("Bagikan mobilku"));
            else panel.ask(Lang.t("Merek, model, atau tahun"), words, InputType.TYPE_CLASS_TEXT, t -> {
                words = t;
                panel.top();
            });
        });
        if (!words.isEmpty()) {
            int n = 0;
            for (Showroom.Car c : all) if (c.fits(words)) {
                row(s, c);
                n++;
            }
            if (n == 0) s.note(Lang.t("Belum ada mobil itu. Pilih mobil yang mirip atau petakan sensornya sendiri di halaman Sensor, lalu bagikan."));
            if (n == 0) map(s);
            s.gap(8);
            s.buttons("clear", new String[]{Lang.t("Hapus pencarian")}, false, i -> words = "");
            return;
        }
        TreeMap<String, Integer> makes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Showroom.Car c : all) makes.put(c.make, 1 + (makes.containsKey(c.make) ? makes.get(c.make) : 0));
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
            s.c.drawText(Lang.f("%d mobil", makes.get(id)), x + each / 2, y + 114, s.text);
            s.hit("mk" + id, x, y, x + each, y + 128, () -> panel.into("catalog/make/" + id, Showroom.brand(id)));
        }
        s.y += (ids.size() + columns - 1) / columns * (128 + Sheet.GAP);
        s.gap(6);
        s.note(asking ? Lang.t("Memeriksa daftar terbaru…") : trouble != null ? Lang.f("Daftar tersimpan; yang terbaru belum bisa diambil (%s).", trouble) : Lang.f("%d mobil. Daftar terbaru.", all.size()));
    }

    private static String status(int s) { return Lang.t(s == Showroom.PROVEN ? "Terbukti" : s == Showroom.WORKS ? "Dipakai pembuatnya" : "Data dasar"); }

    private void row(Sheet s, Showroom.Car c) {
        String about = c.years() + (c.unit.isEmpty() ? "" : "  ·  " + c.unit);
        s.row("c" + c.id, -1, Showroom.brand(c.make) + " " + c.model, about, status(c.status), () -> panel.into("catalog/car/" + c.id, Showroom.brand(c.make) + " " + c.model), s.t.ink);
    }

    private void car(Sheet s, Showroom.Car c) {
        boolean used = panel.text(Prefs.CAR, "").startsWith(c.id + "@"), older = used && !panel.text(Prefs.CAR, "").endsWith("@" + c.profileSum);
        s.note(Lang.t(c.status == Showroom.PROVEN ? "Angka sensornya sudah dibandingkan dengan panel instrumen mobilnya."
                : c.status == Showroom.WORKS ? "Pemetaannya dipakai sehari-hari oleh pembuatnya."
                : "Baru data dasar mobilnya: bentuk, tangki, dan transmisi. Sensornya dibaca lewat OBD-II, atau petakan sendiri di halaman Sensor."));
        if (!c.years().isEmpty()) s.value(Lang.t("Tahun"), c.years(), s.t.ink);
        if (!c.unit.isEmpty()) s.value(Lang.t("Head unit"), c.unit, s.t.ink);
        s.value(Lang.t("Tenaga"), Lang.t(c.energy.equals("electric") ? "Listrik" : c.energy.equals("hybrid") ? "Hibrida" : "Bahan bakar"), s.t.ink);
        if (!c.gearbox.isEmpty()) s.value(Lang.t("Transmisi"), Lang.t(c.gearbox.equals("manual") ? "Manual" : "Otomatis"), s.t.ink);
        s.value(Lang.t("Model 3D"), c.model3d.isEmpty() ? Cars.name(c.body) : Lang.f("Khusus mobil ini, %s MB", Units.number(c.size / 1048576f, 1)), s.t.ink);
        s.value(Lang.t("Dibuat oleh"), c.by.isEmpty() ? "–" : c.by, s.t.ink);
        if (!c.updated.isEmpty()) s.value(Lang.t("Diperbarui"), c.updated, s.t.ink);
        s.gap(10);
        if (c.id.equals(fetching)) {
            s.bar(Math.max(0, part), s.t.blue);
            s.buttons("stop", new String[]{Lang.t("Batalkan")}, false, i -> stop = true);
        } else s.buttons("use", new String[]{Lang.t(older ? "Pasang pembaruan" : used ? "Pasang ulang" : "Pakai mobil ini")}, !used || older, i -> take(c));
        if (used && !older) s.note(Lang.t("Mobil ini sedang dipakai."));
        s.heading(Lang.t("Sensor yang dipetakan"));
        if (c.signals.isEmpty()) s.note(Lang.t("Belum ada. Yang umum, seperti kecepatan, putaran mesin, dan suhu, bisa dibaca lewat adaptor OBD-II."));
        if (c.signals.isEmpty()) map(s);
        for (int i = 0; i < c.signals.size(); i += 2) {
            s.type(18, Theme.regular, s.t.ink, Paint.Align.LEFT);
            float half = (s.right - s.left) / 2;
            for (int k = 0; k < 2 && i + k < c.signals.size(); k++) s.c.drawText(s.fit(SensorPage.name(c.signals.get(i + k)), half - 16), s.left + k * half, s.y + 25, s.text);
            s.y += 34;
        }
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
                if (said != null) panel.say(said);
                if (ok) panel.host.apply(SettingsView.MODEL | SettingsView.SOURCES | SettingsView.LOOK);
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
