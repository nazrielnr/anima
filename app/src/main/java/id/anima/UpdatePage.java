package id.anima;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.IOException;
import java.util.Locale;

/** A newer version of Anima in the settings under "Tentang": whether there is one, what has changed, and getting it. */
final class UpdatePage {
    private final SettingsView panel;
    private final Context context;

    UpdatePage(SettingsView p) {
        panel = p;
        context = p.getContext();
    }

    private void look() { Updater.look(() -> panel.post(() -> panel.body.invalidate())); }

    /** One row on the page "Tentang". Looks by itself the first time. */
    void row(Sheet s) {
        if (!Updater.looked && !Updater.looking && Updater.trouble == null) look();
        Update u = Updater.found;
        if (Updater.looking) s.row("update", Icons.DOWNLOAD, Lang.t("Memeriksa pembaruan…"), null, null, null, s.t.second);
        else if (u != null) s.row("update", Icons.DOWNLOAD, Lang.f("Anima %s tersedia", u.version), Lang.t("Lihat yang berubah dan pasang"), null, () -> panel.into("update", Lang.t("Pembaruan")), s.t.ink);
        else if (Updater.trouble != null) s.row("update", Icons.DOWNLOAD, Lang.t("Belum bisa memeriksa pembaruan"), Updater.trouble, null, this::look, s.t.ink);
        else s.row("update", Icons.DOWNLOAD, Lang.t("Sudah versi terbaru"), Lang.t("Ketuk untuk memeriksa lagi"), null, this::look, s.t.ink);
    }

    /** What has changed, and the button that gets it. */
    void draw(Sheet s) {
        Update u = Updater.found;
        if (u == null) {
            s.note(Lang.t("Sudah versi terbaru"));
            return;
        }
        s.value(Lang.t("Terpasang"), BuildConfig.VERSION_NAME, s.t.ink);
        s.value(Lang.t("Terbaru"), u.version + (u.size > 0 ? String.format(Locale.ROOT, "  ·  %.0f MB", u.size / 1e6) : ""), s.t.ink);
        if (Updater.part >= 0) {
            s.bar(Updater.part, s.t.blue);
            s.buttons("stop", new String[]{Lang.t("Batalkan")}, false, i -> Updater.stop = true);
        } else s.buttons("install", new String[]{Lang.t("Unduh dan pasang")}, true, i -> install(u));
        s.heading(Lang.t("Yang berubah"));
        s.pages(u.notes.isEmpty() ? Lang.t("Tidak ada catatan perubahan.") : u.notes);
    }

    private void install(Update u) {
        if (Updater.part >= 0) return;
        // from Android 8 on the user says for each app whether it may install others, itself too
        if (Build.VERSION.SDK_INT >= 26 && !context.getPackageManager().canRequestPackageInstalls()) {
            panel.say(Lang.t("Izinkan Anima memasang aplikasi, lalu ketuk Unduh dan pasang sekali lagi."));
            panel.host.start(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.getPackageName())));
            return;
        }
        Updater.part = 0;
        Updater.stop = false;
        new Thread(() -> {
            String says = null;
            try {
                Updater.install(context.getApplicationContext(), u, (n, all) -> {
                    float now = all <= 0 ? 0 : n / (float) all;
                    if (now - Updater.part > .01f) {
                        Updater.part = now;
                        panel.body.postInvalidate();
                    }
                    return !Updater.stop;
                });
            } catch (Fetch.Stopped e) {
                // the user said so
            } catch (IOException e) {
                says = Lang.f("Gagal: %s", e.getMessage());
            }
            Updater.part = -1;
            String said = says;
            panel.post(() -> {
                if (said != null) panel.say(said);
                panel.body.invalidate();
            });
        }, "install").start();
    }
}
