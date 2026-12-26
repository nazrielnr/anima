package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;

import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/** What stands on the cards that the user can add: the drive, engine, power, cabin, clock, compass, favourite apps, and one for each reading of the car. */
final class CardFace {
    private static final float H = CardPainter.HEIGHT, PAD = 22;

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    private final Icons icons;
    /** The user's marked apps, else those opened most. */
    List<AppsView.App> favourites = Collections.emptyList();

    CardFace(Icons icons) {
        this.icons = icons;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    void draw(Canvas c, String card, CarState s, Theme t, float w) {
        if (card.startsWith(Deck.OF)) {
            Reading one = Reading.of(card.substring(Deck.OF.length()));
            if (one != null) reading(c, card, one, s, t, w);
            return;
        }
        switch (card) {
            case Deck.TRIP: trip(c, s, t, w); break;
            case Deck.ENGINE: engine(c, s, t, w); break;
            case Deck.POWER: power(c, s, t, w); break;
            case Deck.CABIN: cabin(c, s, t, w); break;
            case Deck.CLOCK: clock(c, t, w); break;
            case Deck.COMPASS: compass(c, s, t, w); break;
            case Deck.APPS: apps(c, t, w); break;
            default: add(c, t, w);
        }
    }

    /** Which of the favourites lies at x. */
    int appAt(float x, float w) {
        int n = Math.min(favourites.size(), fits(w));
        return n == 0 ? -1 : (int) Mat.clamp((x - 10) / ((w - 20) / n), 0, n - 1);
    }

    private static int fits(float w) { return Math.max(3, Math.min(6, (int) (w / 112))); }

    private void big(Canvas c, Theme t, String number, String unit, float x, float y, int color) {
        type(50, Theme.regular, color, Paint.Align.LEFT);
        text.setLetterSpacing(-.03f);
        c.drawText(number, x - 2, y, text);
        float end = x + text.measureText(number) + 4;
        text.setLetterSpacing(0);
        type(20, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(unit, end, y, text);
    }

    private void pair(Canvas c, Theme t, String value, String name, float x, float y, float room) {
        type(25, Theme.medium, t.ink, Paint.Align.LEFT);
        c.drawText(fit(value, room), x, y, text);
        type(17, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(fit(Lang.t(name), room), x, y + 22, text);
    }

    private void trip(Canvas c, CarState s, Theme t, float w) {
        Trip d = s.trip;
        float km = Units.length(d.km);
        big(c, t, km < 100 ? String.format(Lang.locale(), "%.1f", km) : String.valueOf(Math.round(km)), Units.lengthName(), PAD, 70, t.ink);
        type(18, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(Lang.t("Perjalanan ini"), PAD, 110, text);
        float from = w < 420 ? 186 : 230, each = (w - from - 12) / 2;
        int min = Math.round(d.seconds / 60);
        pair(c, t, min < 60 ? min + " " + Lang.t("mnt") : min / 60 + ":" + (min % 60 < 10 ? "0" : "") + min % 60, "Lama", from, 41, each - 8);
        pair(c, t, Float.isNaN(d.average()) ? "–" : Math.round(Units.speed(d.average())) + "", "Rata-rata", from, 102, each - 8);
        pair(c, t, d.top <= 0 ? "–" : Math.round(Units.speed(d.top)) + "", "Tertinggi", from + each, 41, each - 8);
        float use = d.use();
        pair(c, t, Float.isNaN(use) ? "–" : String.format(Lang.locale(), "%.1f", use), Float.isNaN(use) ? "Konsumsi" : Units.useName(Vehicle.now.electric()), from + each, 102, each - 8);
    }

    private void engine(Canvas c, CarState s, Theme t, float w) {
        float cx = 76, cy = 78, round = 54, most = 7000;
        float part = s.rpm < 0 ? 0 : Mat.clamp(s.rpm / most, 0, 1);
        r.set(cx - round, cy - round, cx + round, cy + round);
        line.setStrokeWidth(9);
        line.setColor(t.line);
        c.drawArc(r, 145, 250, false, line);
        line.setColor(part > .86f ? t.red : t.ink);
        if (part > 0) c.drawArc(r, 145, 250 * part, false, line);
        char g = s.gear();
        type(46, Theme.medium, g == 0 ? t.second : t.ink, Paint.Align.CENTER);
        c.drawText(g == 0 ? "–" : g == 'D' && s.shift > 0 ? String.valueOf(s.shift) : String.valueOf(g), cx, cy + 15, text);
        big(c, t, s.rpm < 0 ? "–" : String.valueOf(Math.round(s.rpm / 50f) * 50), "rpm", 156, 60, t.ink);
        Reading a = Reading.of("throttle"), b = Reading.of("engine_load");
        if (!a.known(s)) a = Reading.of("coolant");
        if (!b.known(s)) b = Reading.of("volts");
        float each = (w - 156 - 12) / 2;
        pair(c, t, or(a.text(s)), a.name, 156, 102, each - 8);
        pair(c, t, or(b.text(s)), b.name, 156 + each, 102, each - 8);
    }

    private static String or(String s) { return s == null ? "–" : s; }

    /** Out of the battery to the right, back into it to the left. */
    private void power(Canvas c, CarState s, Theme t, float w) {
        boolean known = !Float.isNaN(s.power), back = known && s.power < -.5f;
        big(c, t, known ? String.valueOf(Math.round(Math.abs(s.power))) : "–", "kW", PAD, 66, back ? t.green : t.ink);
        type(18, Theme.regular, t.second, Paint.Align.RIGHT);
        c.drawText(Lang.t(!known ? "Belum terbaca" : back ? "Mengisi kembali" : "Dipakai"), w - PAD, 60, text);
        float mid = PAD + (w - 2 * PAD) * .3f, y = 104, at = !known ? mid : back ? Mat.lerp(mid, PAD, Mat.clamp(-s.power / 60, 0, 1)) : Mat.lerp(mid, w - PAD, Mat.clamp(s.power / 150, 0, 1));
        box(c, PAD, y - 4, w - PAD, y + 4, 4, t.line);
        box(c, Math.min(mid, at), y - 4, Math.max(mid, at), y + 4, 4, back ? t.green : t.ink);
        box(c, mid - 1, y - 11, mid + 1, y + 11, 1, t.second);
    }

    private void cabin(Canvas c, CarState s, Theme t, float w) {
        String[] want = {"ac_left", "ac_right", "cabin_temp", "ac_fan", "pm25", "outside"};
        int n = 0;
        float each = (w - PAD - 10) / 3;
        for (int pass = 0; pass < 2 && n < 6; pass++) for (String id : want) { // what is known comes first
            Reading q = Reading.of(id);
            if (n >= 6 || q.known(s) != (pass == 0)) continue;
            pair(c, t, or(q.text(s)), q.name, PAD + n % 3 * each, n < 3 ? 41 : 102, each - 10);
            n++;
        }
    }

    private void clock(Canvas c, Theme t, float w) {
        Calendar n = Calendar.getInstance();
        type(74, Theme.regular, t.ink, Paint.Align.LEFT);
        text.setLetterSpacing(-.04f);
        text.setFontFeatureSettings("tnum");
        c.drawText(Units.clock(n.get(Calendar.HOUR_OF_DAY), n.get(Calendar.MINUTE)), PAD - 3, 94, text);
        text.setFontFeatureSettings(null);
        text.setLetterSpacing(0);
        type(19, Theme.medium, t.ink, Paint.Align.RIGHT);
        c.drawText(new java.text.SimpleDateFormat("EEEE", Lang.locale()).format(n.getTime()), w - PAD, 64, text);
        type(18, Theme.regular, t.second, Paint.Align.RIGHT);
        c.drawText(new java.text.SimpleDateFormat("d MMM", Lang.locale()).format(n.getTime()), w - PAD, 92, text);
    }

    private static final String[] WAY = {"U", "TL", "T", "TG", "S", "BD", "B", "BL"};

    private void compass(Canvas c, CarState s, Theme t, float w) {
        float cx = 76, cy = H / 2, round = 50;
        boolean known = !Float.isNaN(s.heading);
        line.setStrokeWidth(2);
        for (int i = 0; i < 24; i++) {
            double a = Math.toRadians(i * 15 - (known ? s.heading : 0) - 90);
            line.setColor(i % 6 == 0 ? t.ink : t.faint);
            float in = round - (i % 6 == 0 ? 11 : 6);
            c.drawLine(cx + in * (float) Math.cos(a), cy + in * (float) Math.sin(a), cx + round * (float) Math.cos(a), cy + round * (float) Math.sin(a), line);
        }
        fill.setColor(known ? t.red : t.faint);
        path.reset();
        path.moveTo(cx, cy - 26);
        path.lineTo(cx + 13, cy + 18);
        path.lineTo(cx, cy + 10);
        path.lineTo(cx - 13, cy + 18);
        path.close();
        c.drawPath(path, fill);
        big(c, t, known ? Lang.t(WAY[Math.round(s.heading / 45) % 8]) : "–", known ? Math.round(s.heading) + "°" : "", 156, 66, t.ink);
        float high = Units.miles ? s.altitude / .3048f : s.altitude;
        type(19, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(Float.isNaN(s.altitude) ? Lang.t("Menunggu GPS") : Lang.f("%s di atas laut", Math.round(high) + (Units.miles ? " ft" : " m")), 156, 106, text);
    }

    private void apps(Canvas c, Theme t, float w) {
        int n = Math.min(favourites.size(), fits(w));
        if (n == 0) {
            type(20, Theme.regular, t.second, Paint.Align.LEFT);
            c.drawText(fit(Lang.t("Tahan aplikasi di daftar untuk menyematkan"), w - 2 * PAD), PAD, H / 2 + 7, text);
            return;
        }
        float each = (w - 20) / n;
        for (int i = 0; i < n; i++) {
            AppsView.App a = favourites.get(i);
            float x = 10 + (i + .5f) * each;
            if (a.icon != null) {
                src.set(0, 0, a.icon.getWidth(), a.icon.getHeight());
                r.set(x - 42, 26, x + 42, 82);
                c.drawBitmap(a.icon, src, r, image);
            }
            type(18, Theme.medium, t.ink, Paint.Align.CENTER);
            c.drawText(fit(a.name, each - 8), x, 112, text);
        }
    }

    /** One number of the car, large, and what it has been in the last minutes. */
    private void reading(Canvas c, String card, Reading q, CarState s, Theme t, float w) {
        String n = q.number(s);
        int warns = q.warns(s), color = n == null ? t.second : warns == 2 ? t.red : warns == 1 ? t.amber : t.ink;
        big(c, t, n == null ? "–" : n, n == null ? "" : q.unit(), PAD, 66, color);
        type(19, Theme.regular, t.second, Paint.Align.LEFT);
        float half = w * .5f;
        c.drawText(fit(Lang.t(q.name), half - PAD), PAD, 104, text);
        float l = half + 6, rr = w - PAD, top = 28, foot = H - 28;
        if (q.flag) {
            fill.setColor(n == null ? t.line : q.raw(s) != 0 ? warns > 0 ? color : t.green : t.line);
            c.drawCircle(rr - 26, H / 2, 20, fill);
            return;
        }
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int i = 0; i < History.KEPT; i++) {
            float v = History.of(card, i);
            if (Float.isNaN(v)) continue;
            lo = Math.min(lo, v);
            hi = Math.max(hi, v);
        }
        if (lo > hi) {
            box(c, l, foot - 2, rr, foot, 1, t.line);
            return;
        }
        float least = (q.max - q.min) * .12f; // a calm number stays a calm line
        if (hi - lo < least) {
            float mid = (hi + lo) / 2;
            lo = mid - least / 2;
            hi = mid + least / 2;
        }
        path.reset();
        boolean pen = false;
        for (int i = 0; i < History.KEPT; i++) {
            float v = History.of(card, i);
            if (Float.isNaN(v)) {
                pen = false;
                continue;
            }
            float x = Mat.lerp(l, rr, i / (History.KEPT - 1f)), y = Mat.lerp(foot, top, (v - lo) / (hi - lo));
            if (pen) path.lineTo(x, y);
            else path.moveTo(x, y);
            pen = true;
        }
        box(c, l, foot + 8, rr, foot + 9.5f, 1, t.line);
        line.setStrokeWidth(3);
        line.setColor(color);
        c.drawPath(path, line);
    }

    /** The way to all other cards. */
    private void add(Canvas c, Theme t, float w) {
        icons.draw(c, Icons.PLUS, w / 2, 54, 40, t.second);
        type(19, Theme.regular, t.second, Paint.Align.CENTER);
        c.drawText(Lang.t("Atur kartu"), w / 2, 106, text);
    }

    private void box(Canvas c, float l, float t, float right, float b, float round, int color) {
        r.set(l, t, right, b);
        fill.setColor(color);
        c.drawRoundRect(r, round, round, fill);
    }

    private String fit(String s, float w) {
        if (text.measureText(s) <= w) return s;
        int n = s.length();
        while (n > 1 && text.measureText(s.substring(0, n) + "…") > w) n--;
        return s.substring(0, n).trim() + "…";
    }

    private void type(float size, android.graphics.Typeface face, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(face);
        text.setColor(color);
        text.setTextAlign(align);
    }
}
