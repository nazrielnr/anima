package id.anima;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The dashcam's window in the measure of the layout: over the live picture only signs, no words; the list of incidents and drives;
 * and the player. It also knows what lies where a finger is.
 */
final class DashPainter {
    static final int LIVE = 0, LIST = 1, PLAYER = 2;
    /** What a touch means; ROW + n is the n-th row of the list. */
    static final int NONE = -1, RECORD = 0, MARK = 1, FILMS = 2, BACK = 3, INCIDENTS = 4, ALL = 5, PLACE = 6, TOGGLE = 7, LESS = 8, MORE = 9, DELETE = 10, LINE = 11, ROW = 100;

    /** One row of the list: the day above others, an incident, or a drive. */
    static final class Row {
        final String title, line;
        /** The sign before the title, or -1. */
        final int icon;
        final Shelf.Incident incident;
        final Shelf.Drive drive;
        /** What its small picture shows: a film, and where on it. */
        Shelf.Film film;
        long at;

        Row(String title, String line, int icon, Shelf.Incident incident, Shelf.Drive drive) {
            this.title = title;
            this.line = line;
            this.icon = icon;
            this.incident = incident;
            this.drive = drive;
        }

        boolean day() { return incident == null && drive == null; }
    }

    /** Gives the small picture of a row, or null as long as there is none. */
    interface Pictures { Bitmap of(Row r); }

    private static final float M = 16, CELL = 64, HEAD = 84, DAY = 46, HIGH = 92, THUMB = 128, PANEL = 156, TITLE = 22, SMALL = 18;
    private static final float MIDDLE = .364f;
    private static final int[] SIGNS = {Icons.BRAKES, Icons.HIT, Icons.SWERVE, Icons.FLAG};

    int page = LIVE, pressed = NONE;
    /** See DashFrame. */
    int state = DashFrame.WAITS;
    /** What has just been kept (see Shelf), or -1. */
    int kept = -1;
    /** The list shows all drives, not the incidents. */
    boolean all;
    List<Row> rows = Collections.emptyList();
    float scroll;
    Pictures pictures = r -> null;
    /** A word for a moment, or null. */
    String note;
    /** What is played, where, and whether it runs; sure: the bin was touched once. */
    Reel reel;
    String title = "";
    long at;
    boolean plays, sure;

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    private final Icons icons;

    DashPainter(Icons icons) { this.icons = icons; }

    /** Where a picture lies in a window of this size: all of it, in the middle. */
    static void fit(float w, float h, RectF to) {
        float k = Math.min(w / DashFrame.WIDE, h / DashFrame.HIGH), x = DashFrame.WIDE * k / 2, y = DashFrame.HIGH * k / 2;
        to.set(w / 2 - x, h / 2 - y, w / 2 + x, h / 2 + y);
    }

    /** Where the player's picture lies: above its buttons. */
    static void film(float w, float h, RectF to) { fit(w, Math.max(60, h - PANEL), to); }

    private boolean is(int what) { return (state & what) != 0; }

    // ---- the list

    static List<Row> rows(Shelf s, boolean all, long now) {
        List<Row> rows = new ArrayList<>();
        SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.ROOT);
        String day = "";
        if (all) for (Shelf.Drive d : s.drives()) {
            day = day(rows, day, d.from(), now);
            long minutes = Math.max(1, Math.round((d.to() - d.from()) / 60_000f));
            int n = d.incidents.size();
            Row r = new Row(clock.format(new Date(d.from())) + " – " + clock.format(new Date(d.to())),
                    Words.seconds(minutes * 60) + (n > 0 ? "  ·  " + Lang.f("%s insiden", n) : "") + "  ·  " + size(d.bytes()), -1, null, d);
            r.film = d.films.get(0);
            r.at = 500;
            rows.add(r);
        } else for (int i = s.incidents.size() - 1; i >= 0; i--) {
            Shelf.Incident x = s.incidents.get(i);
            List<Shelf.Film> f = s.around(x);
            if (f.isEmpty()) continue;
            day = day(rows, day, x.at, now);
            Row r = new Row(Lang.t(Shelf.NAMES[x.kind]), clock.format(new Date(x.at)) + (x.kmh > 0 ? "  ·  " + Math.round(Units.speed(x.kmh)) + " " + Units.speedName() : ""), SIGNS[x.kind], x, null);
            r.film = f.get(0);
            for (Shelf.Film y : f) if (y.from <= x.at) r.film = y;
            r.at = Math.max(0, Math.min(r.film.to - r.film.from - 500, x.at - r.film.from));
            rows.add(r);
        }
        return rows;
    }

    private static String day(List<Row> rows, String before, long at, long now) {
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        a.setTimeInMillis(at);
        b.setTimeInMillis(now);
        String s = new SimpleDateFormat("EEE d MMM", Lang.locale()).format(a.getTime());
        for (int i = 0; i < 2; i++) {
            if (a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)) s = Lang.t(i == 0 ? "Hari ini" : "Kemarin");
            b.add(Calendar.DAY_OF_YEAR, -1);
        }
        if (!s.equals(before)) rows.add(new Row(s, null, -1, null, null));
        return s;
    }

    static String size(long bytes) {
        return bytes >= 1 << 30 ? String.format(Lang.locale(), "%.1f GB", bytes / (float) (1 << 30)) : Math.max(1, Math.round(bytes / (float) (1 << 20))) + " MB";
    }

    private static float high(Row r) { return r.day() ? DAY : HIGH; }

    /** How far the list can be moved in a window this high. */
    float most(float h) {
        float all = HEAD + M;
        for (Row x : rows) all += high(x);
        return Math.max(0, all - h);
    }

    // ---- where things are

    /** The buttons over the live picture. */
    private int cells() { return is(DashFrame.SEEN) || is(DashFrame.FILMS) ? 3 : 1; }

    int touch(float w, float h, float x, float y) {
        if (page == LIVE) {
            int n = cells(), i = (int) Math.floor((x - (w - M - n * CELL)) / CELL);
            return y < h - M - CELL - 10 || i < 0 || i >= n && x > w - M + 10 ? NONE : n == 1 ? FILMS : Math.min(i, 2);
        }
        if (page == LIST) {
            if (y < HEAD - 4) return x < M + 60 ? BACK : x > w - M - 60 ? PLACE : x < w / 2 ? INCIDENTS : ALL;
            float top = HEAD - scroll;
            for (int i = 0; i < rows.size(); i++) {
                float to = top + high(rows.get(i));
                if (y >= top && y < to) return rows.get(i).day() ? NONE : ROW + i;
                top = to;
            }
            return NONE;
        }
        if (y < M + 76) return x < M + 76 ? BACK : x > w - M - (sure ? 140 : 76) ? DELETE : NONE;
        float top = h - PANEL;
        if (y > top + 26 && y < top + 82) return LINE;
        if (y >= top + 82) return x < w / 2 - 110 || x > w / 2 + 110 ? NONE : x < w / 2 - 38 ? LESS : x > w / 2 + 38 ? MORE : TOGGLE;
        return y < top && y > M ? TOGGLE : NONE;
    }

    /** Which place of the film lies under a finger on the line. */
    long along(float w, float x) { return reel == null ? 0 : Math.round(reel.length * (double) Mat.clamp((x - 2 * M) / (w - 4 * M), 0, 1)); }

    // ---- drawing

    void draw(Canvas c, Theme t, float w, float h) {
        if (page == LIVE) live(c, t, w, h);
        else if (page == LIST) list(c, t, w, h);
        else player(c, t, w, h);
        if (note != null) {
            text.setTextSize(20);
            text.setTypeface(Theme.medium);
            float wide = Math.min(w - 2 * M, text.measureText(note) + 36), y = page == LIST ? HEAD + 34 : h - (page == LIVE ? M + CELL + 40 : PANEL + 40);
            r.set(w / 2 - wide / 2, y - 24, w / 2 + wide / 2, y + 24);
            plate(c, t);
            line(fits(note, wide - 24), c, w / 2, y, 20, t.ink, Paint.Align.CENTER);
        }
    }

    private void live(Canvas c, Theme t, float w, float h) {
        if (!is(DashFrame.SEEN)) icons.draw(c, is(DashFrame.WAITS) ? Icons.CAMERA : Icons.NO_CAMERA, w / 2, h / 2, 64, t.faint);
        else if (!is(DashFrame.CARD)) for (int i = 0; i < 2; i++) { // first as its own outline: the picture may have any colour there
            if (i == 0) icons.outline(t.outline, StatusPainter.OUTLINE);
            icons.draw(c, Icons.NO_CARD, M + 18, M + 18, 36, t.amber);
            icons.outline(0, 0);
        }
        int n = cells();
        r.set(w - M - n * CELL, h - M - CELL, w - M, h - M);
        plate(c, t);
        for (int i = 0; i < n; i++) {
            int what = n == 1 ? FILMS : i;
            float x = r.left + CELL * (i + .5f), y = h - M - CELL / 2;
            if (pressed == what) press(c, t, x - CELL / 2, y - CELL / 2);
            if (what == RECORD) icons.draw(c, is(DashFrame.FILMS) ? Icons.RECORDING : Icons.RECORD, x, y, 34, is(DashFrame.FILMS) ? t.red : is(DashFrame.FAILS) ? t.amber : is(DashFrame.OFF) ? t.ink : t.faint);
            else if (what == MARK) icons.draw(c, kept >= 0 ? SIGNS[kept] : Icons.FLAG, x + (kept < 0 || kept == Shelf.MARK ? 1 : 0), y, 32, kept >= 0 ? t.green : is(DashFrame.FILMS) ? t.ink : t.faint);
            else icons.draw(c, Icons.FILMS, x, y - 1, 34, t.ink);
        }
    }

    private void list(Canvas c, Theme t, float w, float h) {
        c.save();
        c.clipRect(0, HEAD, w, h);
        float y = HEAD - scroll;
        for (int i = 0; i < rows.size(); i++) {
            Row x = rows.get(i);
            float to = y + high(x);
            if (to > HEAD && y < h) row(c, t, x, i, w, y);
            y = to;
        }
        c.restore();
        if (rows.isEmpty()) {
            icons.draw(c, all ? Icons.FILMS : Icons.FLAG, w / 2, h / 2 - 26, 52, t.faint);
            line(Lang.t(all ? "Belum ada rekaman" : "Belum ada insiden"), c, w / 2, h / 2 + 34, TITLE, t.second, Paint.Align.CENTER);
        }
        if (pressed == BACK) press(c, t, M - 4, 10);
        icons.draw(c, Icons.BACK, M + 28, HEAD / 2, 32, t.ink);
        if (pressed == PLACE) press(c, t, w - M - CELL + 4, 10);
        boolean stick = is(DashFrame.TO_STICK);
        icons.draw(c, stick ? Icons.STICK : Icons.UNIT, w - M - 28, HEAD / 2, 32, stick && !is(DashFrame.STICK) || is(DashFrame.FAILS) ? t.amber : t.ink);
        float left = M + 68, right = w - M - 68, half = (right - left) / 2;
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(t.line);
        r.set(left, 16, right, HEAD - 16);
        c.drawRoundRect(r, Theme.ROUND, Theme.ROUND, fill);
        r.set(left + (all ? half : 0) + 4, 20, left + (all ? 2 * half : half) - 4, HEAD - 20);
        fill.setColor(t.night ? 0xff2a2d35 : t.card);
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
        line(Lang.t("Insiden"), c, left + half / 2, HEAD / 2, 21, all ? t.second : t.ink, Paint.Align.CENTER);
        line(Lang.t("Semua"), c, right - half / 2, HEAD / 2, 21, all ? t.ink : t.second, Paint.Align.CENTER);
    }

    private void row(Canvas c, Theme t, Row x, int i, float w, float y) {
        if (x.day()) {
            line(x.title, c, M + 4, y + DAY / 2 + 2, SMALL, t.second, Paint.Align.LEFT);
            return;
        }
        if (pressed == ROW + i) {
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(t.line);
            r.set(M - 8, y + 2, w - M + 8, y + HIGH - 2);
            c.drawRoundRect(r, Theme.ROUND, Theme.ROUND, fill);
        }
        r.set(M, y + 10, M + THUMB, y + HIGH - 10);
        Bitmap b = pictures.of(x);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(t.line);
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
        if (b != null) {
            src.set(0, 0, b.getWidth(), b.getHeight());
            c.drawBitmap(b, src, r, image);
        } else icons.draw(c, Icons.FILMS, (r.left + r.right) / 2, (r.top + r.bottom) / 2, 30, t.faint);
        float left = M + THUMB + 16, at = left;
        if (x.icon >= 0) {
            icons.draw(c, x.icon, left + 12, y + HIGH / 2 - 14, 24, x.icon == Icons.FLAG ? t.blue : t.red);
            at += 34;
        }
        text.setTextSize(TITLE);
        text.setTypeface(Theme.medium);
        line(fits(x.title, w - M - at), c, at, y + HIGH / 2 - 14, TITLE, t.ink, Paint.Align.LEFT);
        text.setTextSize(SMALL);
        line(fits(x.line, w - M - left), c, left, y + HIGH / 2 + 18, SMALL, t.second, Paint.Align.LEFT);
    }

    private void player(Canvas c, Theme t, float w, float h) {
        r.set(M, M, M + CELL, M + CELL);
        plate(c, t);
        if (pressed == BACK) press(c, t, M, M);
        icons.draw(c, Icons.BACK, M + CELL / 2, M + CELL / 2, 32, t.ink);
        float wide = sure ? 128 : CELL;
        r.set(w - M - wide, M, w - M, M + CELL);
        plate(c, t);
        if (sure) {
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(t.red);
            c.drawRoundRect(r, Theme.ROUND, Theme.ROUND, fill);
            line(Lang.t("Hapus?"), c, w - M - wide / 2, M + CELL / 2, TITLE, 0xffffffff, Paint.Align.CENTER);
        } else {
            if (pressed == DELETE) press(c, t, w - M - CELL, M);
            icons.draw(c, Icons.BIN, w - M - CELL / 2, M + CELL / 2, 30, t.ink);
        }
        float top = h - PANEL, y = top + 54, left = 2 * M, right = w - 2 * M;
        if (reel == null) return;
        String rest = minutes(at) + " / " + minutes(reel.length);
        line(clock(reel.clock(at)), c, left, top + 18, SMALL, t.ink, Paint.Align.LEFT);
        line(rest, c, right, top + 18, SMALL, t.second, Paint.Align.RIGHT);
        if (text.measureText(title) / 2 + text.measureText(rest) + 16 < (right - left) / 2) line(title, c, w / 2, top + 18, SMALL, t.second, Paint.Align.CENTER);
        float now = left + (right - left) * Mat.clamp(at / (float) reel.length, 0, 1);
        bar(c, left, right, y, 3, t.line);
        bar(c, left, right, y, 3, t.line);
        bar(c, left, now, y, 3, t.blue);
        for (int i = 0; i < reel.marks.length; i++) {
            float x = left + (right - left) * reel.marks[i] / reel.length;
            fill.setColor(reel.kinds[i] == Shelf.MARK ? t.blue : t.red);
            r.set(x - 2.5f, y - 11, x + 2.5f, y + 11);
            c.drawRoundRect(r, 2.5f, 2.5f, fill);
        }
        fill.setColor(t.ink);
        c.drawCircle(now, y, pressed == LINE ? 13 : 9, fill);
        y = top + 116;
        int[] what = {LESS, TOGGLE, MORE}, sign = {Icons.BACK_10, plays ? Icons.PAUSE : Icons.PLAY, Icons.ON_10};
        for (int i = 0; i < 3; i++) {
            float x = w / 2 + (i - 1) * 74;
            if (pressed == what[i]) press(c, t, x - CELL / 2, y - CELL / 2);
            icons.draw(c, sign[i], x, y, i == 1 ? 40 : 30, t.ink);
        }
    }

    private void bar(Canvas c, float from, float to, float y, float half, int color) {
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);
        r.set(from, y - half, Math.max(from, to), y + half);
        c.drawRoundRect(r, half, half, fill);
    }

    private static String clock(long at) { return new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(at)); }

    static String minutes(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private void plate(Canvas c, Theme t) {
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(t.card);
        c.drawRoundRect(r, Theme.ROUND, Theme.ROUND, fill);
        Glass.rim(c, r, t, 1);
    }

    private void press(Canvas c, Theme t, float left, float top) {
        r.set(left + 5, top + 5, left + CELL - 5, top + CELL - 5);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(t.line);
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
    }

    /** The text, cut short if it is wider than that; in the size that is set. */
    private String fits(String s, float wide) {
        if (text.measureText(s) <= wide) return s;
        while (s.length() > 1 && text.measureText(s + "…") > wide) s = s.substring(0, s.length() - 1).trim();
        return s + "…";
    }

    private void line(String s, Canvas c, float x, float y, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(Theme.medium);
        text.setTextAlign(align);
        text.setColor(color);
        c.drawText(s, x, y + size * MIDDLE, text);
    }
}
