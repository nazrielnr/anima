package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * The air conditioning as the car tells it: warm or cold at each side, the fan, where the air goes, the seats. The keys do something only where
 * the car's profile knows how to ask the head unit for it and the user has allowed that, see Control; else they show what is on.
 */
@SuppressLint("ViewConstructor")
final class ClimateRoom extends Room {
    private static final float GAP = 10;
    /** The margins: as much air as there is room for. */
    private float pad = PAD;
    private static final int[] AIR = {Icons.AIR_FACE, Icons.AIR_BOTH, Icons.AIR_FEET, Icons.AIR_GLASS, Icons.DEFROST};
    private static final String[] AIR_NAME = {"Wajah", "Wajah, kaki", "Kaki", "Kaki, kaca", "Kaca"};

    ClimateRoom(Context c, Theme theme, Host host) { super(c, theme, host); }

    private float value(String id) { return Reading.of(id).raw(host.state()); }

    private boolean known(String id) { return !Float.isNaN(value(id)); }

    private boolean on(String id) { return value(id) > 0; }

    /** What a key does, or null if nothing can be done with it. */
    private Runnable key(String name) {
        if (!Control.known(name)) return null;
        return () -> {
            if (Control.allowed(getContext())) Control.send(getContext(), name);
            else host.settings(SettingsView.BARS + "/climate");
        };
    }

    @Override protected void paint(Canvas c, float w, float h) {
        CarState s = host.state();
        pad = Mat.clamp(w * .045f, PAD, 44);
        type(25, true, theme.ink, Paint.Align.LEFT);
        c.drawText(Lang.t("AC"), pad, 52, text);
        String air = "";
        for (String id : new String[]{"cabin_temp", "outside", "humidity", "pm25"}) {
            Reading r = Reading.of(id);
            if (r.known(s)) air += (air.isEmpty() ? "" : "   ") + Lang.t(id.equals("cabin_temp") ? "Kabin" : id.equals("outside") ? "Luar" : id.equals("humidity") ? "Lembap" : "PM2.5") + " " + r.text(s);
        }
        type(19, false, theme.second, Paint.Align.RIGHT);
        c.drawText(fit(air, w - 2 * pad - 80), w - pad, 50, text);

        boolean app = host.climateApp(false), any = known("ac_left") || known("ac_right") || known("ac_fan") || known(Control.POWER) || Control.any();
        float foot = app || !any ? h - pad - 58 : h - pad + 14;
        boolean tight = (w - 2 * pad + GAP) / 7 < 98; // signs only, where a word would be cut off
        float keys = tight ? 62 : 84, rows = h > 560 ? 2 : 1, low = foot - 14 - rows * (keys + GAP);

        // Each side's own degrees, and the fan between them.
        float top = 74, mid = (top + low) / 2, third = (w - 2 * pad) / 3;
        boolean narrow = third < 210;
        // Each of them on a card of its own, light enough that the keys on it are seen.
        int card = Theme.alpha(field(false), .6f);
        if (narrow) {
            float cut = Mat.lerp(top, low, .62f);
            plate(c, pad, top, w / 2 - 6, cut - 6, card);
            plate(c, w / 2 + 6, top, w - pad, cut - 6, card);
            plate(c, pad, cut + 6, w - pad, low - 6, card);
        } else {
            float tall = Math.min(low - top - 6, 290) / 2;
            plate(c, pad, mid - tall, pad + third - 5, mid + tall, card);
            plate(c, pad + third + 5, mid - tall, w - pad - third - 5, mid + tall, card);
            plate(c, w - pad - third + 5, mid - tall, w - pad, mid + tall, card);
        }
        degrees(c, Control.LEFT, Lang.t("Kiri"), pad, narrow ? w / 2 - 6 : pad + third, narrow ? Mat.lerp(top, low, .30f) : mid, narrow);
        degrees(c, Control.RIGHT, Lang.t("Kanan"), narrow ? w / 2 + 6 : w - pad - third, w - pad, narrow ? Mat.lerp(top, low, .30f) : mid, narrow);
        if (narrow) fan(c, pad, w - pad, Mat.lerp(top, low, .80f));
        else fan(c, pad + third + 10, w - pad - third - 10, mid);

        float y = low + 4;
        String[] id = {Control.POWER, Control.AUTO, Control.RECIRCLE, Control.FRONT, Control.REAR, Control.SYNC};
        String[] name = {"A/C", "Auto", "Sirkulasi", "Kaca depan", "Kaca belakang", "Samakan"};
        int[] icon = {Icons.SNOW, Icons.FAN, Icons.RECIRCLE, Icons.DEFROST, Icons.DEFROST_REAR, Icons.SPLIT};
        float each = (w - 2 * pad + GAP) / id.length;
        for (int i = 0; i < id.length; i++) {
            boolean word = tight && (id[i].equals(Control.AUTO) || id[i].equals(Control.SYNC));
            button(c, pad + i * each, y, pad + (i + 1) * each - GAP, y + keys, word ? -1 : icon[i], word ? id[i].equals(Control.AUTO) ? "AUTO" : "SYNC" : tight ? null : Lang.t(name[i]), on(id[i]), key(id[i]));
        }
        if (rows > 1) {
            y += keys + GAP;
            int mode = known(Control.MODE) ? Math.round(value(Control.MODE)) : -1;
            float part = (w - 2 * pad + GAP) / 7;
            seat(c, Control.SEAT_LEFT, tight ? null : "Jok kiri", pad, y, pad + part - GAP, y + keys);
            for (int i = 0; i < AIR.length; i++) {
                Runnable straight = key(Control.MODE + "_" + i); // else the car goes from one to the next
                button(c, pad + (i + 1) * part, y, pad + (i + 2) * part - GAP, y + keys, AIR[i], tight ? null : Lang.t(AIR_NAME[i]), i == mode, straight != null ? straight : key(Control.MODE));
            }
            seat(c, Control.SEAT_RIGHT, tight ? null : "Jok kanan", pad + 6 * part, y, pad + 7 * part - GAP, y + keys);
        }
        if (app) button(c, pad, foot, w - pad, foot + 56, Icons.UNIT, Lang.t("Buka AC bawaan head unit"), false, () -> host.climateApp(true));
        else if (!any) {
            float half = (w - 2 * pad - 12) / 2;
            button(c, pad, foot, pad + half, foot + 56, Icons.WAVE, Lang.t("Petakan sensor AC"), false, () -> host.settings(SettingsView.SENSORS));
            button(c, pad + half + 12, foot, w - pad, foot + 56, Icons.UNIT, Lang.t("Pilih aplikasi AC"), false, () -> host.settings(SettingsView.BARS + "/climate"));
        }
    }

    private void degrees(Canvas c, String id, String word, float l, float right, float y, boolean narrow) {
        Reading r = Reading.of(id);
        CarState s = host.state();
        float x = (l + right) / 2, size = narrow ? 62 : Math.min(84, (right - l) * .34f); // within its card
        String v = r.known(s) ? r.text(s) : "–";
        type(18, false, theme.second, Paint.Align.CENTER);
        c.drawText(word, x, y - size * .62f - 12, text);
        type(size, false, r.known(s) ? theme.ink : theme.faint, Paint.Align.CENTER);
        text.setLetterSpacing(-.03f);
        c.drawText(v, x + 4, y + size * .34f, text);
        text.setLetterSpacing(0);
        Runnable up = key(id + "_up"), down = key(id + "_down");
        if (up == null || down == null) return;
        float t = y + size * .62f;
        button(c, x - 74, t, x - 6, t + 54, Icons.MINUS, null, false, down);
        button(c, x + 6, t, x + 74, t + 54, Icons.PLUS, null, false, up);
    }

    private void fan(Canvas c, float l, float right, float y) {
        int now = known("ac_fan") ? Math.round(value("ac_fan")) : 0, most = Math.round(Reading.of("ac_fan").max);
        float x = (l + right) / 2, room = Math.min(right - l, 300), each = (room - 120) / most;
        Runnable up = key("ac_fan_up"), down = key("ac_fan_down");
        icons.draw(c, Icons.FAN, x, y - 38, 44, now > 0 ? theme.ink : theme.faint);
        for (int i = 0; i < most; i++) {
            float high = 10 + 16f * i / most, at = x - (most * each) / 2 + i * each;
            r.set(at + 2, y + 34 - high, at + each - 3, y + 34);
            fill.setColor(i < now ? theme.blue : field(true));
            c.drawRoundRect(r, 2.5f, 2.5f, fill);
        }
        if (up == null || down == null) return;
        button(c, x - room / 2, y + 2, x - room / 2 + 52, y + 50, Icons.MINUS, null, false, down);
        button(c, x + room / 2 - 52, y + 2, x + room / 2, y + 50, Icons.PLUS, null, false, up);
    }

    private void seat(Canvas c, String id, String word, float l, float t, float right, float b) {
        int now = known(id) ? Math.round(value(id)) : 0;
        button(c, l, t, right, b, Icons.SEAT, word == null ? null : Lang.t(word), false, key(id));
        for (int i = 0; i < 3; i++) {
            fill.setColor(i < now ? theme.amber : field(true));
            c.drawCircle((l + right) / 2 + (i - 1) * 11, t + 10, 3, fill);
        }
    }
}
