package id.anima;

import android.content.Context;
import android.graphics.Paint;
import android.location.Location;
import android.text.InputType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The settings' page about the country: which one it is, and what of it lies on the disk, so that the way is found and the signs are right without a network. */
final class CountryPage {
    private static final int NEAR = 0, WHOLE = 1;
    /** Kilometres around the car for a part of the map. */
    private static final int[] AROUND = {10, 25, 50, 100};

    private final SettingsView panel;
    private final Context context;
    private String words = "", tried;
    private final boolean[] kinds = {true, true, true};
    private int roads = WHOLE, around = 1;
    /** What was measured, and for what: files are not asked with each picture. */
    private String sizedFor;
    private long sizedAt;
    private final long[][] sizes = new long[Atlas.KINDS][];
    private MapStore maps;
    private boolean renewed;

    CountryPage(SettingsView p) {
        panel = p;
        context = p.getContext();
    }

    /** what: null, "list", or two letters. */
    void draw(Sheet s, String what) {
        if (!renewed) {
            renewed = true;
            new Thread(() -> {
                try {
                    Atlas.renew(context);
                } catch (IOException ignored) { } // the list that came along is good enough
                panel.body.postInvalidate();
            }, "countries").start();
        }
        if ("list".equals(what)) list(s);
        else if (what != null && what.length() == 2) country(s, Atlas.of(context, what));
        else home(s);
    }

    private void home(Sheet s) {
        Country now = Country.now;
        s.note(Lang.t("Negara menentukan sisi jalan, rambu 3D, dan pencarian tempat. Peta dan gedung 3D tersedia untuk seluruh dunia; unduh data negara agar navigasi dan rambu tetap jalan tanpa internet."));
        s.row("which", Icons.GLOBE, Lang.t("Negara"), now.title() + (panel.text(Prefs.COUNTRY, "auto").equals("auto") ? "  ·  " + Lang.t("otomatis") : ""), () -> panel.into("list", Lang.t("Pilih negara")));
        s.value(Lang.t("Lalu lintas"), Lang.t(now.left ? "Di sisi kiri" : "Di sisi kanan"), s.t.ink);
        Country k = Atlas.of(context, now.id);
        if (k != null) data(s, k);
        maps(s);
        s.heading(Lang.t("Dari berkas"));
        s.note(Lang.t("Paket negara juga bisa dipasang dari USB: berkas seperti my-signs.zip atau my-tolls.zip."));
        s.buttons("file", new String[]{Lang.t("Pilih berkas")}, false, i -> panel.host.choose(Take.COUNTRY));
        s.note(Lang.t("Data jalan dan rambu © kontributor OpenStreetMap (ODbL). Berkas jalan dari proyek BRouter, peta dari OpenFreeMap."));
    }

    private void list(Sheet s) {
        s.buttons("find", new String[]{words.isEmpty() ? Lang.t("Cari negara") : words}, false, i -> panel.ask(Lang.t("Nama negara"), words, InputType.TYPE_CLASS_TEXT, t -> {
            words = t;
            panel.top();
        }));
        String now = panel.text(Prefs.COUNTRY, "auto");
        if (words.isEmpty()) panel.choose(s, "k-auto", Lang.t("Otomatis"), Lang.t("Dari jaringan seluler atau wilayah head unit"), now.equals("auto"), () -> choose("auto"));
        List<Country> all = new ArrayList<>(Atlas.all(context));
        java.text.Collator order = java.text.Collator.getInstance(Lang.locale());
        all.sort((a, b) -> order.compare(a.title(), b.title()));
        String w = words.toLowerCase(Locale.ROOT);
        all.removeIf(k -> !(k.name + " " + k.en + " " + k.own + " " + k.id).toLowerCase(Locale.ROOT).contains(w));
        group(s, all, true, now);
        group(s, all, false, now);
    }

    /** Those of the list for which everything is there, or the others. */
    private void group(Sheet s, List<Country> all, boolean full, String now) {
        boolean first = true;
        for (Country k : all) {
            if (k.full() != full) continue;
            if (first) {
                s.heading(Lang.t(full ? "Didukung penuh" : "Data belum lengkap"));
                if (!full) s.note(Lang.t("Peta tetap bisa dipakai. Petunjuk arah, gerbang tol, atau patok kilometernya belum tersedia."));
                first = false;
            }
            if (!s.seen(s.y, 80)) { // two hundred of them: only what is seen is made
                s.y += Sheet.ROW + 16;
                continue;
            }
            panel.choose(s, "k-" + k.id, k.title(), Lang.f("Jalan %s", Atlas.bytes(roads(k))) + (k.signs > 0 ? "  ·  " + Lang.f("rambu %s", Atlas.bytes(k.signs)) : ""), now.equals(k.id), () -> choose(k.id));
        }
    }

    private static long roads(Country k) {
        long n = 0;
        synchronized (Country.SIZES) {
            for (String r : k.roads) n += Country.SIZES.getOrDefault(r, 0L);
        }
        return n;
    }

    private void choose(String id) {
        panel.put(Prefs.COUNTRY, id, SettingsView.LOOK);
        sizedFor = null;
        panel.back();
    }

    private void country(Sheet s, Country k) {
        if (k != null) data(s, k);
    }

    /** The files of roads that lie near the car. */
    private List<String> near(Country k) {
        Location at = panel.host.place();
        List<String> out = new ArrayList<>();
        if (at == null) return out;
        for (int y = -1; y < 2; y += 2) for (int x = -1; x < 2; x += 2) {
            String f = Router.file(at.getLatitude() + y * 1.2, at.getLongitude() + x * 1.2).replace(Atlas.END, "");
            if (!out.contains(f) && Country.SIZES.containsKey(f)) out.add(f);
        }
        return out;
    }

    private void measure(Country k) {
        String key = k.id + roads;
        long now = System.currentTimeMillis();
        if (key.equals(sizedFor) && now - sizedAt < 1500) return;
        sizedFor = key;
        sizedAt = now;
        for (int i = 0; i < Atlas.KINDS; i++) sizes[i] = Atlas.sizes(context, k, i, i == Atlas.ROADS && roads == NEAR ? near(k) : null);
    }

    private void data(Sheet s, Country k) {
        measure(k);
        s.heading(Lang.f("Data %s", k.title()));
        Atlas.Job j = Atlas.job;
        boolean busy = j != null && !j.over;
        String[] name = {"Jalan untuk navigasi", "Petunjuk arah dan pintu keluar", "Gerbang tol dan patok kilometer"},
                about = {"Mencari rute tanpa internet, serta bentuk jalan 3D: lajur, jembatan layang, terowongan, dan simpang. Juga rambu peringatan di tepi jalan.", "Tulisan pada rambu 3D, nomor pintu keluar, dan panah lajur.", "Nama gerbang, patok kilometer, dan pintu keluar berikutnya."};
        for (int i = 0; i < Atlas.KINDS; i++) {
            int kind = i;
            long all = sizes[i][0], has = sizes[i][1];
            String much = all == 0 ? Lang.t("belum ada") : has >= all ? Lang.f("Terpasang, %s", Atlas.bytes(all)) : has > 0 ? Lang.f("%s dari %s terpasang", Atlas.bytes(has), Atlas.bytes(all)) : Atlas.bytes(all);
            s.toggle("kind" + i, Lang.t(name[i]) + "  ·  " + much, Lang.t(about[i]), i == Atlas.SIGNS ? SignExample.SIGNS : i == Atlas.TOLLS ? SignExample.TOLLS : SignExample.WARNS, kinds[i] && all > 0, on -> kinds[kind] = on);
        }
        if (panel.host.place() != null && k.roads.size() > 1) s.choice("roads", Lang.t("Jalan seluas"), new String[]{Lang.t("Sekitar sini"), Lang.t("Seluruh negara")}, roads, i -> {
            roads = i;
            sizedFor = null;
        });
        long want = 0, there = 0;
        for (int i = 0; i < Atlas.KINDS; i++) if (kinds[i]) {
            want += sizes[i][0] - sizes[i][1];
            there += sizes[i][1];
        }
        if (busy) {
            s.gap(6);
            s.value(Lang.f("Mengunduh %s", j.country.title()), Atlas.bytes(j.done) + " / " + Atlas.bytes(j.all), s.t.ink);
            s.bar(j.all == 0 ? 0 : j.done / (float) j.all, s.t.blue);
            s.buttons("stop", new String[]{Lang.t("Jeda")}, false, i -> j.stop = true);
            panel.body.postInvalidateDelayed(400);
        } else {
            if (j != null && j.trouble != null && j.country.id.equals(k.id)) s.note(j.trouble);
            s.value(Lang.t("Ruang tersisa"), Atlas.bytes(Atlas.free(context)), s.t.second);
            boolean some = want > 0;
            s.buttons("load", new String[]{some ? Lang.f("Unduh %s", Atlas.bytes(want)) : Lang.t("Perbarui"), Lang.t("Hapus")}, some, i -> {
                sizedFor = null;
                if (i == 1) remove(k);
                else Atlas.fetch(context, k, kinds, roads == NEAR ? near(k) : null, !some, () -> {
                    sizedFor = null;
                    Country.changes++; // the road is set up anew with it
                    panel.body.invalidate();
                    panel.host.apply(SettingsView.LOOK);
                });
            });
            if ("remove".equals(tried) && there > 0) s.note(Lang.t("Ketuk Hapus sekali lagi untuk menghapus bagian yang dicentang dari head unit."));
        }
    }

    private void remove(Country k) {
        if (!"remove".equals(tried)) {
            tried = "remove";
            return;
        }
        tried = null;
        boolean kept = false;
        for (int i = 0; i < Atlas.KINDS; i++) if (kinds[i]) kept |= Atlas.remove(context, k, i);
        Country.changes++;
        panel.say(Lang.t(kept ? "Terhapus. Jalan yang juga dipakai negara tetangga tetap ada." : "Terhapus."));
    }

    // ---- the map itself

    private void maps(Sheet s) {
        if (maps == null) maps = new MapStore(context, () -> panel.body.invalidate());
        s.heading(Lang.t("Peta dan gedung 3D tanpa internet"));
        for (MapStore.Area a : maps.areas) {
            boolean whole = !a.running && a.wanted > 0 && a.tiles >= a.wanted;
            s.row("area" + a.region.getId(), Icons.MAPS, a.name, whole ? Atlas.bytes(a.bytes) : a.wanted > 0 ? a.tiles * 100 / Math.max(1, a.wanted) + "%  ·  " + Atlas.bytes(a.bytes) : "…", () -> {
                if (("area" + a.region.getId()).equals(tried)) {
                    tried = null;
                    maps.remove(a);
                } else tried = "area" + a.region.getId();
            });
            if (("area" + a.region.getId()).equals(tried)) s.note(Lang.t("Ketuk sekali lagi untuk menghapusnya."));
            if (!a.running && !whole) s.buttons("go" + a.region.getId(), new String[]{Lang.t("Lanjutkan")}, false, i -> maps.run(a, true));
        }
        Location at = panel.host.place();
        if (at == null) {
            s.note(Lang.t("Menunggu GPS untuk mengetahui daerahnya."));
            return;
        }
        String[] far = new String[AROUND.length];
        for (int i = 0; i < far.length; i++) far[i] = Units.range(AROUND[i]);
        s.choice("around", Lang.t("Daerah di sekitar sini, sejauh"), far, around, i -> around = i);
        long n = MapStore.tiles(at.getLatitude(), AROUND[around]);
        if (n > MapStore.MOST) s.note(Lang.t("Terlalu luas untuk sekali unduh."));
        else s.buttons("map", new String[]{Lang.f("Unduh peta, kira-kira %s", Atlas.bytes(MapStore.bytes(at.getLatitude(), AROUND[around])))}, false, i -> panel.ask(Lang.t("Beri nama daerah ini"), Country.now.title(), InputType.TYPE_CLASS_TEXT, t -> maps.add(t.isEmpty() ? Country.now.title() : t, at.getLatitude(), at.getLongitude(), AROUND[around])));
        if (maps.trouble != null) s.note(Lang.f("Gagal: %s", maps.trouble));
    }
}
