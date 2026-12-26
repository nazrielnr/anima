package id.anima;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/** The page of the settings about cameras: the dashcam, those at the car, the ones that come up with the direction indicators, and parking. */
final class CameraPage {
    private static final int[] SPEEDS = {0, 10, 20, 30, 35, 40, 50, 60, 80};
    private final SettingsView panel;

    CameraPage(SettingsView panel) { this.panel = panel; }

    void draw(Sheet s, String inner) {
        if (inner == null) all(s);
        else if (inner.equals("dash")) apps(s, Prefs.DASHCAM, true);
        else if (inner.equals("unit360")) apps(s, Prefs.PARK_APP, false);
        else if (inner.equals("turn")) turn(s);
        else if (inner.equals("park")) park(s);
        else for (int i = 0; i < Eyes.ID.length; i++) if (inner.equals(Eyes.ID[i])) eye(s, i);
    }

    private Context context() { return panel.getContext(); }

    private void all(Sheet s) {
        String dash = panel.text(Prefs.DASHCAM, "own");
        s.row("dash", Icons.CAMERA, "Dashcam", dash.equals("own") ? "Anima" : dash.equals("off") ? Lang.t("Mati") : panel.app(dash), () -> panel.into("dash", "Dashcam"));
        s.row("turn", Icons.CAR, Lang.t("Kamera saat sein"), Lang.t(!panel.prefs.getBoolean(Prefs.TURN, true) ? "Mati" : Eyes.now[EyeMath.LEFT] == null && Eyes.now[EyeMath.RIGHT] == null ? "Belum ada kamera" : "Nyala"), () -> panel.into("turn", Lang.t("Kamera saat sein")));
        String park = panel.text(Prefs.PARK, "own");
        s.row("park", Icons.VIEW_360, Lang.t("Parkir dan 360"), park.equals("own") ? "Anima" : Lang.t(park.equals("off") ? "Mati" : "Bawaan head unit"), () -> panel.into("park", Lang.t("Parkir dan 360")));
        s.heading(Lang.t("Kamera di mobil"));
        for (int i = 0; i < Eyes.ID.length; i++) {
            int n = i;
            Eyes.Eye e = Eyes.now[i];
            s.row(Eyes.ID[i], Icons.VIEW_360, Lang.t(Eyes.NAME[i]), e == null ? Lang.t("Tidak ada") : name(e.camera) + (e.part > 0 ? " · " + Lang.t(Eyes.PART_NAME[e.part]) : "") + (e.laid() ? " · 360" : ""), () -> panel.into(Eyes.ID[n], Lang.t(Eyes.NAME[n])));
        }
        s.gap(8);
        s.note(Lang.t("Kamera muncul di sini bila head unit membukanya untuk aplikasi (Camera2). Kamera mundur yang langsung masuk ke layar lewat kabel tetap ditampilkan head unit sendiri."));
    }

    private static String name(String camera) { return camera.equals(Eyes.PLAYED) ? Lang.t("Contoh") : Lang.f("Kamera %s", camera); }

    /** Which app does it; for the dashcam also the launcher's own or none. */
    private void apps(Sheet s, String key, boolean own) {
        String now = panel.text(key, own ? "own" : "");
        if (own) {
            panel.choose(s, "own", Lang.t("Dashcam Anima"), Lang.t("Untuk kamera USB yang dikenali head unit"), now.equals("own"), () -> choose(key, "own"));
            panel.choose(s, "off", Lang.t("Tidak pakai dashcam"), null, now.equals("off"), () -> choose(key, "off"));
            s.heading(Lang.t("Aplikasi lain"));
        }
        for (AppsView.App a : panel.host.apps()) if (!a.own()) panel.choose(s, a.key(), a.name, null, a.key().equals(now), () -> choose(key, a.key()));
    }

    private void choose(String key, String v) {
        panel.put(key, v, SettingsView.LOOK);
        panel.back();
    }

    // ---- one camera

    private void put(int eye, Eyes.Eye to) {
        Eyes.Eye[] all = Eyes.now.clone();
        all[eye] = to;
        panel.put(Prefs.EYES, Eyes.write(all), SettingsView.LOOK);
    }

    private void eye(Sheet s, int eye) {
        Eyes.Eye e = Eyes.now[eye];
        if (Prefs.on(context(), Prefs.DEMO, false)) s.note(Lang.t("Mode demo memakai gambar contoh. Matikan demo untuk memilih kamera asli."));
        if (Build.VERSION.SDK_INT >= 23 && context().checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            s.note(Lang.t("Anima perlu izin kamera untuk menampilkan kamera mobil."));
            s.buttons("ask", new String[]{Lang.t("Beri izin")}, true, i -> panel.host.allow(Manifest.permission.CAMERA));
        }
        List<String> ids = new ArrayList<>();
        ids.add("");
        try {
            for (String id : ((CameraManager) context().getSystemService(Context.CAMERA_SERVICE)).getCameraIdList()) ids.add(id);
        } catch (CameraAccessException | RuntimeException none) {
            Log.w(HomeActivity.TAG, "cameras: " + none);
        }
        if (e != null && !ids.contains(e.camera)) ids.add(e.camera);
        String[] names = new String[ids.size()];
        for (int i = 0; i < names.length; i++) names[i] = ids.get(i).isEmpty() ? Lang.t("Tidak ada") : name(ids.get(i));
        s.choice("cam", Lang.t("Sumber gambar"), names, ids.indexOf(e == null ? "" : e.camera), i -> put(eye, ids.get(i).isEmpty() ? null : e == null ? new Eyes.Eye(ids.get(i), 0, 0, false, Eyes.BEND, null) : e.camera(ids.get(i))));
        if (ids.size() == 1) s.note(Lang.t("Head unit ini tidak menawarkan kamera ke aplikasi."));
        if (e == null) return;
        String[] parts = new String[Eyes.PART.length];
        for (int i = 0; i < parts.length; i++) parts[i] = Lang.t(Eyes.PART_NAME[i]);
        s.choice("part", Lang.t("Bagian gambar"), parts, e.part, i -> put(eye, e.part(i)));
        s.note(Lang.t("Kotak 360 sering mengirim empat kamera dalam satu gambar. Pilih potongan yang jadi milik kamera ini."));
        s.toggle("mirror", Lang.t("Balik kiri dan kanan"), null, e.mirror, on -> put(eye, e.mirror(on)));
        s.choice("turn", Lang.t("Putar"), new String[]{"0°", "90°", "180°", "270°"}, e.turn / 90, i -> put(eye, e.turn(i * 90)));
        s.buttons("lay", new String[]{Lang.t("Lihat"), Lang.t(e.laid() ? "Kalibrasi ulang 360" : "Kalibrasi 360")}, false, i -> panel.host.parking(i == 0 ? -1 : eye));
        if (e.laid()) s.row("unlay", Icons.BIN, Lang.t("Lepas dari tampilan 360"), null, null, () -> put(eye, e.spots(null)), panel.theme.red);
    }

    // ---- with the direction indicators

    private void turn(Sheet s) {
        SharedPreferences p = panel.prefs;
        s.toggle("on", Lang.t("Tampilkan kamera saat sein"), Lang.t("Kamera kiri atau kanan muncul selama lampu sein menyala. Ketuk atau geser untuk menutup."), p.getBoolean(Prefs.TURN, true), on -> panel.put(Prefs.TURN, on, SettingsView.LOOK));
        if (Eyes.now[EyeMath.LEFT] == null && Eyes.now[EyeMath.RIGHT] == null) s.row("none", Icons.CAMERA, Lang.t("Pilih kamera kiri dan kanan dulu"), null, () -> panel.back());
        speed(s, Prefs.TURN_FROM, Lang.t("Muncul mulai kecepatan"), 0, false);
        speed(s, Prefs.TURN_TO, Lang.t("Sampai kecepatan"), 0, true);
        s.choice("size", Lang.t("Ukuran"), new String[]{Lang.t("Kecil"), Lang.t("Sedang"), Lang.t("Besar")}, p.getInt(Prefs.TURN_SIZE, 1), i -> panel.put(Prefs.TURN_SIZE, i, SettingsView.LOOK));
        panel.pick(s, Prefs.TURN_WHERE, "Letak", TurnCard.DRIVER, new String[]{TurnCard.DRIVER, "side", "left", "right"}, new String[]{"Di atas mobil, sisi pengemudi", "Sisi yang dituju", "Selalu kiri", "Selalu kanan"}, SettingsView.LOOK);
        s.toggle("mirror", Lang.t("Seperti kaca spion"), Lang.t("Gambar dibalik kiri dan kanan."), p.getBoolean(Prefs.TURN_MIRROR, false), on -> panel.put(Prefs.TURN_MIRROR, on, SettingsView.LOOK));
        int zoom = p.getInt("turn_zoom", 100), pan = p.getInt("turn_pan", 50);
        s.slider("zoom", Lang.t("Perbesar"), zoom + "%", (zoom - 100) / 200f, (v, let) -> number("turn_zoom", 100 + Math.round(v * 20) * 10));
        if (zoom > 100) s.slider("pan", Lang.t("Geser ke belakang mobil"), pan + "%", pan / 100f, (v, let) -> number("turn_pan", Math.round(v * 20) * 5));
        s.buttons("try", new String[]{Lang.t("Coba kiri"), Lang.t("Coba kanan")}, false, i -> panel.host.turning(i == 0 ? TurnWatch.LEFT : TurnWatch.RIGHT));
        if (Build.VERSION.SDK_INT >= 23) {
            boolean may = Settings.canDrawOverlays(context());
            s.row("over", Icons.APPS, Lang.t("Di atas aplikasi layar penuh"), Lang.t("Perlu izin tampil di atas aplikasi lain"), Lang.t(may ? "Nyala" : "Mati"),
                    () -> panel.host.start(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context().getPackageName()))), panel.theme.ink);
        }
    }

    private void number(String key, int v) {
        panel.prefs.edit().putInt(key, v).apply();
        panel.body.invalidate();
    }

    private void speed(Sheet s, String key, String name, int other, boolean end) {
        int now = panel.prefs.getInt(key, other), at = 0;
        for (int i = 0; i < SPEEDS.length; i++) if (SPEEDS[i] <= now) at = i;
        String says = now == 0 ? Lang.t(end ? "Tanpa batas" : "Diam") : Math.round(Units.speed(now)) + " " + Units.speedName();
        s.slider(key, name, says, at / (SPEEDS.length - 1f), (v, let) -> number(key, SPEEDS[Math.round(v * (SPEEDS.length - 1))]));
    }

    // ---- parking

    private void park(Sheet s) {
        SharedPreferences p = panel.prefs;
        panel.pick(s, Prefs.PARK, "Tampilan parkir", "own", new String[]{"own", "unit", "off"}, new String[]{"Anima", "Bawaan head unit", "Mati"}, SettingsView.LOOK);
        String how = panel.text(Prefs.PARK, "own");
        if (how.equals("unit")) {
            s.row("app", Icons.UNIT, Lang.t("Aplikasi 360 bawaan"), panel.app(panel.text(Prefs.PARK_APP, "")), () -> panel.into("unit360", Lang.t("Aplikasi 360 bawaan")));
            s.note(Lang.t("Anima tidak membuka apa pun saat mundur. Tombol parkir di dock dan setir membuka aplikasi ini."));
            return;
        }
        if (how.equals("off")) return;
        panel.pick(s, Prefs.PARK_VIEW, "Gambar kamera", "full", new String[]{"full", "card"}, new String[]{"Layar penuh", "Kartu di atas mobil, peta tetap ada"}, SettingsView.LOOK);
        s.toggle("reverse", Lang.t("Buka saat masuk gigi mundur"), null, p.getBoolean(Prefs.PARK_REVERSE, true), on -> panel.put(Prefs.PARK_REVERSE, on, SettingsView.LOOK));
        s.toggle("near", Lang.t("Buka saat ada benda dekat"), Lang.t("Hanya saat mobil merayap, di bawah 9 km/jam."), p.getBoolean(Prefs.PARK_NEAR, true), on -> panel.put(Prefs.PARK_NEAR, on, SettingsView.LOOK));
        s.toggle("beep", Lang.t("Bunyi jarak"), Lang.t("Untuk mobil yang sensornya tidak berbunyi sendiri."), p.getBoolean(Prefs.PARK_BEEP, false), on -> panel.put(Prefs.PARK_BEEP, on, SettingsView.LOOK));
        int n = 0;
        for (int side = 0; side < Park.SIDES; side++) for (int i = 0; i < Park.EACH; i++) if (!Float.isNaN(Park.at(panel.host.state(), side, i))) n++;
        s.row("sensors", Icons.WAVE, Lang.t("Sensor parkir"), n == 0 ? Lang.t("Belum dipetakan") : Lang.f("%s terbaca", n), () -> panel.show(SettingsView.SENSORS));
        s.row("cameras", Icons.VIEW_360, Lang.t("Kamera di tampilan 360"), Eyes.laid() + " / " + EyeMath.COUNT, panel::back);
        s.buttons("see", new String[]{Lang.t("Lihat tampilan parkir")}, true, i -> panel.host.parking(-1));
    }
}
