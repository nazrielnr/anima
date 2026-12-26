package id.anima;

/** Turns, distances and times, for the screen, as names of the recorded sentences and as text for a speech engine. */
final class Words {
    private static final String[] TURN = {"Lurus", "Belok kiri", "Belok kanan", "Serong kiri", "Serong kanan", "Belok tajam ke kiri",
            "Belok tajam ke kanan", "Ambil jalur kiri", "Ambil jalur kanan", "Putar balik", "Masuk bundaran", "Sampai di tujuan"};

    static String turn(Route.Step s) {
        if (s.ontoToll) return Lang.t("Masuk tol");
        if (s.offToll) return Lang.t("Keluar tol");
        if (s.turn == Route.ROUNDABOUT && s.exit > 0) return Lang.f("Bundaran, keluar ke-%s", s.exit);
        return Lang.t(TURN[s.turn]);
    }

    /** Where the road after a turn goes: "arah Ungaran, Solo" from its sign, otherwise its name, otherwise "". */
    static String onto(Route.Step s) {
        if (s.sign == null) return s.road == null ? "" : road(s.road);
        return Lang.f("arah %s", s.sign.places[0] + (s.sign.places.length > 1 ? ", " + s.sign.places[1] : ""));
    }

    /** Short enough for the card. */
    static String road(String name) { return name.replaceFirst("^Jalan ", "Jl. ").replaceFirst("^Gang ", "Gg. "); }

    static String seconds(float s) {
        int min = Math.max(1, Math.round(s / 60));
        String h = min / 60 + " " + Lang.t("jam"), m = min % 60 + " " + Lang.t("mnt");
        return min < 60 ? m : min % 60 == 0 ? h : h + " " + m;
    }

    /** Name of the recording for a turn (assets/voice); each is a whole sentence. */
    static String clip(Route.Step s, int when, float metres) {
        String what = s.ontoToll ? "masuk_tol" : s.offToll ? "keluar_tol" : s.turn == Route.ROUNDABOUT && s.exit > 0 && s.exit <= 5 ? "bundaran_" + s.exit : "belok_" + s.turn;
        if (when == Guide.NOW) return what;
        int[] known = {100, 200, 300, 500, 1000};
        int near = known[0];
        for (int k : known) if (Math.abs(k - metres) < Math.abs(near - metres)) near = k;
        return what + "_" + near;
    }

    /** What such a recording says, for a speech engine; whole sentences, as other languages put them together differently. */
    static String said(String clip) {
        switch (clip) {
            case "mulai": return Lang.t("Navigasi dimulai.");
            case "sampai": return Lang.t("Anda sudah sampai di tujuan.");
            case "hitung_ulang": return Lang.t("Menghitung ulang rute.");
        }
        int last = clip.lastIndexOf('_'), metres = clip.matches(".*_\\d{3,4}") ? Integer.parseInt(clip.substring(last + 1)) : 0;
        String what = metres > 0 ? clip.substring(0, last) : clip, says;
        if (what.equals("masuk_tol")) says = Lang.t("Masuk tol");
        else if (what.equals("keluar_tol")) says = Lang.t("Keluar tol");
        else if (what.startsWith("bundaran_")) says = Lang.f("Di bundaran, ambil pintu keluar ke-%s", what.substring(9));
        else says = Lang.t(TURN[Integer.parseInt(what.substring(6))]);
        if (metres == 0) return says + ".";
        String far = Units.miles ? metres >= 1000 ? Lang.t("setengah mil") : Lang.f("%s kaki", Math.round(metres * 3.281f / 100) * 100) : metres >= 1000 ? Lang.t("satu kilometer") : Lang.f("%s meter", metres);
        return Lang.f("Dalam %s, %s.", far, Character.toLowerCase(says.charAt(0)) + says.substring(1));
    }

    private Words() { }
}
