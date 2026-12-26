package id.anima;

import android.content.Intent;
import android.provider.Settings;
import android.text.TextUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/** The page of the settings on which the keys of the steering wheel get something to do: press one, then say what it is for. */
final class ButtonsPage {
    private final SettingsView panel;
    /** The key that has just been pressed, and whether it is about holding it. */
    private String heard;
    private boolean held;

    ButtonsPage(SettingsView panel) { this.panel = panel; }

    private Map<String, String> all() { return Buttons.read(panel.text(Prefs.BUTTONS, null)); }

    private void put(Map<String, String> all) { panel.put(Prefs.BUTTONS, Buttons.write(all), SettingsView.KEYS_TOO); }

    void closed() {
        panel.host.buttons().learn(null);
        heard = null;
    }

    private void listen() {
        heard = null;
        held = false;
        panel.host.buttons().learn(from -> {
            heard = from;
            panel.body.invalidate();
        });
    }

    void draw(Sheet s, String inner) {
        if ("learn".equals(inner)) {
            learn(s);
            return;
        }
        if (inner != null && inner.startsWith("do:")) {
            what(s, inner.substring(3));
            return;
        }
        s.note(Lang.t("Tekan tombol di setir, lalu pilih gunanya. Tombol yang tidak dipetakan tetap bekerja seperti biasa."));
        Map<String, String> all = all();
        for (Map.Entry<String, String> e : all.entrySet())
            s.row("b" + e.getKey(), Icons.WHEEL, Buttons.name(e.getKey()), act(e.getValue()), () -> panel.into("do:" + e.getKey(), Buttons.name(e.getKey())));
        s.gap(10);
        s.buttons("learn", new String[]{Lang.t("Tambah tombol")}, true, i -> {
            listen();
            panel.into("learn", Lang.t("Tambah tombol"));
        });
        s.heading(Lang.t("Di aplikasi lain"));
        boolean on = KeyService.on(panel.getContext());
        s.row("everywhere", Icons.APPS, Lang.t("Di semua aplikasi"), Lang.t("Lewat layanan aksesibilitas Android. Anima hanya membaca tombol, bukan isi layar."), Lang.t(on ? "Nyala" : "Mati"),
                () -> panel.host.start(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)), panel.theme.ink);
        s.note(Lang.t("Tombol yang tidak terbaca di sini biasanya hanya lewat di CAN bus. Petakan lewat ADB sebagai sinyal steering_key; caranya ada di docs/STEERING_KEYS.md."));
    }

    String act(String what) { return what.startsWith(Act.APP) ? panel.app(what.substring(Act.APP.length())) : Act.name(what); }

    private void learn(Sheet s) {
        if (heard == null) {
            s.gap(20);
            float x = (s.left + s.right) / 2, y = s.y + 60;
            s.icons.draw(s.c, Icons.WHEEL, x, y, 92, panel.theme.blue);
            s.y += 140;
            s.type(24, Theme.medium, panel.theme.ink, android.graphics.Paint.Align.CENTER);
            s.c.drawText(Lang.t("Tekan satu tombol di setir sekarang"), x, s.y + 10, s.text);
            s.y += 40;
            s.note(Lang.t("Belum terdengar apa-apa? Coba tombol lain. Bila tetap diam, head unit tidak meneruskannya ke aplikasi; pakai ADB."));
            return;
        }
        s.value(Lang.t("Tombol"), Buttons.name(heard), panel.theme.ink);
        s.toggle("held", Lang.t("Saat ditahan"), Lang.t("Satu tombol bisa punya dua guna: ditekan sebentar dan ditahan."), held, on -> held = on);
        s.heading(Lang.t("Gunanya"));
        choose(s, null, what -> {
            Map<String, String> all = all();
            all.put(held ? Buttons.held(heard) : heard, what);
            put(all);
            heard = null;
            panel.back();
        });
    }

    private void what(Sheet s, String from) {
        String now = all().get(from);
        s.buttons("drop", new String[]{Lang.t("Hapus pemetaan ini")}, false, i -> {
            Map<String, String> all = all();
            all.remove(from);
            put(all);
            panel.back();
        });
        choose(s, now, what -> {
            Map<String, String> all = all();
            all.put(from, what);
            put(all);
            panel.back();
        });
    }

    private interface Chosen { void is(String what); }

    private void choose(Sheet s, String now, Chosen done) {
        for (String k : Act.KEYS) s.row("a" + k, Act.icon(k, null), Act.name(k), k.equals(now) ? Lang.t("Dipakai") : null, () -> done.is(k));
        s.heading(Lang.t("Buka aplikasi"));
        for (AppsView.App a : panel.host.apps()) if (!a.own()) {
            String k = Act.APP + a.key();
            s.row("a" + k, Icons.APPS, a.name, k.equals(now) ? Lang.t("Dipakai") : null, () -> done.is(k));
        }
    }
}
